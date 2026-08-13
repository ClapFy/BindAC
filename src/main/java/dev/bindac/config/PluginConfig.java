package dev.bindac.config;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Immutable snapshot of {@code config.yml}, grouped by concern.
 *
 * <p>Values are clamped at load time so the rest of the plugin can use them directly
 * without re-validating. {@link #warnings()} collects anything that was corrected, for
 * the plugin to log once per reload.
 */
public record PluginConfig(
        ScanTiming timing,
        ProbePlacement placement,
        Enforcement enforcement,
        Reporting reporting,
        Performance performance,
        String bypassPermission,
        List<String> warnings
) {
    public PluginConfig {
        warnings = List.copyOf(warnings);
    }

    public record ScanTiming(
            boolean scanOnJoin,
            long scanDelayTicks,
            long rescanIntervalSeconds,
            long batchDelayTicks,
            long responseTimeoutMillis,
            long signHoldTicks
    ) {
        /** Ceiling-divides the timeout into ticks, never returning less than one tick. */
        public long responseTimeoutTicks() {
            return Math.max(1L, (responseTimeoutMillis + 49L) / 50L);
        }

        /** Delay from editor open through sign removal and the configured reply window. */
        public long responseDeadlineTicks() {
            return signHoldTicks + responseTimeoutTicks();
        }

        public boolean rescanEnabled() {
            return rescanIntervalSeconds > 0;
        }

        /** Rescan period in ticks, floored at one second and capped to avoid overflow. */
        public long rescanPeriodTicks() {
            return Math.max(20L, Math.min(rescanIntervalSeconds, Long.MAX_VALUE / 20L) * 20L);
        }
    }

    public record ProbePlacement(
            int keysPerSign,
            String signY,
            boolean frontSide
    ) {
    }

    public record Enforcement(
            DetectionAction action,
            String kickMessage,
            List<String> commands,
            boolean kickOnNoResponse,
            boolean scanAllMods
    ) {
        public Enforcement {
            commands = List.copyOf(commands);
        }
    }

    public record Reporting(
            boolean alertsInChat,
            String alertMessage,
            boolean logToFile,
            String logFile,
            long resultRetentionMinutes,
            int maxStoredResults
    ) {
    }

    public record Performance(
            int maxConcurrentScans,
            int maxScanStartsPerTick,
            int maxQueuedScans
    ) {
    }

    public static PluginConfig load(FileConfiguration yaml) {
        List<String> warnings = new ArrayList<>();

        int requestedKeys = yaml.getInt("keys-per-sign", 4);
        int keysPerSign = Math.max(1, Math.min(4, requestedKeys));
        if (keysPerSign != requestedKeys) {
            warnings.add("keys-per-sign must be 1..4; clamped " + requestedKeys + " to " + keysPerSign);
        }

        String side = yaml.getString("sign-side", "front");
        if (!"front".equalsIgnoreCase(side) && !"back".equalsIgnoreCase(side)) {
            warnings.add("sign-side must be 'front' or 'back'; using front");
            side = "front";
        }

        String signY = readSignY(yaml.getString("fake-sign-y", "under-player"), warnings);

        // Every timing value is bounded at both ends. Lower bounds alone would still
        // accept a response timeout of Long.MAX_VALUE, which pins a session, its probe
        // block, and its site reservation open effectively forever.
        ScanTiming timing = new ScanTiming(
                yaml.getBoolean("scan-on-join", true),
                clamp(yaml, "scan-delay-ticks", 20L, 0L, 1200L, warnings),
                clamp(yaml, "rescan-interval-seconds", 0L, 0L, 86_400L, warnings),
                clamp(yaml, "batch-delay-ticks", 1L, 1L, 200L, warnings),
                clamp(yaml, "response-timeout-ms", 3000L, 250L, 60_000L, warnings),
                clamp(yaml, "sign-hold-ticks", 5L, 1L, 10L, warnings));

        ProbePlacement placement = new ProbePlacement(
                keysPerSign,
                signY,
                !"back".equalsIgnoreCase(side));

        List<String> commands = new ArrayList<>();
        for (String command : yaml.getStringList("command-on-detect")) {
            String rejection = CommandTemplate.validate(command);
            if (rejection == null) {
                commands.add(command);
            } else {
                warnings.add("Ignoring a command-on-detect entry because " + rejection);
            }
        }

        Enforcement enforcement = new Enforcement(
                readAction(yaml.getString("action"), warnings),
                yaml.getString("kick-message", "&cKicked: disallowed client mod installed (%mod%)."),
                commands,
                yaml.getBoolean("kick-on-no-response", false),
                yaml.getBoolean("scan-all-mods", false));

        Reporting reporting = new Reporting(
                yaml.getBoolean("alerts-in-chat", true),
                yaml.getString("alert-message", "&e%player% detected with installed mod(s): %mods%"),
                yaml.getBoolean("log-to-file", true),
                yaml.getString("log-file", "detections.log"),
                clamp(yaml, "reporting.result-retention-minutes", 1440L, 1L, 43_200L, warnings),
                (int) clamp(yaml, "reporting.max-stored-results", 10_000L, 16L, 1_000_000L, warnings));

        Performance performance = new Performance(
                (int) clamp(yaml, "performance.max-concurrent-scans", 16L, 1L, 512L, warnings),
                (int) clamp(yaml, "performance.max-scan-starts-per-tick", 4L, 1L, 64L, warnings),
                (int) clamp(yaml, "performance.max-queued-scans", 500L, 1L, 10_000L, warnings));

        String bypassPermission = yaml.getString("bypass-permission", Permissions.BYPASS);
        if (bypassPermission == null || bypassPermission.isBlank()) {
            warnings.add("bypass-permission must not be blank; using " + Permissions.BYPASS);
            bypassPermission = Permissions.BYPASS;
        } else {
            bypassPermission = bypassPermission.trim();
        }

        return new PluginConfig(
                timing,
                placement,
                enforcement,
                reporting,
                performance,
                bypassPermission,
                warnings);
    }

    private static DetectionAction readAction(String value, List<String> warnings) {
        DetectionAction action = DetectionAction.parse(value, DetectionAction.LOG_ONLY);
        if (value != null && !value.isBlank()
                && !action.name().equals(value.trim().toUpperCase(Locale.ROOT))) {
            warnings.add("action must be LOG_ONLY, KICK, or COMMAND; using LOG_ONLY");
        }
        return action;
    }

    private static String readSignY(String value, List<String> warnings) {
        String normalized = value == null ? "" : value.trim();
        if ("under-player".equalsIgnoreCase(normalized)
                || "world-min".equalsIgnoreCase(normalized)) {
            return normalized.toLowerCase(Locale.ROOT);
        }
        try {
            Integer.parseInt(normalized);
            return normalized;
        } catch (NumberFormatException invalid) {
            warnings.add("fake-sign-y must be under-player, world-min, or an integer; using under-player");
            return "under-player";
        }
    }

    private static long clamp(FileConfiguration yaml, String path, long fallback,
                              long minimum, long maximum, List<String> warnings) {
        long requested = yaml.getLong(path, fallback);
        long bounded = Math.max(minimum, Math.min(maximum, requested));
        if (bounded != requested) {
            warnings.add(path + " must be " + minimum + ".." + maximum
                    + "; clamped " + requested + " to " + bounded);
        }
        return bounded;
    }
}
