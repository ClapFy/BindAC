package dev.bindac.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModSignatureTest {
    private static final List<Probe> PROBES = List.of(
            new Probe(Probe.Type.KEYBIND, "one"),
            new Probe(Probe.Type.TRANSLATE, "two"));

    @Test
    void anyRequiresAtLeastOneHit() {
        ModSignature signature = signature(ModSignature.Match.ANY);
        assertTrue(signature.isPresent(List.of(false, true)));
        assertFalse(signature.isPresent(List.of(false, false)));
    }

    @Test
    void allRequiresEveryHit() {
        ModSignature signature = signature(ModSignature.Match.ALL);
        assertTrue(signature.isPresent(List.of(true, true)));
        assertFalse(signature.isPresent(List.of(true, false)));
    }

    @Test
    void mismatchedOrEmptyResultsNeverMatch() {
        assertFalse(signature(ModSignature.Match.ANY).isPresent(List.of(true)));
        assertFalse(signature(ModSignature.Match.ANY).isPresent(null));

        ModSignature noProbes = new ModSignature("empty", "Empty", "utility", true, true,
                ModSignature.Match.ALL, List.of(), null);
        assertFalse(noProbes.isPresent(List.of()));
    }

    @Test
    void rejectsUnsafeIdsAndUnknownMatchModes() {
        assertThrows(IllegalArgumentException.class, () -> new ModSignature(
                "bad id", "Bad", "utility", true, true,
                ModSignature.Match.ANY, PROBES, null));
        assertThrows(IllegalArgumentException.class, () -> ModSignature.Match.parse("some"));
    }

    private static ModSignature signature(ModSignature.Match match) {
        return new ModSignature("test", "Test", "utility", true, true, match, PROBES, null);
    }
}
