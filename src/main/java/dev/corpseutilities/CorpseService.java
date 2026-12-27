package dev.corpseutilities;

import de.maxhenkel.corpse.entities.CorpseEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/** Live entity events populate hints, never historical death files. */
public final class CorpseService {
    private final Map<UUID, CorpseEntity> loaded = new HashMap<>();

    public void joined(CorpseEntity corpse) {
        loaded.put(corpse.getUUID(), corpse);
    }

    public void left(ServerLevel level, CorpseEntity corpse) {
        loaded.remove(corpse.getUUID(), corpse);
        Entity.RemovalReason reason = corpse.getRemovalReason();
        if (reason != null && reason.shouldDestroy()) {
            CorpseIndex.get(level.getServer()).remove(corpse.getUUID());
        } else if (reason != Entity.RemovalReason.CHANGED_DIMENSION) {
            registerKnown(level, corpse);
        }
    }

    public void tick() {
        loaded.values().removeIf(corpse -> {
            if (corpse.isRemoved()) return true;
            ServerLevel level = (ServerLevel) corpse.level();
            // Join events are cancellable and fire BEFORE insertion. Only accepted entities enter SavedData.
            if (level.getEntity(corpse.getUUID()) != corpse) return true;
            registerKnown(level, corpse);
            return false;
        });
    }

    public void clear() {
        loaded.clear();
    }

    public static ServerLevel level(MinecraftServer server, String dimension) {
        ResourceLocation location = ResourceLocation.tryParse(dimension);
        return location == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, location));
    }

    public static boolean isOwnedBy(CorpseEntity corpse, UUID owner) {
        return corpse.getCorpseUUID().filter(owner::equals).isPresent()
                && owner.equals(corpse.getDeath().getPlayerUUID());
    }

    public static CorpseEntity live(ServerLevel level, UUID id, UUID owner) {
        Entity entity = level.getEntity(id);
        return entity instanceof CorpseEntity corpse && !corpse.isRemoved() && isOwnedBy(corpse, owner)
                ? corpse : null;
    }

    public static void registerKnown(ServerLevel level, CorpseEntity corpse) {
        UUID owner = corpse.getCorpseUUID().orElse(null);
        if (owner == null || !isOwnedBy(corpse, owner)) return;
        CorpseIndex index = CorpseIndex.get(level.getServer());
        CorpseRecord previous = index.get(corpse.getUUID());
        long now = System.currentTimeMillis();
        String dimension = level.dimension().location().toString();
        if (previous == null) {
            long created = corpse.getDeath().getTimestamp();
            index.put(new CorpseRecord(corpse.getUUID(), owner, dimension,
                    corpse.getX(), corpse.getY(), corpse.getZ(), created > 0 ? created : now,
                    now, 0, 0));
        } else if (!previous.getDimension().equals(dimension) || previous.getX() != corpse.getX()
                || previous.getY() != corpse.getY() || previous.getZ() != corpse.getZ()) {
            index.updatePosition(corpse.getUUID(), dimension, corpse.getX(), corpse.getY(), corpse.getZ(), now);
        }
    }

    public static boolean usable(CorpseEntity corpse) {
        if (corpse.isRemoved() || corpse.isEmpty()) return false;
        int forceAge = de.maxhenkel.corpse.Main.SERVER_CONFIG.corpseForceDespawnTime.get();
        return forceAge <= 0 || corpse.saveWithoutId(new CompoundTag()).getInt("Age") <= forceAge;
    }
}
