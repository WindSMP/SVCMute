package net.envexus.svcmute.commands;

import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DurationParserTest {
    @Test
    void parsesPermanentAndSupportedUnits() {
        assertTrue(DurationParser.parse("perm").orElseThrow().permanent());
        assertEquals(
                TimeUnit.MINUTES.toMillis(10),
                DurationParser.parse("10m").orElseThrow().durationMillis()
        );
        assertEquals(
                TimeUnit.DAYS.toMillis(14),
                DurationParser.parse("2w").orElseThrow().durationMillis()
        );
    }

    @Test
    void rejectsInvalidZeroNegativeAndOverflowingDurations() {
        assertFalse(DurationParser.parse("0m").isPresent());
        assertFalse(DurationParser.parse("-1h").isPresent());
        assertFalse(DurationParser.parse("tomorrow").isPresent());
        assertFalse(DurationParser.parse("999999999999999999999999w").isPresent());
    }
}

