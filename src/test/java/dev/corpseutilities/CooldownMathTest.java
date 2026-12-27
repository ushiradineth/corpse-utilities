package dev.corpseutilities;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.corpseutilities.core.CooldownMath;
import org.junit.jupiter.api.Test;

class CooldownMathTest {
    @Test
    void remainingIsZeroBeforeAnyCooldown() {
        assertEquals(0, CooldownMath.remaining(0, 1_000));
        assertEquals(0, CooldownMath.remainingSecondsCeil(0, 1_000));
    }

    @Test
    void remainingRoundsUpToWholeSeconds() {
        assertEquals(60, CooldownMath.remainingSecondsCeil(61_000, 1_000));
        assertEquals(1, CooldownMath.remainingSecondsCeil(1_001, 1_000));
        assertEquals(0, CooldownMath.remainingSecondsCeil(1_000, 1_000));
    }

    @Test
    void expiryHonoursDisabledCooldown() {
        assertEquals(5_000, CooldownMath.expiry(5_000, 0));
        assertEquals(5_000, CooldownMath.expiry(5_000, -1));
        assertEquals(65_000, CooldownMath.expiry(5_000, 60_000));
    }

    @Test
    void largeDurationsDoNotWrap() {
        assertEquals(Long.MAX_VALUE, CooldownMath.expiry(Long.MAX_VALUE - 10, 60_000));
        assertEquals(Long.MAX_VALUE / 1000 + 1, CooldownMath.remainingSecondsCeil(Long.MAX_VALUE, 0));
    }
}
