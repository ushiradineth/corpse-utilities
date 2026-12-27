package dev.corpseutilities;

import com.mojang.brigadier.CommandDispatcher;
import de.maxhenkel.corpse.corelib.death.Death;
import de.maxhenkel.corpse.entities.CorpseEntity;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("corpseutilities")
@PrefixGameTestTemplate(false)
@SuppressWarnings("removal")
public class CorpseUtilitiesGameTests {
    private record Harness(CorpseOperationService operations, CorpseEventHandler events, ServerPlayer player,
                           CommandDispatcher<CommandSourceStack> dispatcher, GameTestHelper helper, List<String> messages) implements AutoCloseable {
        int command(String command, int permission) {
            try { return dispatcher.execute(command, player.createCommandSourceStack().withPermission(permission)); }
            catch (Exception e) { throw new AssertionError(e); }
        }
        @Override public void close() {
            operations.stop();
            NeoForge.EVENT_BUS.unregister(events);
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    private static Harness harness(GameTestHelper helper) {
        floor(helper);
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "cu_test"), false);
        List<String> messages = new java.util.ArrayList<>();
        ServerPlayer player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                cookie.gameProfile(), cookie.clientInformation()) {
            @Override public void sendSystemMessage(net.minecraft.network.chat.Component text, boolean overlay) {
                messages.add(text.getString());
                super.sendSystemMessage(text, overlay);
            }
        };
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        Vec3 pos = at(helper, 1, 1, 1);
        player.teleportTo(pos.x, pos.y, pos.z);
        player.setNoGravity(true);
        CorpseOperationService service = new CorpseOperationService();
        CorpseEventHandler events = new CorpseEventHandler(service);
        NeoForge.EVENT_BUS.register(events);
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        CorpseCommands.register(dispatcher, service);
        return new Harness(service, events, player, dispatcher, helper, messages);
    }

    private static Vec3 at(GameTestHelper helper, int x, int y, int z) {
        return Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(x, y, z)));
    }

    private static void floor(GameTestHelper helper) {
        for (int x = 0; x < 7; x++) for (int z = 0; z < 7; z++) {
            helper.setBlock(x, 0, z, Blocks.STONE);
            for (int y = 1; y < 4; y++) helper.setBlock(x, y, z, Blocks.AIR);
        }
    }

    private static CorpseEntity corpse(ServerLevel level, UUID owner, Vec3 position, long created, boolean empty) {
        var inventory = NonNullList.withSize(36, ItemStack.EMPTY);
        if (!empty) inventory.set(0, new ItemStack(Items.DIAMOND, 3));
        Death death = new Death.Builder(owner, UUID.randomUUID()).playerName("Test owner")
                .mainInventory(inventory).timestamp(created).build();
        CorpseEntity corpse = new CorpseEntity(level);
        CompoundTag tag = corpse.saveWithoutId(new CompoundTag());
        tag.put("Death", death.toNBT(level.registryAccess()));
        tag.putInt("Age", 200);
        corpse.load(tag);
        corpse.moveTo(position);
        corpse.setNoGravity(true);
        if (!level.addFreshEntity(corpse)) throw new AssertionError("Corpse insertion failed");
        CorpseService.registerKnown(level, corpse);
        return corpse;
    }

    private static CorpseEntity corpse(Harness h, boolean empty) {
        return corpse(h.helper.getLevel(), h.player.getUUID(), at(h.helper, 4, 1, 4), System.currentTimeMillis(), empty);
    }

    private static void noCharge(Harness h, CorpseEntity corpse) {
        var index = CorpseIndex.get(h.player.server);
        if (corpse != null && index.get(corpse.getUUID()) != null) {
            h.helper.assertTrue(index.get(corpse.getUUID()).getUses() == 0, "failure/locate must not consume a use");
        }
        h.helper.assertTrue(index.cooldownUntil(h.player.getUUID()) == 0, "failure/locate must not consume cooldown");
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public void nonOperatorTeleportAndSharedLimits(GameTestHelper helper) {
        Harness h = harness(helper);
        CorpseEntity corpse = corpse(h, false);
        helper.assertTrue(h.command("corpse tp", 0) == 1, "non-op command accepted");
        helper.assertTrue(h.command("corpse summon", 0) == 0, "spam rejected while pending");
        helper.runAfterDelay(160, () -> {
            helper.assertFalse(h.operations.isPending(h.player.getUUID()), "operation should finish");
            helper.assertTrue(h.player.distanceTo(corpse) < 4, "player arrives near owned corpse");
            helper.assertTrue(CorpseIndex.get(h.player.server).get(corpse.getUUID()).getUses() == 1, "one use consumed");
            helper.assertTrue(h.command("corpse summon", 0) == 0, "summon shares teleport cooldown");
            // Remove cooldown as a test fixture to exercise the independent corpse limit.
            CorpseIndex.get(h.player.server).setCooldownUntil(h.player.getUUID(), 0);
            helper.runAfterDelay(22, () -> {
                h.command("corpse summon", 0);
                helper.runAfterDelay(30, () -> {
                    helper.assertFalse(h.operations.isPending(h.player.getUUID()), "exhausted corpse rejected before warmup");
                    helper.assertTrue(CorpseIndex.get(h.player.server).get(corpse.getUUID()).getUses() == 1, "usage limit preserved");
                    h.close(); helper.succeed();
                });
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 250)
    public void operatorSummonPreservesAllPersistentData(GameTestHelper helper) {
        Harness h = harness(helper);
        CorpseEntity corpse = corpse(h, false);
        corpse.getDeath().getAdditionalItems().add(new ItemStack(Items.EMERALD, 7));
        corpse.getPersistentData().putString("other_mod", "preserve me");
        CompoundTag before = corpse.saveWithoutId(new CompoundTag());
        h.command("corpse summon", 4);
        helper.runAfterDelay(160, () -> {
            helper.assertTrue(helper.getLevel().getEntity(corpse.getUUID()) == corpse, "same authoritative entity");
            helper.assertTrue(corpse.distanceTo(h.player) < 4, "summoned near player");
            CompoundTag after = corpse.saveWithoutId(new CompoundTag());
            helper.assertTrue(before.getCompound("Death").equals(after.getCompound("Death")), "all inventory/equipment/death metadata unchanged");
            helper.assertTrue(after.getInt("Age") >= before.getInt("Age"), "age never reset");
            helper.assertTrue("preserve me".equals(corpse.getPersistentData().getString("other_mod")), "attachments retained");
            helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class, corpse.getBoundingBox().inflate(6)).isEmpty(), "no dropped duplicates");
            h.close(); helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public void noCorpseAndNearbyStranger(GameTestHelper helper) {
        Harness h = harness(helper);
        CorpseEntity stranger = corpse(helper.getLevel(), UUID.randomUUID(), at(helper, 3, 1, 3), System.currentTimeMillis(), false);
        Vec3 original = h.player.position();
        helper.assertTrue(h.command("corpse tp", 0) == 0, "must not select stranger's corpse");
        helper.assertFalse(CorpseService.isOwnedBy(stranger, h.player.getUUID()), "authenticated owner enforced");
        helper.assertTrue(h.player.position().equals(original), "player not moved");
        noCharge(h, null); h.close(); helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 250)
    public void latestExistingWithStaleAndLootedRecords(GameTestHelper helper) {
        Harness h = harness(helper);
        long now = System.currentTimeMillis();
        CorpseEntity older = corpse(helper.getLevel(), h.player.getUUID(), at(helper, 2, 1, 5), now - 2000, false);
        CorpseEntity newest = corpse(helper.getLevel(), h.player.getUUID(), at(helper, 5, 1, 5), now - 1000, false);
        corpse(helper.getLevel(), h.player.getUUID(), at(helper, 5, 1, 2), now, true);
        UUID stale = UUID.randomUUID();
        Vec3 pos = at(helper, 3, 1, 3);
        CorpseIndex.get(h.player.server).put(new CorpseRecord(stale, h.player.getUUID(), "minecraft:overworld",
                pos.x, pos.y, pos.z, now + 1, now, 0, 0));
        h.command("corpse tp", 0);
        helper.runAfterDelay(160, () -> {
            var index = CorpseIndex.get(h.player.server);
            helper.assertTrue(index.get(stale) == null, "stale entity-ready record reconciled");
            helper.assertTrue(index.get(newest.getUUID()).getUses() == 1, "latest existing non-empty corpse selected");
            helper.assertTrue(index.get(older.getUUID()).getUses() == 0, "older corpse not used");
            h.close(); helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public void locateIsFreeEvenWithExhaustedLimits(GameTestHelper helper) {
        Harness h = harness(helper);
        CorpseEntity corpse = corpse(h, false);
        var index = CorpseIndex.get(h.player.server);
        index.recordUse(corpse.getUUID(), System.currentTimeMillis());
        long until = System.currentTimeMillis() + 60000;
        index.setCooldownUntil(h.player.getUUID(), until);
        h.command("corpse locate", 0);
        helper.runAfterDelay(30, () -> {
            helper.assertFalse(h.operations.isPending(h.player.getUUID()), "locate completed despite cooldown and limit");
            helper.assertTrue(index.get(corpse.getUUID()).getUses() == 1 && index.cooldownUntil(h.player.getUUID()) == until, "locate changes neither allowance");
            h.close(); helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public void movementCancelsWarmup(GameTestHelper helper) {
        Harness h = harness(helper); CorpseEntity corpse = corpse(h, false);
        h.command("corpse tp", 0);
        helper.runAfterDelay(20, () -> h.player.teleportTo(h.player.getX() + 1, h.player.getY(), h.player.getZ()));
        helper.runAfterDelay(30, () -> {
            helper.assertFalse(h.operations.isPending(h.player.getUUID()), "movement cancels");
            noCharge(h, corpse); h.close(); helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public void damageCancelsWarmup(GameTestHelper helper) {
        Harness h = harness(helper); CorpseEntity corpse = corpse(h, false);
        h.command("corpse tp", 0);
        helper.runAfterDelay(80, () -> h.player.hurt(h.player.damageSources().generic(), 1));
        helper.runAfterDelay(90, () -> {
            helper.assertFalse(h.operations.isPending(h.player.getUUID()), "damage event cancels");
            noCharge(h, corpse); h.close(); helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public void disconnectCancelsWithoutLosingCooldown(GameTestHelper helper) {
        Harness h = harness(helper); CorpseEntity corpse = corpse(h, false);
        h.command("corpse tp", 0);
        helper.runAfterDelay(20, () -> {
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(h.player));
            helper.assertFalse(h.operations.isPending(h.player.getUUID()), "logout event releases request");
            noCharge(h, corpse);
            long until = System.currentTimeMillis() + 60000;
            CorpseIndex.get(h.player.server).setCooldownUntil(h.player.getUUID(), until);
            h.operations.disconnect(h.player.getUUID());
            helper.assertTrue(CooldownManager.remainingMillis(h.player.server, h.player.getUUID(), System.currentTimeMillis()) > 0, "session cleanup retains cooldown");
            h.close(); helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public void dimensionAndDeathEventsCancel(GameTestHelper helper) {
        Harness h = harness(helper); CorpseEntity corpse = corpse(h, false);
        h.command("corpse tp", 0);
        helper.runAfterDelay(20, () -> {
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerChangedDimensionEvent(h.player, Level.OVERWORLD, Level.NETHER));
            helper.assertFalse(h.operations.isPending(h.player.getUUID()), "dimension event cancels");
            noCharge(h, corpse);
            h.command("corpse tp", 0);
            NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.living.LivingDeathEvent(h.player, h.player.damageSources().generic()));
            helper.assertFalse(h.operations.isPending(h.player.getUUID()), "death event cancels");
            noCharge(h, corpse); h.close(); helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 250)
    public void lootedDuringWarmupIsRejected(GameTestHelper helper) {
        Harness h = harness(helper); CorpseEntity corpse = corpse(h, false);
        h.command("corpse summon", 0);
        helper.runAfterDelay(40, () -> corpse.getDeath().getMainInventory().set(0, ItemStack.EMPTY));
        helper.runAfterDelay(160, () -> {
            helper.assertFalse(h.operations.isPending(h.player.getUUID()), "looted corpse rejected on revalidation");
            noCharge(h, corpse); h.close(); helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public void crossDimensionSummonFailsWithoutMutation(GameTestHelper helper) {
        Harness h = harness(helper); CorpseEntity corpse = corpse(h, false);
        CompoundTag before = corpse.saveWithoutId(new CompoundTag());
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        helper.assertFalse(SummonService.relocate(corpse, nether, new Vec3(8, 65, 8)), "unsafe dimension replacement disabled");
        helper.assertTrue(before.equals(corpse.saveWithoutId(new CompoundTag())), "failed relocation preserves all NBT");
        helper.assertTrue(helper.getLevel().getEntity(corpse.getUUID()) == corpse, "source remains authoritative");
        helper.assertTrue(nether.getEntity(corpse.getUUID()) == null, "no destination clone");
        noCharge(h, corpse); h.close(); helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public void safetyChecksWholeFootprintAndHazards(GameTestHelper helper) {
        Harness h = harness(helper); CorpseEntity corpse = corpse(h, false);
        Vec3 target = at(helper, 3, 1, 2);
        helper.assertTrue(SafePositionResolver.isSafe(helper.getLevel(), target, h.player), "clear supported ground accepted");
        helper.setBlock(3, 0, 2, Blocks.OAK_SLAB);
        helper.assertFalse(SafePositionResolver.isSafe(helper.getLevel(), target, h.player), "partial ground rejected");
        helper.setBlock(3, 0, 2, Blocks.STONE);
        helper.setBlock(4, 1, 2, Blocks.CACTUS);
        helper.assertFalse(SafePositionResolver.isSafe(helper.getLevel(), target, h.player), "adjacent hazard rejected");
        helper.setBlock(4, 1, 2, Blocks.STONE);
        helper.assertFalse(SafePositionResolver.isSafe(helper.getLevel(), target, corpse), "corpse footprint hits adjacent solid block");
        helper.assertFalse(SafePositionResolver.isSafe(helper.getLevel(), new Vec3(target.x, -1000, target.z), h.player), "void rejected");
        helper.setBlock(4, 1, 2, Blocks.AIR);
        helper.setBlock(3, 1, 2, Blocks.LAVA);
        helper.assertFalse(SafePositionResolver.isSafe(helper.getLevel(), target, h.player), "lava rejected");
        h.close(); helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public void indexRoundtripRetainsOwnershipAgePositionUsesCooldown(GameTestHelper helper) {
        Harness h = harness(helper); CorpseEntity corpse = corpse(h, false);
        CorpseIndex index = CorpseIndex.get(h.player.server);
        index.recordUse(corpse.getUUID(), 123);
        index.setCooldownUntil(h.player.getUUID(), 987654321);
        CompoundTag saved = index.save(new CompoundTag(), helper.getLevel().registryAccess());
        CorpseIndex restored = CorpseIndex.load(saved, helper.getLevel().registryAccess());
        helper.assertTrue(saved.equals(restored.save(new CompoundTag(), helper.getLevel().registryAccess())), "SavedData roundtrip lossless");
        helper.assertTrue(restored.get(corpse.getUUID()).getUses() == 1, "use count retained");
        helper.assertTrue(restored.cooldownUntil(h.player.getUUID()) == 987654321, "cooldown retained");
        helper.assertTrue(restored.recordsForOwner(h.player.getUUID()).size() == 1, "owner index rebuilt");
        h.close(); helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public void malformedLedgerFailsClosedAndKeepsOriginalData(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        CompoundTag bad = new CompoundTag();
        bad.putUUID("CorpseUuid", UUID.randomUUID());
        bad.putString("Dimension", "minecraft:overworld");
        var corpses = new net.minecraft.nbt.ListTag();
        corpses.add(bad);
        CompoundTag original = new CompoundTag();
        original.put("Corpses", corpses);
        CorpseIndex index = CorpseIndex.load(original.copy(), registries);
        helper.assertFalse(index.healthy(), "malformed ledger must not be trusted");
        UUID id = UUID.randomUUID();
        index.put(new CorpseRecord(id, UUID.randomUUID(), "minecraft:overworld", 0, 64, 0, 1, 1, 0, 0));
        helper.assertTrue(index.get(id) == null, "damaged ledger accepts no writes");
        helper.assertTrue(original.equals(index.save(new CompoundTag(), registries)), "original data kept for repair");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public void commandTreePreservesExistingHandlers(GameTestHelper helper) {
        Harness h = harness(helper);
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        dispatcher.register(Commands.literal("corpse").executes(context -> 42)
                .then(Commands.literal("tp").executes(context -> 17))
                .then(Commands.literal("other").executes(context -> 31)));
        CorpseCommands.register(dispatcher, h.operations);
        try {
            var source = h.player.createCommandSourceStack().withPermission(0);
            helper.assertTrue(dispatcher.execute("corpse", source) == 42, "root handler unchanged");
            helper.assertTrue(dispatcher.execute("corpse tp", source) == 17, "conflicting child unchanged");
            helper.assertTrue(dispatcher.execute("corpse other", source) == 31, "unrelated child unchanged");
        } catch (Exception e) { throw new AssertionError(e); }
        h.close(); helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public void englishFallbackWorksWithoutAddonTranslations(GameTestHelper helper) {
        helper.assertTrue(Messages.text("cooldown", 12).getString().equals("Wait 12 seconds before teleporting or summoning again."), "readable fallback text");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 600)
    public void crossDimensionPlayerTeleport(GameTestHelper helper) {
        Harness h = harness(helper);
        ServerLevel nether = h.player.server.getLevel(Level.NETHER);
        Vec3 target = new Vec3(2000.5, 65, 2000.5);
        // World generation is test setup, not part of the authoritative command path.
        for (int x = 1990; x <= 2010; x++) for (int z = 1990; z <= 2010; z++) {
            nether.setBlock(new BlockPos(x, 64, z), Blocks.NETHERRACK.defaultBlockState(), 3);
            for (int y = 65; y < 70; y++) nether.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 3);
        }
        CorpseEntity corpse = corpse(nether, h.player.getUUID(), target, System.currentTimeMillis(), false);
        h.command("corpse tp", 0);
        helper.runAfterDelay(180, () -> {
            helper.assertTrue(h.player.level() == nether, "player crossed dimension");
            helper.assertTrue(h.player.distanceTo(corpse) < 4, "player arrived near corpse");
            helper.assertTrue(h.player.fallDistance == 0, "no carried fall damage");
            helper.assertTrue(CorpseIndex.get(h.player.server).get(corpse.getUUID()).getUses() == 1, "travel charged once");
            h.close(); helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 1600)
    public void unloadedCorpseLoadsWithoutDeletingValidRecord(GameTestHelper helper) {
        Harness h = harness(helper);
        ServerLevel level = helper.getLevel();
        BlockPos remote = new BlockPos(300000, 65, 300000);
        level.getChunkAt(remote); // Generate fixture once; the request path never calls this.
        ChunkLease setup = new ChunkLease(level, remote, 0);
        final CorpseEntity[] fixture = {null};
        final ChunkLease[] verificationLease = {null};
        final int[] phase = {0};
        final int[] elapsed = {0};
        helper.onEachTick(() -> {
            elapsed[0]++;
            if (phase[0] == 0 && setup.ready()) {
                fixture[0] = corpse(level, h.player.getUUID(), Vec3.atBottomCenterOf(remote), System.currentTimeMillis(), false);
                setup.close();
                phase[0] = 1;
            } else if (phase[0] == 1 && level.getEntity(fixture[0].getUUID()) == null
                    && level.getChunkSource().getChunkNow(remote.getX() >> 4, remote.getZ() >> 4) == null) {
                helper.assertTrue(CorpseIndex.get(h.player.server).get(fixture[0].getUUID()) != null, "unload keeps index hint");
                h.command("corpse locate", 0);
                phase[0] = 2;
            } else if (phase[0] == 2 && !h.operations.isPending(h.player.getUUID())) {
                helper.assertTrue(h.messages.stream().anyMatch(text -> text.startsWith("Your latest corpse:")),
                        "lookup should report a live corpse: " + h.messages);
                verificationLease[0] = new ChunkLease(level, remote, 0);
                phase[0] = 3;
            } else if (phase[0] == 3 && verificationLease[0].ready()) {
                var found = CorpseService.live(level, fixture[0].getUUID(), h.player.getUUID());
                helper.assertTrue(found != null, "real entity reloaded from disk");
                helper.assertTrue(found != fixture[0], "new deserialized instance, not a cached entity");
                helper.assertTrue(found.getDeath().getMainInventory().get(0).getCount() == 3, "inventory survives unload/reload");
                noCharge(h, found);
                helper.assertFalse(level.getForcedChunks().contains(net.minecraft.world.level.ChunkPos.asLong(remote)), "no permanent force flag");
                phase[0] = 4;
                verificationLease[0].close();
                h.close(); helper.succeed();
            }
            if (elapsed[0] == 1590 && phase[0] != 4) {
                setup.close(); h.close(); helper.fail("Unloaded-chunk test stalled in phase " + phase[0]);
            }
        });
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public void ledgerSurvivesSeparateServerRuns(GameTestHelper helper) {
        UUID owner = UUID.fromString("bbced8a8-4435-415c-a9c1-c7b49b065891");
        UUID id = UUID.fromString("a1213cc6-3779-4d92-87f0-986945a0dac3");
        CorpseIndex index = CorpseIndex.get(helper.getLevel().getServer());
        CorpseRecord prior = index.get(id);
        if (prior != null) {
            helper.assertTrue(prior.getUses() == 1 && prior.getOwnerUuid().equals(owner), "prior JVM's ownership and usage restored");
            helper.assertTrue(index.cooldownUntil(owner) == 4102444800000L, "prior JVM's cooldown restored");
            CorpseUtilities.LOGGER.info("RESTART_PERSISTENCE_VERIFIED");
        } else {
            index.put(new CorpseRecord(id, owner, "minecraft:overworld", 400000, 65, 400000,
                    1700000000000L, 1700000000000L, 1, 1700000001000L));
            index.setCooldownUntil(owner, 4102444800000L);
            CorpseUtilities.LOGGER.info("RESTART_PERSISTENCE_SEEDED: run GameTests again to verify disk reload");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public void expiredUpstreamCorpseCannotBeUsed(GameTestHelper helper) {
        Harness h = harness(helper); CorpseEntity corpse = corpse(h, false);
        int previous = de.maxhenkel.corpse.Main.SERVER_CONFIG.corpseForceDespawnTime.get();
        try {
            de.maxhenkel.corpse.Main.SERVER_CONFIG.corpseForceDespawnTime.set(100);
            helper.assertFalse(CorpseService.usable(corpse), "upstream force-expired corpse rejected before its next tick");
        } finally {
            de.maxhenkel.corpse.Main.SERVER_CONFIG.corpseForceDespawnTime.set(previous);
        }
        h.close(); helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 250)
    public void simultaneousPlayersCannotUseEachOthersCorpses(GameTestHelper helper) {
        Harness first = harness(helper);
        Harness second = harness(helper);
        CorpseEntity a = corpse(helper.getLevel(), first.player.getUUID(), at(helper, 2, 1, 5), System.currentTimeMillis(), false);
        CorpseEntity b = corpse(helper.getLevel(), second.player.getUUID(), at(helper, 5, 1, 5), System.currentTimeMillis(), false);
        first.command("corpse tp", 0);
        second.command("corpse tp", 0);
        helper.runAfterDelay(160, () -> {
            var index = CorpseIndex.get(first.player.server);
            helper.assertTrue(index.get(a.getUUID()).getUses() == 1 && index.get(b.getUUID()).getUses() == 1, "each player charges only their own corpse");
            helper.assertTrue(a.getDeath().getMainInventory().get(0).getCount() == 3
                    && b.getDeath().getMainInventory().get(0).getCount() == 3, "no inventory changes");
            first.close(); second.close(); helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public void missingDimensionFailsWithoutDeletingHint(GameTestHelper helper) {
        Harness h = harness(helper);
        UUID id = UUID.randomUUID();
        CorpseIndex index = CorpseIndex.get(h.player.server);
        index.put(new CorpseRecord(id, h.player.getUUID(), "missing:dimension", 0, 64, 0,
                System.currentTimeMillis(), System.currentTimeMillis(), 0, 0));
        h.command("corpse locate", 0);
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(index.get(id) != null, "unavailable world does not establish absence");
            helper.assertTrue(h.messages.contains("The corpse area could not be loaded. Try again later."), "clear load-failure feedback");
            noCharge(h, null); h.close(); helper.succeed();
        });
    }

    @GameTest(template = "empty", batch = "configuration", timeoutTicks = 80)
    public void configurationAvailabilityDimensionsAndAge(GameTestHelper helper) {
        Harness h = harness(helper);
        CorpseEntity corpse = corpse(helper.getLevel(), h.player.getUUID(), at(helper, 4, 1, 4), System.currentTimeMillis() - 60000, false);
        ServerConfig.INSTANCE.enableTeleport.set(false);
        try { helper.assertTrue(h.command("corpse tp", 0) == 0, "disabled command rejected"); }
        finally { ServerConfig.INSTANCE.enableTeleport.set(true); }
        ServerConfig.INSTANCE.disabledDimensions.set(List.of("minecraft:overworld"));
        try { helper.assertTrue(h.command("corpse summon", 0) == 0, "restricted dimension rejected"); }
        finally { ServerConfig.INSTANCE.disabledDimensions.set(List.of()); }
        h.operations.stop();
        ServerConfig.INSTANCE.maxCorpseAgeSeconds.set(1L);
        h.command("corpse tp", 0);
        helper.runAfterDelay(20, () -> {
            try {
                helper.assertTrue(h.messages.contains("Your latest corpse is too old to teleport to or summon."), "max age enforced");
                noCharge(h, corpse);
            } finally {
                ServerConfig.INSTANCE.maxCorpseAgeSeconds.set(-1L);
                h.close();
            }
            helper.succeed();
        });
    }
}
