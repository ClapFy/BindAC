package dev.bindac.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the parts of {@link PluginConfig#load} that reject or adjust operator input.
 *
 * <p>These use a real {@link YamlConfiguration}, which is plain Bukkit configuration
 * code with no server behind it, so no mock server is needed.
 */
class CommandValidationLoadTest {
    @Test
    void enforcementDefaultsToLogOnlyWhenTheKeyIsMissing() {
        // The default must live in the loader too. If only config.yml said LOG_ONLY, a
        // config missing the key would silently fall back to kicking.
        PluginConfig config = PluginConfig.load(new YamlConfiguration());
        assertEquals(DetectionAction.LOG_ONLY, config.enforcement().action());
    }

    @Test
    void commandsContainingLineBreaksAreDroppedWithAWarning() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("command-on-detect", java.util.List.of(
                "ban %player% cheating",
                "kick %player%\nop attacker"));

        PluginConfig config = PluginConfig.load(yaml);

        assertEquals(java.util.List.of("ban %player% cheating"), config.enforcement().commands());
        assertTrue(config.warnings().stream().anyMatch(w -> w.contains("line break")),
                "the operator should be told why the entry was ignored");
    }

    @Test
    void timingValuesAreBoundedAtBothEnds() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("response-timeout-ms", Long.MAX_VALUE);
        yaml.set("sign-hold-ticks", -5L);

        PluginConfig config = PluginConfig.load(yaml);

        assertEquals(60_000L, config.timing().responseTimeoutMillis(),
                "an unbounded timeout would pin a session and its probe block open");
        assertEquals(1L, config.timing().signHoldTicks());
        assertFalse(config.warnings().isEmpty());
    }

    @Test
    void signHoldIsCappedAtTheKnownUsableRange() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("sign-hold-ticks", 100L);

        PluginConfig config = PluginConfig.load(yaml);

        assertEquals(10L, config.timing().signHoldTicks());
        assertTrue(config.warnings().stream().anyMatch(w -> w.contains("sign-hold-ticks")));
    }

    @Test
    void performanceLimitsFallBackToUsableDefaults() {
        PluginConfig config = PluginConfig.load(new YamlConfiguration());

        assertEquals(16, config.performance().maxConcurrentScans());
        assertEquals(4, config.performance().maxScanStartsPerTick());
        assertEquals(500, config.performance().maxQueuedScans());
    }

    @Test
    void keysPerSignStaysWithinOneSignSide() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("keys-per-sign", 99);

        PluginConfig config = PluginConfig.load(yaml);

        assertEquals(4, config.placement().keysPerSign());
    }

    @Test
    void invalidEnumsAndPlacementValuesProduceSafeFallbacks() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("action", "ban");
        yaml.set("fake-sign-y", "somewhere");
        yaml.set("bypass-permission", "  ");

        PluginConfig config = PluginConfig.load(yaml);

        assertEquals(DetectionAction.LOG_ONLY, config.enforcement().action());
        assertEquals("under-player", config.placement().signY());
        assertEquals(Permissions.BYPASS, config.bypassPermission());
        assertEquals(3, config.warnings().size());
    }
}
