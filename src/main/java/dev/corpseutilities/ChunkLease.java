package dev.corpseutilities;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/** Non-persistent, independently owned tickets; readiness never performs a blocking chunk read. */
public final class ChunkLease implements AutoCloseable {
    private static final TicketType<UUID> TYPE = TicketType.create("corpseutilities", UUID::compareTo, 600);
    private final UUID id = UUID.randomUUID();
    private final ServerLevel level;
    private final List<ChunkPos> chunks = new ArrayList<>();

    public ChunkLease(ServerLevel level, BlockPos center, int blockRadius) {
        this.level = level;
        int minX = (center.getX() - blockRadius) >> 4;
        int maxX = (center.getX() + blockRadius) >> 4;
        int minZ = (center.getZ() - blockRadius) >> 4;
        int maxZ = (center.getZ() + blockRadius) >> 4;
        try {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    ChunkPos chunk = new ChunkPos(x, z);
                    chunks.add(chunk);
                    level.getChunkSource().addRegionTicket(TYPE, chunk, 0, id);
                }
            }
        } catch (RuntimeException e) {
            close();
            throw e;
        }
    }

    public boolean ready() {
        return !chunks.isEmpty() && chunks.stream().allMatch(chunk ->
                level.getChunkSource().getChunkNow(chunk.x, chunk.z) != null
                        && level.areEntitiesLoaded(chunk.toLong()));
    }

    @Override
    public void close() {
        for (ChunkPos chunk : chunks) {
            level.getChunkSource().removeRegionTicket(TYPE, chunk, 0, id);
        }
        chunks.clear();
    }
}
