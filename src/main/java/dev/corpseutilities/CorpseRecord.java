package dev.corpseutilities;

import java.util.Comparator;
import java.util.UUID;

/**
 * One indexed corpse. This is a plain data holder (no Minecraft types) so the
 * ordering logic can be unit-tested; NBT encoding lives in {@link CorpseIndex}.
 * All access happens on the server thread.
 */
public final class CorpseRecord {
    /** Most recently created first; ties broken by last-seen, then UUID for determinism. */
    public static final Comparator<CorpseRecord> LATEST_FIRST = Comparator
            .comparingLong(CorpseRecord::getCreatedAtMillis).reversed()
            .thenComparing(Comparator.comparingLong(CorpseRecord::getLastSeenMillis).reversed())
            .thenComparing(record -> record.getCorpseUuid().toString());

    private final UUID corpseUuid;
    private final UUID ownerUuid;
    private String dimension;
    private double x;
    private double y;
    private double z;
    private final long createdAtMillis;
    private long lastSeenMillis;
    private int uses;
    private long lastUsedMillis;

    public CorpseRecord(UUID corpseUuid, UUID ownerUuid, String dimension, double x, double y, double z,
                        long createdAtMillis, long lastSeenMillis, int uses, long lastUsedMillis) {
        this.corpseUuid = corpseUuid;
        this.ownerUuid = ownerUuid;
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.createdAtMillis = createdAtMillis;
        this.lastSeenMillis = lastSeenMillis;
        this.uses = uses;
        this.lastUsedMillis = lastUsedMillis;
    }

    public UUID getCorpseUuid() {
        return corpseUuid;
    }

    public UUID getOwnerUuid() {
        return ownerUuid;
    }

    public String getDimension() {
        return dimension;
    }

    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }

    public double getZ() {
        return z;
    }

    public long getCreatedAtMillis() {
        return createdAtMillis;
    }

    public long getLastSeenMillis() {
        return lastSeenMillis;
    }

    public int getUses() {
        return uses;
    }

    public long getLastUsedMillis() {
        return lastUsedMillis;
    }

    public void updatePosition(String dimension, double x, double y, double z, long lastSeenMillis) {
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.lastSeenMillis = lastSeenMillis;
    }

    public void recordUse(long nowMillis) {
        if (this.uses < Integer.MAX_VALUE) this.uses++;
        this.lastUsedMillis = nowMillis;
    }

    /** Whether the per-corpse usage limit (shared by tp and summon) is exhausted. -1 = unlimited. */
    public boolean isUsageExhausted(int maxUsesPerCorpse) {
        if (maxUsesPerCorpse < 0) {
            return false;
        }
        return uses >= maxUsesPerCorpse;
    }

    /** Whether this record is older than the configured maximum corpse age. -1 = unlimited. */
    public boolean isExpired(long maxAgeSeconds, long nowMillis) {
        if (maxAgeSeconds < 0) {
            return false;
        }
        long ageMillis = nowMillis - createdAtMillis;
        return maxAgeSeconds <= Long.MAX_VALUE / 1000L && ageMillis > maxAgeSeconds * 1000L;
    }
}
