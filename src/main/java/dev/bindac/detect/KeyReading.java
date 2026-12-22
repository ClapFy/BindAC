package dev.bindac.detect;

/**
 * What one client answer says about one key.
 *
 * @param keybindText the text shown for the keybind, normalized; compared across rounds
 */
record KeyReading(Level level, String keybindText) {
    enum Level {
        /** The client left this answer blank, which proves nothing. */
        UNKNOWN,
        /** The client does not know the key. */
        ABSENT,
        /**
         * The client has a translation for the key but no registered keybind. Translation
         * packs cause this for mods that are not installed, so it is never proof.
         */
        LANGUAGE_ONLY,
        /** A keybind with this key is registered, which only the mod's own code does. */
        REGISTERED
    }
}
