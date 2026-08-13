package dev.bindac.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScanTimingTest {
    @Test
    void timeoutRoundsUpToWholeTicks() {
        assertEquals(60L, timing(3000L).responseTimeoutTicks());
        assertEquals(2L, timing(51L).responseTimeoutTicks());
    }

    @Test
    void timeoutIsNeverLessThanOneTick() {
        assertEquals(1L, timing(1L).responseTimeoutTicks());
        assertEquals(1L, timing(0L).responseTimeoutTicks());
    }

    @Test
    void responseDeadlineAlwaysFallsAfterSignRemoval() {
        assertEquals(65L, timing(3000L).responseDeadlineTicks());
        assertEquals(6L, timing(1L).responseDeadlineTicks());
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
        return new PluginConfig.ScanTiming(true, 20L, 0L, 1L, timeoutMillis, 5L);
    }

    private static PluginConfig.ScanTiming rescan(long intervalSeconds) {
        return new PluginConfig.ScanTiming(true, 20L, intervalSeconds, 1L, 3000L, 5L);
    }
}
