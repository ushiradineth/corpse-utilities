package dev.corpseutilities;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Player relocation. Uses the vanilla {@code ServerPlayer.teleportTo(ServerLevel, ...)}
 * overload, which handles same-dimension teleports and cross-dimension
 * transitions (including dismounting) without elevated permissions and
 * without ever issuing a server command.
 */
public final class TeleportService {
    private TeleportService() {
    }

    /**
     * Teleports the player to {@code destination} in {@code destinationLevel}.
     *
     * @return true only when the player provably ended up in the destination
     *         dimension (guards against a cancelled dimension travel hook).
     */
    public static boolean teleportPlayer(ServerPlayer player, ServerLevel destinationLevel, Vec3 destination, float yaw) {
        player.teleportTo(destinationLevel, destination.x, destination.y, destination.z, yaw, 0.0F);
        boolean arrived = player.level() == destinationLevel && !player.isRemoved()
                && destinationLevel.getEntity(player.getUUID()) == player
                && player.position().distanceToSqr(destination) < 1.0E-8;
        if (arrived) {
            player.fallDistance = 0;
            player.setDeltaMovement(Vec3.ZERO);
        }
        return arrived;
    }
}
