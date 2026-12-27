package dev.corpseutilities;

import java.util.List;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Native SERVER configuration. Commands only read it after the world has loaded.
 */
public final class ServerConfig {
    public static final ServerConfig INSTANCE;
    public static final ModConfigSpec SPEC;

    public final ModConfigSpec.BooleanValue enableTeleport;
    public final ModConfigSpec.BooleanValue enableSummon;
    public final ModConfigSpec.BooleanValue enableLocate;
    public final ModConfigSpec.BooleanValue allowCrossDimension;
    public final ModConfigSpec.IntValue cooldownSeconds;
    public final ModConfigSpec.IntValue warmupSeconds;
    public final ModConfigSpec.BooleanValue cancelOnMovement;
    public final ModConfigSpec.BooleanValue cancelOnDamage;
    public final ModConfigSpec.DoubleValue movementTolerance;
    public final ModConfigSpec.IntValue maxUsesPerCorpse;
    public final ModConfigSpec.LongValue maxCorpseAgeSeconds;
    public final ModConfigSpec.IntValue safeTeleportRadius;
    public final ModConfigSpec.BooleanValue persistCooldowns;
    public final ModConfigSpec.BooleanValue enableAuditLogging;
    public final ModConfigSpec.ConfigValue<List<? extends String>> disabledDimensions;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.push("corpseutilities");
        INSTANCE = new ServerConfig(builder);
        builder.pop();
        SPEC = builder.build();
    }

    private ServerConfig(ModConfigSpec.Builder builder) {
        enableTeleport = builder
                .comment("Allow players to use /corpse tp")
                .define("enableTeleport", true);
        enableSummon = builder
                .comment("Allow players to use /corpse summon")
                .define("enableSummon", true);
        enableLocate = builder
                .comment("Allow players to use /corpse locate")
                .define("enableLocate", true);
        allowCrossDimension = builder
                .comment("Allow player teleportation between dimensions. Cross-dimension corpse summoning is always refused for inventory safety")
                .define("allowCrossDimension", true);
        cooldownSeconds = builder
                .comment("Shared cooldown (seconds) after a successful tp or summon. 0 disables the cooldown")
                .defineInRange("cooldownSeconds", 60, 0, Integer.MAX_VALUE);
        warmupSeconds = builder
                .comment("Warmup (seconds) before a tp or summon executes. 0 executes immediately")
                .defineInRange("warmupSeconds", 5, 0, 3600);
        cancelOnMovement = builder
                .comment("Cancel a pending warmup when the player moves beyond movementTolerance blocks")
                .define("cancelOnMovement", true);
        cancelOnDamage = builder
                .comment("Cancel a pending warmup when the player takes damage")
                .define("cancelOnDamage", true);
        movementTolerance = builder
                .comment("Maximum distance (blocks) a player may move during warmup before it cancels")
                .defineInRange("movementTolerance", 0.5D, 0.0D, 16.0D);
        maxUsesPerCorpse = builder
                .comment("Successful tp+summon uses allowed per corpse, shared across both commands. -1 = unlimited, 0 = no uses allowed")
                .defineInRange("maxUsesPerCorpse", 1, -1, 1_000_000);
        maxCorpseAgeSeconds = builder
                .comment("Only corpses no older than this many seconds may be used. -1 = unlimited")
                .defineInRange("maxCorpseAgeSeconds", -1L, -1L, Long.MAX_VALUE);
        safeTeleportRadius = builder
                .comment("Horizontal search radius (blocks) for a safe destination near the corpse or player")
                .defineInRange("safeTeleportRadius", 5, 0, 16);
        persistCooldowns = builder
                .comment("Persist cooldown expiry in the corpse index so reconnects/restarts cannot bypass them")
                .define("persistCooldowns", true);
        enableAuditLogging = builder
                .comment("Log successful tp/summon operations (no item contents are ever logged)")
                .define("enableAuditLogging", true);
        disabledDimensions = builder
                .comment("Dimension ids (for example \"minecraft:the_nether\") where tp/summon involving that dimension are blocked. /corpse locate still works there.")
                .defineListAllowEmpty("disabledDimensions", List.of(), () -> "", value -> value instanceof String);
    }

    private static <T> T safe(ModConfigSpec.ConfigValue<T> value, T fallback) {
        return value.get();
    }

    public static boolean enableTeleport() {
        return safe(INSTANCE.enableTeleport, true);
    }

    public static boolean enableSummon() {
        return safe(INSTANCE.enableSummon, true);
    }

    public static boolean enableLocate() {
        return safe(INSTANCE.enableLocate, true);
    }

    public static boolean allowCrossDimension() {
        return safe(INSTANCE.allowCrossDimension, true);
    }

    public static int cooldownSeconds() {
        return safe(INSTANCE.cooldownSeconds, 60);
    }

    public static int warmupSeconds() {
        return safe(INSTANCE.warmupSeconds, 5);
    }

    public static boolean cancelOnMovement() {
        return safe(INSTANCE.cancelOnMovement, true);
    }

    public static boolean cancelOnDamage() {
        return safe(INSTANCE.cancelOnDamage, true);
    }

    public static double movementTolerance() {
        return safe(INSTANCE.movementTolerance, 0.5D);
    }

    /** -1 = unlimited, 0 = no uses allowed. */
    public static int maxUsesPerCorpse() {
        return safe(INSTANCE.maxUsesPerCorpse, 1);
    }

    /** -1 = unlimited. */
    public static long maxCorpseAgeSeconds() {
        return safe(INSTANCE.maxCorpseAgeSeconds, -1L);
    }

    public static int safeTeleportRadius() {
        return safe(INSTANCE.safeTeleportRadius, 5);
    }

    public static boolean persistCooldowns() {
        return safe(INSTANCE.persistCooldowns, true);
    }

    public static boolean enableAuditLogging() {
        return safe(INSTANCE.enableAuditLogging, true);
    }

    public static boolean isDimensionDisabled(String dimensionId) {
        return INSTANCE.disabledDimensions.get().stream().anyMatch(entry -> entry.trim().equals(dimensionId));
    }
}
