package dev.bindac.action;

import dev.bindac.config.ModSignature;
import dev.bindac.config.Probe;
import dev.bindac.detect.ScanOutcome;
import dev.bindac.result.ScanResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActionExecutorTest {
    private static final List<ModSignature> MOD = List.of(new ModSignature(
            "test", "Test", "utility", true, true, ModSignature.Match.ANY,
            List.of(new Probe(Probe.Type.KEYBIND, "key.test")), null));

    @Test
    void suspicionDoesNotHideMissingAnswers() {
        ScanOutcome partial = new ScanOutcome(List.of(), MOD, false);
        assertEquals(ScanResult.Status.SUSPECTED, ActionExecutor.statusOf(partial, false));
        assertTrue(ActionExecutor.isUnanswered(partial, false));
    }

    @Test
    void suspicionAloneIsNotAMissingAnswer() {
        assertFalse(ActionExecutor.isUnanswered(new ScanOutcome(List.of(), MOD, true), false));
    }

    @Test
    void detectionsAndServerFaultsAreNotMissingAnswers() {
        assertFalse(ActionExecutor.isUnanswered(new ScanOutcome(MOD, List.of(), false), false));
        assertFalse(ActionExecutor.isUnanswered(new ScanOutcome(List.of(), List.of(), false), true));
    }
}
