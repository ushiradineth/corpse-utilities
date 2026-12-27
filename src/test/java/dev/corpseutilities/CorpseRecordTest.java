package dev.corpseutilities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CorpseRecordTest {
    private static CorpseRecord record(UUID corpse, UUID owner, long createdAt, long lastSeen, int uses) {
        return new CorpseRecord(corpse, owner, "minecraft:overworld", 0, 64, 0, createdAt, lastSeen, uses, 0);
    }

    @Test
    void latestFirstOrdersByCreationThenLastSeen() {
        UUID owner = UUID.randomUUID();
        CorpseRecord older = record(UUID.randomUUID(), owner, 1_000, 9_000, 0);
        CorpseRecord newerSameCreation = record(UUID.randomUUID(), owner, 2_000, 2_500, 0);
        CorpseRecord newestSeen = record(UUID.randomUUID(), owner, 2_000, 3_000, 0);
        List<CorpseRecord> sorted = new java.util.ArrayList<>(List.of(older, newerSameCreation, newestSeen));
        sorted.sort(CorpseRecord.LATEST_FIRST);
        assertEquals(newestSeen, sorted.get(0));
        assertEquals(newerSameCreation, sorted.get(1));
        assertEquals(older, sorted.get(2));
    }

    @Test
    void usageLimits() {
        CorpseRecord record = record(UUID.randomUUID(), UUID.randomUUID(), 0, 0, 0);
        assertFalse(record.isUsageExhausted(1));
        record.recordUse(123);
        assertEquals(1, record.getUses());
        assertTrue(record.isUsageExhausted(1));
        assertFalse(record.isUsageExhausted(-1));
        assertTrue(record.isUsageExhausted(0));
    }

    @Test
    void expiryHonoursUnlimited() {
        CorpseRecord record = record(UUID.randomUUID(), UUID.randomUUID(), 0, 0, 0);
        assertFalse(record.isExpired(-1, Long.MAX_VALUE / 2));
        assertFalse(record.isExpired(60, 60_000));
        assertTrue(record.isExpired(60, 60_001));
        assertFalse(record.isExpired(Long.MAX_VALUE, 60_001));
    }

    @Test
    void unlimitedUsesNeverWrapNegative() {
        CorpseRecord record = record(UUID.randomUUID(), UUID.randomUUID(), 0, 0, Integer.MAX_VALUE);
        record.recordUse(1);
        assertEquals(Integer.MAX_VALUE, record.getUses());
    }
}
