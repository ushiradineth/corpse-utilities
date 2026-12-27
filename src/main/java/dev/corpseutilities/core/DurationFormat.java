package dev.corpseutilities.core;

import java.util.Locale;

/** Pure duration formatting for player messages and tests. */
public final class DurationFormat {
    private DurationFormat() {
    }

    /** Formats a non-negative duration such as {@code 45s}, {@code 3m 20s}, {@code 2h 5m} or {@code 1d 2h}. */
    public static String format(long totalSeconds) {
        long seconds = Math.max(0L, totalSeconds);
        long days = seconds / 86_400L;
        long hours = (seconds % 86_400L) / 3_600L;
        long minutes = (seconds % 3_600L) / 60L;
        long secs = seconds % 60L;
        if (days > 0) {
            return String.format(Locale.ROOT, "%dd %dh", days, hours);
        }
        if (hours > 0) {
            return String.format(Locale.ROOT, "%dh %dm", hours, minutes);
        }
        if (minutes > 0) {
            return String.format(Locale.ROOT, "%dm %ds", minutes, secs);
        }
        return String.format(Locale.ROOT, "%ds", secs);
    }
}
