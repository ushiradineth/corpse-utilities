package dev.corpseutilities;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class SafePositionResolver {
    private SafePositionResolver() {}

    public static Optional<Vec3> findSafeNear(ServerLevel level, Vec3 target, int radius, Entity moving) {
        BlockPos center = BlockPos.containing(target);
        Vec3 best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        // Never prefer a faraway roof over a nearby clear spot at the target's height.
        for (int ring = 0; ring <= radius; ring++) {
            if (ring * ring > bestScore) break;
            for (int deltaY = 0; deltaY <= 6; deltaY++) {
                for (int dy : deltaY == 0 ? new int[]{0} : new int[]{deltaY, -deltaY}) {
                    for (int dx = -ring; dx <= ring; dx++) {
                        for (int dz = -ring; dz <= ring; dz++) {
                            if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                            double score = dx * dx + dz * dz + dy * dy;
                            if (score >= bestScore) continue;
                            Vec3 position = Vec3.atBottomCenterOf(center.offset(dx, dy, dz));
                            if (isSafe(level, position, moving)) {
                                best = position;
                                bestScore = score;
                            }
                        }
                    }
                }
            }
        }
        return Optional.ofNullable(best);
    }

    public static boolean isSafe(ServerLevel level, Vec3 position, Entity moving) {
        double width = Math.max(moving.getBbWidth(), moving.getDimensions(Pose.STANDING).width());
        double height = Math.max(moving.getBbHeight(), moving.getDimensions(Pose.STANDING).height());
        AABB box = new AABB(position.x - width / 2, position.y, position.z - width / 2,
                position.x + width / 2, position.y + height, position.z + width / 2);
        if (box.minY <= level.getMinBuildHeight() || box.maxY >= level.getMaxBuildHeight()
                || (level.dimensionType().hasCeiling() && box.maxY >= level.getMinBuildHeight() + level.dimensionType().logicalHeight())
                || !level.getWorldBorder().isWithinBounds(box)) return false;

        AABB margin = box.inflate(1, 0, 1);
        for (int x = ((int) Math.floor(margin.minX)) >> 4; x <= ((int) Math.floor(margin.maxX)) >> 4; x++) {
            for (int z = ((int) Math.floor(margin.minZ)) >> 4; z <= ((int) Math.floor(margin.maxZ)) >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(margin.minX, box.minY - 1, margin.minZ),
                BlockPos.containing(margin.maxX, box.maxY, margin.maxZ))) {
            BlockState state = level.getBlockState(pos);
            if (hazardous(state)) return false;
        }
        // Support the entire footprint, not just its centre; reject slabs/fences/edges conservatively.
        for (BlockPos ground : BlockPos.betweenClosed(BlockPos.containing(box.minX + 1.0E-6, box.minY - 1, box.minZ + 1.0E-6),
                BlockPos.containing(box.maxX - 1.0E-6, box.minY - 1, box.maxZ - 1.0E-6))) {
            BlockState state = level.getBlockState(ground);
            if (!state.isCollisionShapeFullBlock(level, ground) || !state.isFaceSturdy(level, ground, Direction.UP)) return false;
        }
        return level.noCollision(moving, box) && level.getEntities(moving, box,
                other -> !other.isRemoved() && (other instanceof net.minecraft.world.entity.LivingEntity
                        || other instanceof de.maxhenkel.corpse.entities.CorpseEntity)).isEmpty();
    }

    private static boolean hazardous(BlockState state) {
        return !state.getFluidState().isEmpty() || state.is(BlockTags.FIRE)
                || state.is(Blocks.CACTUS) || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.POWDER_SNOW)
                || state.is(Blocks.COBWEB) || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE)
                || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
                || state.is(Blocks.LAVA_CAULDRON) || state.is(Blocks.WATER_CAULDRON)
                || state.is(Blocks.POINTED_DRIPSTONE) || state.is(Blocks.NETHER_PORTAL)
                || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_GATEWAY);
    }
}
