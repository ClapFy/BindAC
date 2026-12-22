package dev.bindac.config;

import java.util.Locale;
import java.util.Objects;

/**
 * A key that identifies a mod.
 *
 * <p>The type records how the mod uses the key. A scan always asks for both the keybind
 * and the translation, because only the comparison shows whether the mod is installed.
 */
public record Probe(Type type, String key) {
    /** Keeps a client's echo of the key well inside the protocol's sign line limit. */
    private static final int MAX_KEY_LENGTH = 64;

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
