package dev.corpseutilities.core;

/** Pure cooldown arithmetic. Kept free of Minecraft types so it is unit-testable. */
public final class CooldownMath {
    private CooldownMath() {
    }

    /** @return cooldown expiry epoch millis; {@code <= now} when the cooldown is disabled. */
    public static long expiry(long nowMillis, long cooldownMillis) {
        if (cooldownMillis <= 0) {
            return nowMillis;
        }
        return nowMillis > Long.MAX_VALUE - cooldownMillis ? Long.MAX_VALUE : nowMillis + cooldownMillis;
    }

    /** @return remaining millis, 0 when not cooling down. */
    public static long remaining(long expiryMillis, long nowMillis) {
        return Math.max(0L, expiryMillis - nowMillis);
    }

    /** @return remaining whole seconds rounded up, 0 when not cooling down. */
    public static long remainingSecondsCeil(long expiryMillis, long nowMillis) {
        long remainingMillis = remaining(expiryMillis, nowMillis);
        if (remainingMillis == 0) {
            return 0;
        }
        return remainingMillis / 1000L + (remainingMillis % 1000L == 0 ? 0 : 1);
    }
}
