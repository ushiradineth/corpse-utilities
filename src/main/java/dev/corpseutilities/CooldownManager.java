package dev.corpseutilities;

import dev.corpseutilities.core.CooldownMath;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;

/**
 * Shared tp/summon cooldowns, keyed by authenticated player UUID.
 * Reconnecting cannot bypass a cooldown: state is server-side only and is
 * persisted in the corpse index when {@code persistCooldowns} is enabled.
 * Only successful operations call {@link #apply}.
 */
public final class CooldownManager {
    private CooldownManager() {
    }

    public static long remainingMillis(MinecraftServer server, UUID playerUuid, long nowMillis) {
        long until = CorpseIndex.get(server).cooldownUntil(playerUuid);
        return CooldownMath.remaining(until, nowMillis);
    }

    public static long remainingSecondsCeil(MinecraftServer server, UUID playerUuid, long nowMillis) {
        long until = CorpseIndex.get(server).cooldownUntil(playerUuid);
        return CooldownMath.remainingSecondsCeil(until, nowMillis);
    }

    public static void apply(MinecraftServer server, UUID playerUuid, long nowMillis) {
        int cooldownSeconds = ServerConfig.cooldownSeconds();
        if (cooldownSeconds <= 0) {
            return;
        }
        long until = CooldownMath.expiry(nowMillis, cooldownSeconds * 1000L);
        CorpseIndex.get(server).setCooldownUntil(playerUuid, until);
    }
}
