package dev.bindac.action;

import dev.bindac.config.PluginConfig;
import dev.bindac.result.ScanResult;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DetectionStoreTest {
    private static final PluginConfig.Reporting DEFAULTS = reporting(1440L, 10_000);

    @Test
    void resultsAreFoundByIdAndByName() {
        DetectionStore store = new DetectionStore();
        UUID id = UUID.randomUUID();
        store.put(result(id, "Notch", Instant.now()), DEFAULTS);

        assertTrue(store.find(id, DEFAULTS).isPresent());
        assertTrue(store.find("notch", DEFAULTS).isPresent(), "name lookup is case-insensitive");
    }

    @Test
    void renamingAPlayerDropsTheStaleNameAlias() {
        DetectionStore store = new DetectionStore();
        UUID id = UUID.randomUUID();
        store.put(result(id, "OldName", Instant.now()), DEFAULTS);
        store.put(result(id, "NewName", Instant.now()), DEFAULTS);

        assertTrue(store.find("NewName", DEFAULTS).isPresent());
        assertFalse(store.find("OldName", DEFAULTS).isPresent(),
                "the previous name must not keep resolving to this player");
    }

    @Test
    void exceedingTheSizeLimitEvictsTheOldestEntryAndItsNameAlias() {
        DetectionStore store = new DetectionStore();
        PluginConfig.Reporting small = reporting(1440L, 2);

        UUID first = UUID.randomUUID();
        store.put(result(first, "First", Instant.now()), small);
        store.put(result(UUID.randomUUID(), "Second", Instant.now()), small);
        store.put(result(UUID.randomUUID(), "Third", Instant.now()), small);

        assertFalse(store.find(first, small).isPresent(), "the oldest result should be gone");
        assertFalse(store.find("First", small).isPresent(),
                "both indexes must be evicted together, or the name map leaks");
        assertTrue(store.find("Third", small).isPresent());
    }

    @Test
    void rescanningKeepsAPlayerFromBeingTreatedAsTheOldestEntry() {
        DetectionStore store = new DetectionStore();
        PluginConfig.Reporting small = reporting(1440L, 2);

        UUID revisited = UUID.randomUUID();
        store.put(result(revisited, "Revisited", Instant.now()), small);
        store.put(result(UUID.randomUUID(), "Other", Instant.now()), small);
        // Re-scanning must refresh its position, not leave it first in line to be evicted.
        store.put(result(revisited, "Revisited", Instant.now()), small);
        store.put(result(UUID.randomUUID(), "Newest", Instant.now()), small);

        assertTrue(store.find(revisited, small).isPresent(),
                "a recently rescanned player must not be evicted before an older one");
    }

    @Test
    void resultsOlderThanTheRetentionWindowExpire() {
        DetectionStore store = new DetectionStore();
        PluginConfig.Reporting shortWindow = reporting(30L, 10_000);

        UUID stale = UUID.randomUUID();
        store.put(result(stale, "Stale", Instant.now().minus(2, ChronoUnit.HOURS)), shortWindow);

        assertFalse(store.find(stale, shortWindow).isPresent());
        assertFalse(store.find("Stale", shortWindow).isPresent());
    }

    @Test
    void recentResultsSurviveExpiry() {
        DetectionStore store = new DetectionStore();
        PluginConfig.Reporting shortWindow = reporting(30L, 10_000);

        UUID fresh = UUID.randomUUID();
        store.put(result(fresh, "Fresh", Instant.now()), shortWindow);

        assertEquals("Fresh", store.find(fresh, shortWindow).orElseThrow().playerName());
    }

    private static ScanResult result(UUID id, String name, Instant when) {
        return new ScanResult(id, name, when, ScanResult.Status.CLEAN, List.of(), true, "NONE");
    }

    private static PluginConfig.Reporting reporting(long retentionMinutes, int maxResults) {
        return new PluginConfig.Reporting(true, "", false, "detections.log",
                retentionMinutes, maxResults);
    }
}
