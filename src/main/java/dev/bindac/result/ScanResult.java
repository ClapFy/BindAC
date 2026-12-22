package dev.bindac.result;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The outcome of one finished scan.
 *
 * <p>{@code mods} lists the detected mods, or the suspected ones for
 * {@link Status#SUSPECTED}. {@link Status#DETECTED} means the listed mods are
 * <em>installed</em> on the client. It is not evidence that they were used on this server.
 *
 * @param complete false if some keys never got a trustworthy answer, whatever the status
 */
public record ScanResult(
        UUID playerId,
        String playerName,
        Instant timestamp,
        Status status,
        List<String> mods,
        boolean complete,
        String action
) {
    public ScanResult {
        mods = List.copyOf(mods);
    }

    public enum Status {
        /** Every key got a trustworthy answer and none belongs to a listed mod. */
        CLEAN,
        /** At least one listed mod was confirmed in two rounds. */
        DETECTED,
        /**
         * The client knows a listed mod's text but has no confirmed keybind for it.
         * Translation packs cause this without the mod, so it causes no action by itself.
         */
        SUSPECTED,
        /**
         * The client did not give a usable answer: it stayed silent, or
         * something rewrote its replies. Says nothing about what is installed.
         */
        INCONCLUSIVE,
        /**
         * The scan could not be carried out at all, because the probe could not be
         * sent. A server-side fault, so it must never be read as evidence.
         */
        PROTOCOL_ERROR
    }
}
