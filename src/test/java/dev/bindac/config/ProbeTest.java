package dev.bindac.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProbeTest {
    @Test
    void trimsTheKey() {
        assertEquals("key.freecam.toggle", new Probe(Probe.Type.KEYBIND, "  key.freecam.toggle ").key());
    }

    @Test
    void rejectsABlankKey() {
        assertThrows(IllegalArgumentException.class, () -> new Probe(Probe.Type.KEYBIND, "   "));
        assertThrows(IllegalArgumentException.class, () -> new Probe(Probe.Type.KEYBIND, null));
        assertThrows(NullPointerException.class, () -> new Probe(null, "key"));
        assertThrows(IllegalArgumentException.class,
                () -> new Probe(Probe.Type.KEYBIND, "x".repeat(65)));
        assertThrows(IllegalArgumentException.class,
                () -> new Probe(Probe.Type.KEYBIND, "key\ninvalid"));
        assertThrows(IllegalArgumentException.class,
                () -> new Probe(Probe.Type.KEYBIND, "key.\u200btoggle"));
        assertThrows(IllegalArgumentException.class,
                () -> new Probe(Probe.Type.KEYBIND, "key.\u00a7atoggle"));
        assertThrows(IllegalArgumentException.class, () -> new Probe(
                Probe.Type.KEYBIND, "key." + Character.toString(0xE0001) + "toggle"));
    }

    @Test
    void parsesTypesCaseInsensitively() {
        assertEquals(Probe.Type.KEYBIND, Probe.Type.parse(" Keybind "));
        assertEquals(Probe.Type.TRANSLATE, Probe.Type.parse("TRANSLATE"));
    }

    @Test
    void rejectsAnUnknownType() {
        assertThrows(IllegalArgumentException.class, () -> Probe.Type.parse("sideways"));
        assertThrows(IllegalArgumentException.class, () -> Probe.Type.parse(null));
    }
}
