package dev.bindac.action;

import dev.bindac.config.DetectionAction;
import dev.bindac.config.ModSignature;
import dev.bindac.config.PluginConfig;
import dev.bindac.config.Probe;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResolvedActionTest {
    private static final List<Probe> PROBES = List.of(new Probe(Probe.Type.KEYBIND, "key"));

    @Test
    void signaturesWithoutOverrideInheritTheGlobalAction() {
        ResolvedAction action = ResolvedAction.forDetections(
                List.of(signature("a", null)), enforcement(DetectionAction.KICK));

        assertTrue(action.kick());
        assertFalse(action.command());
        assertEquals("KICK", action.describe());
    }

    @Test
    void perSignatureOverrideWinsOverTheGlobalAction() {
        ResolvedAction action = ResolvedAction.forDetections(
                List.of(signature("a", DetectionAction.LOG_ONLY)), enforcement(DetectionAction.KICK));

        assertFalse(action.kick());
        assertTrue(action.isNothing());
        assertEquals("LOG_ONLY", action.describe());
    }

    @Test
    void severalHitsCombineIntoTheUnionOfTheirActions() {
        ResolvedAction action = ResolvedAction.forDetections(
                List.of(signature("a", DetectionAction.KICK), signature("b", DetectionAction.COMMAND)),
                enforcement(DetectionAction.LOG_ONLY));

        assertTrue(action.kick());
        assertTrue(action.command());
        assertEquals("COMMAND+KICK", action.describe());
    }

    @Test
    void kickOnNoResponseAlwaysMeansKick() {
        ResolvedAction action = ResolvedAction.forNoResponse();

        assertTrue(action.kick());
        assertFalse(action.command());
        assertEquals("KICK", action.describe());
    }

    private static ModSignature signature(String id, DetectionAction onDetect) {
        return new ModSignature(id, id, "utility", true, true,
                ModSignature.Match.ANY, PROBES, onDetect);
    }

    private static PluginConfig.Enforcement enforcement(DetectionAction action) {
        return new PluginConfig.Enforcement(action, "kicked", List.of(), false, false);
    }
}
