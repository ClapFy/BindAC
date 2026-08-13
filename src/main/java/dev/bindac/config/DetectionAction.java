package dev.bindac.config;

import java.util.Locale;

/** What BindAC does with a player once a blocked signature is confirmed. */
public enum DetectionAction {
    KICK,
    LOG_ONLY,
    COMMAND;

    /** Returns {@code fallback} for a null, blank, or unrecognised value. */
    public static DetectionAction parse(String value, DetectionAction fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return fallback;
        }
    }
}
