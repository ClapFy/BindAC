package dev.bindac.result;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The outcome of one finished scan.
 *
 * <p>{@link Status#DETECTED} means the listed mods are <em>installed</em> on the
 * client. It is not evidence that they were used on this server.
 */
public record ScanResult(
        UUID playerId,
        String playerName,
        Instant timestamp,
        Status status,
        List<String> detectedMods,
        String action
) {
    public ScanResult {
        detectedMods = List.copyOf(detectedMods);
    }

    public enum Status {
        /** Every probe came back raw, so no flagged mod resolved. */
        CLEAN,
        /** At least one flagged signature resolved. */
        DETECTED,
        /**
         * The client did not give a usable answer: a timeout, or a reply whose lines
         * were all blank. Says nothing either way about what is installed.
         */
        INCONCLUSIVE,
        /**
         * The scan could not be carried out at all, because the probe sign could not be
         * placed or its editor could not be opened. A server-side fault rather than
         * anything about the client, so it must never be read as evidence.
         */
        PROTOCOL_ERROR
    }
}
