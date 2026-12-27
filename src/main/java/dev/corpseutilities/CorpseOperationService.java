package dev.corpseutilities;

import de.maxhenkel.corpse.entities.CorpseEntity;
import dev.corpseutilities.core.DurationFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Server-thread state machine: discovery -> warmup -> revalidation -> destination -> commit. */
public final class CorpseOperationService {
    public enum Operation { TELEPORT, SUMMON, LOCATE }
    private enum Stage { DISCOVERY, WARMUP, REVALIDATE, DESTINATION, EXECUTING }
    private static final int MAX_REQUESTS = 32;
    private static final int MAX_CANDIDATES = 16;
    private static final int LOAD_TIMEOUT = 200;
    private final Map<UUID, Request> requests = new HashMap<>();
    private final Map<UUID, Long> nextLookup = new HashMap<>();
    private long tick;
    public final CorpseService corpses = new CorpseService();

    private static final class Request implements AutoCloseable {
        final UUID playerId;
        final Operation operation;
        final WarmupManager monitor;
        final List<UUID> candidates;
        Stage stage = Stage.DISCOVERY;
        int candidate;
        UUID corpseId;
        ServerLevel source;
        long sourceChunk;
        ServerLevel destination;
        Vec3 target;
        ChunkLease lease;
        ChunkLease destinationLease;
        long loadDeadline;

        Request(ServerPlayer player, Operation operation, List<UUID> candidates, long tick) {
            playerId = player.getUUID();
            this.operation = operation;
            this.candidates = candidates;
            monitor = new WarmupManager(player);
            loadDeadline = tick + LOAD_TIMEOUT;
        }

        void releaseSource() {
            if (lease != null) lease.close();
            lease = null;
        }

        @Override
        public void close() {
            releaseSource();
            if (destinationLease != null) destinationLease.close();
            destinationLease = null;
        }
    }

    public boolean isPending(UUID player) { return requests.containsKey(player); }

    private static boolean enabled(Operation operation) {
        return switch (operation) {
            case TELEPORT -> ServerConfig.enableTeleport();
            case SUMMON -> ServerConfig.enableSummon();
            case LOCATE -> ServerConfig.enableLocate();
        };
    }

    public int request(ServerPlayer player, Operation operation) {
        MinecraftServer server = player.server;
        if (!server.isSameThread()) throw new IllegalStateException("Commands must run on the server thread");
        if (!enabled(operation)) return reject(player, "disabled");
        if (!CorpseIndex.get(server).healthy()) return reject(player, "index_unavailable");
        if (!eligible(player)) return reject(player, "ineligible");
        if (requests.containsKey(player.getUUID()) || requests.size() >= MAX_REQUESTS) return reject(player, "busy");
        if (tick < nextLookup.getOrDefault(player.getUUID(), 0L)) return reject(player, "throttled");
        nextLookup.put(player.getUUID(), tick + 20);
        if (operation != Operation.LOCATE) {
            if (ServerConfig.isDimensionDisabled(player.level().dimension().location().toString())) return reject(player, "restricted");
            long seconds = CooldownManager.remainingSecondsCeil(server, player.getUUID(), System.currentTimeMillis());
            if (seconds > 0) return reject(player, "cooldown", seconds);
        }
        List<UUID> candidates = CorpseIndex.get(server).recordsForOwner(player.getUUID()).stream()
                .limit(MAX_CANDIDATES + 1L).map(CorpseRecord::getCorpseUuid).toList();
        if (candidates.isEmpty()) return reject(player, "no_corpse");
        requests.put(player.getUUID(), new Request(player, operation, candidates, tick));
        Messages.send(player, "loading");
        return 1;
    }

    private static boolean eligible(ServerPlayer player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && !player.isSleeping() && !player.isPassenger() && !player.isVehicle();
    }

    public void tick(MinecraftServer server) {
        tick++;
        corpses.tick();
        if (tick % 1200 == 0) CorpseIndex.get(server).pruneExpiredCooldowns(System.currentTimeMillis());
        nextLookup.values().removeIf(deadline -> deadline <= tick);
        // Events fired by a teleport can remove other requests; don't execute through a live map iterator.
        for (Request request : new ArrayList<>(requests.values())) {
            if (requests.get(request.playerId) != request) continue;
            ServerPlayer player = server.getPlayerList().getPlayer(request.playerId);
            if (player == null) { finish(request); continue; }
            try {
                String cancellation = request.monitor.cancellation(player, request.operation != Operation.LOCATE);
                if (cancellation != null) { fail(request, player, cancellation); continue; }
                if (!enabled(request.operation)) { fail(request, player, "disabled"); continue; }
                if (!eligible(player)) { fail(request, player, "ineligible"); continue; }
                advance(server, player, request);
            } catch (RuntimeException e) {
                CorpseUtilities.LOGGER.error("Corpse request failed: player={} operation={} corpse={}",
                        request.playerId, request.operation, request.corpseId, e);
                fail(request, player, "failed");
            }
        }
    }

    private void advance(MinecraftServer server, ServerPlayer player, Request request) {
        if (request.stage == Stage.WARMUP) {
            if (request.monitor.tick(player, tick)) {
                request.stage = Stage.REVALIDATE;
                request.loadDeadline = tick + LOAD_TIMEOUT;
            }
            return;
        }
        if (tick >= request.loadDeadline) { fail(request, player, "load_failed"); return; }
        if (request.stage == Stage.DESTINATION) { execute(server, player, request); return; }

        CorpseIndex index = CorpseIndex.get(server);
        if (request.stage == Stage.DISCOVERY && request.corpseId == null) {
            if (request.candidate >= Math.min(MAX_CANDIDATES, request.candidates.size())) {
                fail(request, player, request.candidates.size() > MAX_CANDIDATES ? "lookup_limit" : "no_corpse");
                return;
            }
            request.corpseId = request.candidates.get(request.candidate++);
        }
        CorpseRecord record = index.get(request.corpseId);
        if (record == null || !record.getOwnerUuid().equals(player.getUUID())) { nextCandidate(request, player); return; }
        ServerLevel source = CorpseService.level(server, record.getDimension());
        if (source == null) { fail(request, player, "load_failed"); return; }
        if (request.operation != Operation.LOCATE && ServerConfig.isDimensionDisabled(record.getDimension())) {
            fail(request, player, "restricted"); return;
        }
        BlockPos recordedPosition = BlockPos.containing(record.getX(), record.getY(), record.getZ());
        long sourceChunk = net.minecraft.world.level.ChunkPos.asLong(recordedPosition);
        if (request.lease == null || request.source != source || request.sourceChunk != sourceChunk) {
            request.releaseSource();
            request.source = source;
            request.sourceChunk = sourceChunk;
            request.lease = new ChunkLease(source, recordedPosition, 0);
            return;
        }
        if (!request.lease.ready()) return;
        CorpseEntity corpse = CorpseService.live(source, request.corpseId, player.getUUID());
        if (corpse == null) {
            // Only an entity-ready chunk can establish absence, never a historical death or timeout.
            index.remove(request.corpseId);
            nextCandidate(request, player);
            return;
        }
        if (!CorpseService.usable(corpse)) { nextCandidate(request, player); return; }
        if (request.operation == Operation.LOCATE) {
            Messages.send(player, "located", corpse.blockPosition().getX(), corpse.blockPosition().getY(),
                    corpse.blockPosition().getZ(), source.dimension().location().toString(),
                    DurationFormat.format(Math.max(0L, (System.currentTimeMillis() - record.getCreatedAtMillis()) / 1000)));
            finish(request);
            return;
        }
        if (!validate(player, request, record, corpse)) return;
        if (request.stage == Stage.DISCOVERY) {
            request.releaseSource();
            request.monitor.start(tick);
            request.stage = Stage.WARMUP;
            Messages.send(player, "pending", ServerConfig.warmupSeconds());
        } else {
            request.destination = request.operation == Operation.TELEPORT ? source : player.serverLevel();
            request.target = request.operation == Operation.TELEPORT ? corpse.position() : player.position();
            request.destinationLease = new ChunkLease(request.destination, BlockPos.containing(request.target),
                    ServerConfig.safeTeleportRadius() + 3);
            request.loadDeadline = tick + LOAD_TIMEOUT;
            request.stage = Stage.DESTINATION;
        }
    }

    private void nextCandidate(Request request, ServerPlayer player) {
        if (request.stage != Stage.DISCOVERY) { fail(request, player, "no_corpse"); return; }
        request.releaseSource();
        request.corpseId = null;
    }

    private boolean validate(ServerPlayer player, Request request, CorpseRecord record, CorpseEntity corpse) {
        if (ServerConfig.isDimensionDisabled(player.level().dimension().location().toString())
                || ServerConfig.isDimensionDisabled(corpse.level().dimension().location().toString())) {
            fail(request, player, "restricted"); return false;
        }
        if (corpse.isPassenger() || corpse.isVehicle()) { fail(request, player, "ineligible"); return false; }
        if (corpse.level() != player.level()) {
            if (request.operation == Operation.SUMMON) { fail(request, player, "cross_summon"); return false; }
            if (!ServerConfig.allowCrossDimension()) { fail(request, player, "cross_disabled"); return false; }
        }
        if (record.isExpired(ServerConfig.maxCorpseAgeSeconds(), System.currentTimeMillis())) {
            fail(request, player, "expired"); return false;
        }
        if (record.isUsageExhausted(ServerConfig.maxUsesPerCorpse())) { fail(request, player, "limit"); return false; }
        long seconds = CooldownManager.remainingSecondsCeil(player.server, player.getUUID(), System.currentTimeMillis());
        if (seconds > 0) { fail(request, player, "cooldown", seconds); return false; }
        return true;
    }

    private void execute(MinecraftServer server, ServerPlayer player, Request request) {
        if (!request.destinationLease.ready()) return;
        CorpseEntity corpse = CorpseService.live(request.source, request.corpseId, player.getUUID());
        CorpseRecord record = CorpseIndex.get(server).get(request.corpseId);
        if (corpse == null || record == null || !CorpseService.usable(corpse)) { fail(request, player, "no_corpse"); return; }
        if (!validate(player, request, record, corpse)) return;
        Vec3 currentTarget = request.operation == Operation.TELEPORT ? corpse.position() : player.position();
        // If movement is allowed, refuse an outdated destination rather than loading an unbounded path.
        if (currentTarget.distanceToSqr(request.target) > 1) { fail(request, player, "cancelled_movement"); return; }
        var moving = request.operation == Operation.TELEPORT ? player : corpse;
        var destination = SafePositionResolver.findSafeNear(request.destination, currentTarget,
                ServerConfig.safeTeleportRadius(), moving);
        if (destination.isEmpty() || !SafePositionResolver.isSafe(request.destination, destination.get(), moving)) {
            fail(request, player, "unsafe"); return;
        }
        request.stage = Stage.EXECUTING;
        boolean success = request.operation == Operation.TELEPORT
                ? TeleportService.teleportPlayer(player, request.destination, destination.get(), player.getYRot())
                : SummonService.relocate(corpse, request.destination, destination.get());
        if (!success) { fail(request, player, "failed"); return; }
        CorpseService.registerKnown((ServerLevel) corpse.level(), corpse);
        long now = System.currentTimeMillis();
        CorpseIndex.get(server).recordUse(corpse.getUUID(), now);
        CooldownManager.apply(server, player.getUUID(), now);
        if (ServerConfig.enableAuditLogging()) {
            CorpseUtilities.LOGGER.info("corpseutilities operation={} player={} corpse={} dimension={} position={} uses={}",
                    request.operation, player.getUUID(), corpse.getUUID(), request.destination.dimension().location(),
                    destination.get(), record.getUses());
        }
        finish(request);
        Messages.send(player, request.operation == Operation.TELEPORT ? "teleported" : "summoned");
    }

    public void cancel(ServerPlayer player, String reason) {
        Request request = requests.get(player.getUUID());
        if (request == null || request.stage == Stage.EXECUTING) return;
        if (reason.equals("cancelled_damage") && (!ServerConfig.cancelOnDamage() || request.operation == Operation.LOCATE)) return;
        fail(request, player, reason);
    }

    public void disconnect(UUID player) {
        Request request = requests.get(player);
        if (request != null) finish(request);
    }

    public void stop() {
        for (Request request : requests.values()) request.close();
        requests.clear();
        nextLookup.clear();
        corpses.clear();
    }

    private int reject(ServerPlayer player, String key, Object... args) {
        Messages.error(player, key, args);
        return 0;
    }

    private void fail(Request request, ServerPlayer player, String key, Object... args) {
        finish(request);
        reject(player, key, args);
    }

    private void finish(Request request) {
        requests.remove(request.playerId, request);
        request.close();
    }
}
