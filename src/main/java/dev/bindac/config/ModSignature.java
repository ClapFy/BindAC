package dev.bindac.config;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One registry entry: the probes that identify a mod plus the policy applied when
 * it is found.
 *
 * @param blocked  whether a detection triggers enforcement; unblocked entries only report
 * @param onDetect per-signature override of the global action, or {@code null} to inherit
 */
public record ModSignature(
        String id,
        String displayName,
        String category,
        boolean enabled,
        boolean blocked,
        Match match,
        List<Probe> probes,
        DetectionAction onDetect
) {
    private static final Pattern SAFE_ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");

    public ModSignature {
        if (id == null || !SAFE_ID.matcher(id).matches()) {
            throw new IllegalArgumentException(
                    "Signature id must match " + SAFE_ID.pattern() + ": " + id);
        }
        displayName = requireText(displayName, "Display name");
        category = requireText(category, "Category");
        match = Objects.requireNonNull(match, "Match mode must not be null");
        Objects.requireNonNull(probes, "Probes must not be null");
        probes = List.copyOf(probes);
    }

    private static String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " must not be blank");
        }
        return value.trim();
    }

    /**
     * Evaluates this signature against per-probe results in {@link #probes()} order.
     *
     * <p>A size mismatch means the results did not come from this signature, which is
     * treated as no match rather than a partial one.
     */
    public boolean isPresent(List<Boolean> probeResults) {
        if (probes.isEmpty() || probeResults == null || probeResults.size() != probes.size()) {
            return false;
        }
        return match == Match.ALL
                ? probeResults.stream().allMatch(Boolean::booleanValue)
                : probeResults.stream().anyMatch(Boolean::booleanValue);
    }

    /** How many probes must resolve for the signature to count as present. */
    public enum Match {
        ANY,
        ALL;

        /** Uses {@link #ANY} when omitted and rejects misspelled modes. */
        public static Match parse(String value) {
            if (value == null || value.isBlank()) {
                return ANY;
            }
            try {
                return valueOf(value.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException unknown) {
                throw new IllegalArgumentException("Unknown match mode: " + value, unknown);
            }
        }
    }
}
