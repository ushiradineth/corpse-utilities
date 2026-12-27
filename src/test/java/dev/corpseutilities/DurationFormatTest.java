package dev.corpseutilities;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.corpseutilities.core.DurationFormat;
import org.junit.jupiter.api.Test;

class DurationFormatTest {
    @Test
    void formatsDurations() {
        assertEquals("0s", DurationFormat.format(0));
        assertEquals("45s", DurationFormat.format(45));
        assertEquals("3m 20s", DurationFormat.format(200));
        assertEquals("2h 5m", DurationFormat.format(7_500));
        assertEquals("1d 2h", DurationFormat.format(93_600));
        assertEquals("0s", DurationFormat.format(-5));
    }

}
