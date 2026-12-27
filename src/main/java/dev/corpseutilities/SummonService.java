package dev.corpseutilities;

import de.maxhenkel.corpse.entities.CorpseEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

public final class SummonService {
    private SummonService() {}

    public static boolean relocate(CorpseEntity corpse, ServerLevel destinationLevel, Vec3 destination) {
        // changeDimension removes the source before cancellable addDuringTeleport, which returns void.
        // Reject instead of risking item loss or retaining two inventories referenced by open menus.
        if (corpse.level() != destinationLevel || corpse.isRemoved()
                || corpse.isPassenger() || corpse.isVehicle()) {
            return false;
        }
        corpse.teleportTo(destination.x, destination.y, destination.z);
        corpse.setDeltaMovement(Vec3.ZERO);
        return corpse.position().distanceToSqr(destination) < 1.0E-8;
    }
}
