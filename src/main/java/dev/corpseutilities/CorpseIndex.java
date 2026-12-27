package dev.corpseutilities;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Persistent index of live corpses, stored as SavedData in the overworld
 * ({@code data/corpseutilities_index.dat}) so it survives restarts.
 *
 * <p>Upstream Corpse has no authoritative live-corpse index: corelib's
 * DeathManager only stores historical death files, which survive after a
 * corpse has despawned or been looted. This index therefore only ever acts
 * as a hint; the operation state machine verifies the live entity after
 * asynchronous chunk/entity loading before using or pruning a record.</p>
 *
 * <p>Also stores per-player shared tp/summon cooldown expiries when
 * {@code persistCooldowns} is enabled. Server-thread only.</p>
 */
public final class CorpseIndex extends SavedData {
    public static final String NAME = "corpseutilities_index";
    private static final SavedData.Factory<CorpseIndex> FACTORY = new SavedData.Factory<>(CorpseIndex::new, CorpseIndex::load);

    private final Map<UUID, CorpseRecord> byCorpseUuid = new LinkedHashMap<>();
    private final Map<UUID, Set<UUID>> byOwner = new HashMap<>();
    private final Map<UUID, Long> cooldownUntilByPlayer = new HashMap<>();
    private CompoundTag quarantined;

    private CorpseIndex() {
    }

    public static CorpseIndex get(MinecraftServer server) {
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            throw new IllegalStateException("Overworld is not loaded yet");
        }
        return overworld.getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    public static CorpseIndex load(CompoundTag tag, HolderLookup.Provider registries) {
        CorpseIndex index = new CorpseIndex();
        try {
            ListTag corpses = tag.getList("Corpses", Tag.TAG_COMPOUND);
            for (Tag entry : corpses) {
                if (!(entry instanceof CompoundTag corpseTag)) {
                    continue;
                }
                try {
                    CorpseRecord record = fromTag(corpseTag);
                    index.put(record);
                } catch (RuntimeException e) {
                    index.quarantined = tag.copy();
                    CorpseUtilities.LOGGER.error("Malformed corpse ledger; requests disabled until the ledger is repaired", e);
                }
            }
            ListTag cooldowns = tag.getList("Cooldowns", Tag.TAG_COMPOUND);
            for (Tag entry : cooldowns) {
                if (!(entry instanceof CompoundTag cooldownTag) || !cooldownTag.hasUUID("Player")) {
                    continue;
                }
                long until = cooldownTag.getLong("Until");
                if (until > 0) {
                    index.cooldownUntilByPlayer.put(cooldownTag.getUUID("Player"), until);
                }
            }
        } catch (RuntimeException e) {
            index.quarantined = tag.copy();
            CorpseUtilities.LOGGER.error("Failed to load corpse ledger; requests disabled", e);
        }
        index.setDirty(false);
        return index;
    }

    public boolean healthy() { return quarantined == null; }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (!healthy()) return quarantined.copy();
        ListTag corpses = new ListTag();
        for (CorpseRecord record : byCorpseUuid.values()) {
            corpses.add(toTag(record));
        }
        tag.put("Corpses", corpses);

        ListTag cooldowns = new ListTag();
        if (ServerConfig.persistCooldowns()) {
            for (Map.Entry<UUID, Long> entry : cooldownUntilByPlayer.entrySet()) {
                CompoundTag cooldownTag = new CompoundTag();
                cooldownTag.putUUID("Player", entry.getKey());
                cooldownTag.putLong("Until", entry.getValue());
                cooldowns.add(cooldownTag);
            }
        }
        tag.put("Cooldowns", cooldowns);
        return tag;
    }

    private static CompoundTag toTag(CorpseRecord record) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("CorpseUuid", record.getCorpseUuid());
        tag.putUUID("OwnerUuid", record.getOwnerUuid());
        tag.putString("Dimension", record.getDimension());
        tag.putDouble("X", record.getX());
        tag.putDouble("Y", record.getY());
        tag.putDouble("Z", record.getZ());
        tag.putLong("CreatedAt", record.getCreatedAtMillis());
        tag.putLong("LastSeen", record.getLastSeenMillis());
        tag.putInt("Uses", record.getUses());
        tag.putLong("LastUsed", record.getLastUsedMillis());
        return tag;
    }

    private static CorpseRecord fromTag(CompoundTag tag) {
        if (!tag.hasUUID("CorpseUuid") || !tag.hasUUID("OwnerUuid") || tag.getInt("Uses") < 0
                || !Double.isFinite(tag.getDouble("X")) || !Double.isFinite(tag.getDouble("Y"))
                || !Double.isFinite(tag.getDouble("Z"))
                || net.minecraft.resources.ResourceLocation.tryParse(tag.getString("Dimension")) == null) {
            throw new IllegalArgumentException("Invalid corpse ledger record");
        }
        return new CorpseRecord(
                tag.getUUID("CorpseUuid"),
                tag.getUUID("OwnerUuid"),
                tag.getString("Dimension"),
                tag.getDouble("X"),
                tag.getDouble("Y"),
                tag.getDouble("Z"),
                tag.getLong("CreatedAt"),
                tag.getLong("LastSeen"),
                tag.getInt("Uses"),
                tag.getLong("LastUsed"));
    }

    public CorpseRecord get(UUID corpseUuid) {
        return byCorpseUuid.get(corpseUuid);
    }

    /** Inserts a complete record. Position and usage updates have separate mutation methods. */
    public void put(CorpseRecord record) {
        if (!healthy()) return;
        CorpseRecord previous = byCorpseUuid.get(record.getCorpseUuid());
        if (previous != null && !previous.getOwnerUuid().equals(record.getOwnerUuid())) {
            throw new IllegalStateException("Corpse owner changed for " + record.getCorpseUuid());
        }
        byCorpseUuid.put(record.getCorpseUuid(), record);
        byOwner.computeIfAbsent(record.getOwnerUuid(), ignored -> new HashSet<>()).add(record.getCorpseUuid());
        setDirty();
    }

    public void updatePosition(UUID corpseUuid, String dimension, double x, double y, double z, long nowMillis) {
        if (!healthy()) return;
        CorpseRecord record = byCorpseUuid.get(corpseUuid);
        if (record != null) {
            record.updatePosition(dimension, x, y, z, nowMillis);
            setDirty();
        }
    }

    public void recordUse(UUID corpseUuid, long nowMillis) {
        if (!healthy()) return;
        CorpseRecord record = byCorpseUuid.get(corpseUuid);
        if (record != null) {
            record.recordUse(nowMillis);
            setDirty();
        }
    }

    public void remove(UUID corpseUuid) {
        if (!healthy()) return;
        CorpseRecord removed = byCorpseUuid.remove(corpseUuid);
        if (removed != null) {
            Set<UUID> owned = byOwner.get(removed.getOwnerUuid());
            owned.remove(corpseUuid);
            if (owned.isEmpty()) byOwner.remove(removed.getOwnerUuid());
            setDirty();
        }
    }

    /** All indexed corpses of one owner, latest first. */
    public List<CorpseRecord> recordsForOwner(UUID ownerUuid) {
        List<CorpseRecord> result = new ArrayList<>();
        for (UUID id : byOwner.getOrDefault(ownerUuid, Set.of())) {
            result.add(byCorpseUuid.get(id));
        }
        result.sort(CorpseRecord.LATEST_FIRST);
        return result;
    }

    /** Cooldown expiry epoch millis for a player, or 0 if none. In-memory regardless of persistCooldowns. */
    public long cooldownUntil(UUID playerUuid) {
        return cooldownUntilByPlayer.getOrDefault(playerUuid, 0L);
    }

    public void setCooldownUntil(UUID playerUuid, long untilMillis) {
        if (!healthy()) return;
        cooldownUntilByPlayer.put(playerUuid, untilMillis);
        setDirty();
    }

    /** Drops expired cooldown entries (called opportunistically). */
    public void pruneExpiredCooldowns(long nowMillis) {
        if (!healthy()) return;
        boolean removed = cooldownUntilByPlayer.values().removeIf(until -> until <= nowMillis);
        if (removed) {
            setDirty();
        }
    }

    public int size() {
        return byCorpseUuid.size();
    }
}
