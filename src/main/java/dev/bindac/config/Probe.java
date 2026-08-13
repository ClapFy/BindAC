package dev.bindac.config;

import java.util.Locale;
import java.util.Objects;

/**
 * A single translation or keybind key written to one sign line.
 *
 * <p>A vanilla client echoes an unknown key back verbatim; a client that has the
 * owning mod installed resolves it to display text instead. That difference is the
 * whole detection.
 */
public record Probe(Type type, String key) {
    private static final int MAX_KEY_LENGTH = 256;

    public Probe {
        Objects.requireNonNull(type, "Probe type must not be null");
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Probe key must not be blank");
        }
        key = key.trim();
        if (key.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException(
                    "Probe key must not exceed " + MAX_KEY_LENGTH + " characters");
        }
        if (key.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Probe key must not contain control characters");
        }
    }

    public enum Type {
        KEYBIND,
        TRANSLATE;

        /** @throws IllegalArgumentException if the value names no known type. */
        public static Type parse(String value) {
            if (value == null) {
                throw new IllegalArgumentException("Probe type must not be null");
            }
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        }
    }
}
