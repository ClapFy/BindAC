package dev.bindac.detect;

/**
 * Turns the raw lines a client submitted back into per-probe verdicts.
 *
 * <p>The client echoes a key it cannot resolve verbatim, so a line that differs from
 * the key it was sent means some mod supplied a translation for it.
 */
public final class DecisionEngine {
    private DecisionEngine() {
    }

    /**
     * Decides whether one returned line indicates the probed mod is installed.
     *
     * <p>An empty line is not a hit: clients that suppress the reply blank the lines
     * rather than echoing, and treating that as a detection would flag them falsely.
     */
    public static boolean isPresent(String rawKey, String returnedLine) {
        if (returnedLine == null) {
            return false;
        }
        String normalized = returnedLine.trim();
        return !normalized.isEmpty() && !normalized.equals(rawKey);
    }

    /**
     * Reports whether a batch carried no usable content at all, which the caller
     * records as inconclusive rather than clean.
     *
     * <p>A reply with fewer lines than probed still counts as content if the lines it
     * did carry are non-empty; only a wholly blank or absent reply is inconclusive.
     */
    public static boolean isWholeBatchEmpty(String[] returnedLines, int expectedLines) {
        if (returnedLines == null || returnedLines.length == 0 || expectedLines <= 0) {
            return true;
        }
        int limit = Math.min(expectedLines, returnedLines.length);
        for (int index = 0; index < limit; index++) {
            String line = returnedLines[index];
            if (line != null && !line.trim().isEmpty()) {
                return false;
            }
        }
        return true;
    }
}
