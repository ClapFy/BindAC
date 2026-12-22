package dev.bindac.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScanTimingTest {
    @Test
    void replyWindowRoundsUpToWholeTicks() {
        assertEquals(60L, timing(3000L).replyWindowTicks(0));
        assertEquals(2L, timing(51L).replyWindowTicks(0));
        assertEquals(1L, timing(0L).replyWindowTicks(-1));
    }

    @Test
    void replyWindowGrowsWithPingUpToALimit() {
        assertEquals(140L, timing(3000L).replyWindowTicks(1000));
        assertEquals(1200L, timing(3000L).replyWindowTicks(Integer.MAX_VALUE));
    }

    @Test
    void rescanIsOffWhenTheIntervalIsZero() {
        assertFalse(rescan(0L).rescanEnabled());
        assertTrue(rescan(30L).rescanEnabled());
    }

    @Test
    void rescanPeriodIsAtLeastOneSecond() {
        assertEquals(20L, rescan(1L).rescanPeriodTicks());
        assertEquals(600L, rescan(30L).rescanPeriodTicks());
    }

    @Test
    void hugeRescanIntervalDoesNotOverflowIntoANegativePeriod() {
        assertTrue(rescan(Long.MAX_VALUE).rescanPeriodTicks() > 0,
                "an absurd interval must not wrap around into a negative delay");
    }

    private static PluginConfig.ScanTiming timing(long timeoutMillis) {
        return new PluginConfig.ScanTiming(true, 40L, 0L, timeoutMillis, 4L);
    }

    private static PluginConfig.ScanTiming rescan(long intervalSeconds) {
        return new PluginConfig.ScanTiming(true, 40L, intervalSeconds, 3000L, 4L);
    }
}
