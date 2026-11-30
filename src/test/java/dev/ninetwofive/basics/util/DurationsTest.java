package dev.ninetwofive.basics.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class DurationsTest {

    @Test
    void parsesCombinedUnits() {
        assertEquals(Duration.ofMinutes(30), Durations.parse("30m"));
        assertEquals(Duration.ofHours(36), Durations.parse("1d12h"));
        assertEquals(Duration.ofDays(14), Durations.parse("2W"));
    }

    @Test
    void rejectsGarbage() {
        assertNull(Durations.parse(""));
        assertNull(Durations.parse("abc"));
        assertNull(Durations.parse("10"));
        assertNull(Durations.parse("1dx"));
        assertNull(Durations.parse("0m"));
        assertNull(Durations.parse("99999999999999999999d"));
    }

    @Test
    void formats() {
        assertEquals("1d 2h 3m", Durations.format(Duration.ofSeconds(86400 + 7200 + 180 + 5)));
        assertEquals("45s", Durations.format(Duration.ofSeconds(45)));
        assertEquals("0s", Durations.format(Duration.ZERO));
    }
}
