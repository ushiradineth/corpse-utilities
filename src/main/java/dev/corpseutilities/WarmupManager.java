package dev.corpseutilities;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** A request's movement origin is kept through loading, warmup and destination loading. */
public final class WarmupManager {
    private final ResourceKey<Level> dimension;
    private final Vec3 position;
    private long deadline;
    private long lastSeconds = -1;

    public WarmupManager(ServerPlayer player) {
        dimension = player.level().dimension();
        position = player.position();
    }

    public void start(long tick) {
        deadline = tick + ServerConfig.warmupSeconds() * 20L;
    }

    public String cancellation(ServerPlayer player, boolean monitorMovement) {
        if (!player.isAlive() || player.isRemoved()) return "cancelled_death";
        if (player.level().dimension() != dimension) return "cancelled_dimension";
        double tolerance = ServerConfig.movementTolerance();
        if (monitorMovement && ServerConfig.cancelOnMovement()
                && player.position().distanceToSqr(position) > tolerance * tolerance + 1.0E-9) {
            return "cancelled_movement";
        }
        return null;
    }

    public boolean tick(ServerPlayer player, long tick) {
        long remaining = (deadline - tick + 19) / 20;
        if (tick >= deadline) return true;
        if (remaining != lastSeconds) {
            lastSeconds = remaining;
            player.displayClientMessage(Messages.text("countdown", remaining), true);
        }
        return false;
    }
}
