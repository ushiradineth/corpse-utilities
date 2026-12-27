package dev.corpseutilities;

import de.maxhenkel.corpse.entities.CorpseEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class CorpseEventHandler {
    private final CorpseOperationService operations;
    public CorpseEventHandler(CorpseOperationService operations) { this.operations = operations; }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void join(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel && event.getEntity() instanceof CorpseEntity corpse) {
            operations.corpses.joined(corpse);
        }
    }

    @SubscribeEvent
    public void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof CorpseEntity corpse) {
            operations.corpses.left(level, corpse);
        }
    }

    @SubscribeEvent
    public void tick(ServerTickEvent.Post event) { operations.tick(event.getServer()); }

    @SubscribeEvent
    public void logout(PlayerEvent.PlayerLoggedOutEvent event) { operations.disconnect(event.getEntity().getUUID()); }

    @SubscribeEvent
    public void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) operations.cancel(player, "cancelled_death");
    }

    @SubscribeEvent
    public void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) operations.cancel(player, "cancelled_dimension");
    }

    @SubscribeEvent
    public void damage(LivingDamageEvent.Post event) {
        if (event.getNewDamage() > 0 && event.getEntity() instanceof ServerPlayer player) operations.cancel(player, "cancelled_damage");
    }

    @SubscribeEvent
    public void stop(ServerStoppingEvent event) { operations.stop(); }
}
