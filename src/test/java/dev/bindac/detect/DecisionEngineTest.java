package dev.bindac.detect;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DecisionEngineTest {
    @Test
    void rawKeyMeansAbsent() {
        assertFalse(DecisionEngine.isPresent("key.freecam.toggle", "key.freecam.toggle"));
        assertFalse(DecisionEngine.isPresent("key.freecam.toggle", " key.freecam.toggle "));
    }

    @Test
    void resolvedOrUnboundTextMeansPresent() {
        assertTrue(DecisionEngine.isPresent("key.freecam.toggle", "Toggle Freecam"));
        assertTrue(DecisionEngine.isPresent("key.freecam.toggle", "Not bound"));
    }

    @Test
    void missingTextIsNotAHit() {
        assertFalse(DecisionEngine.isPresent("key.freecam.toggle", null));
        assertFalse(DecisionEngine.isPresent("key.freecam.toggle", "   "));
    }

    @Test
    void fullyEmptyBatchIsInconclusive() {
        assertTrue(DecisionEngine.isWholeBatchEmpty(new String[]{"", " ", null, ""}, 4));
        assertTrue(DecisionEngine.isWholeBatchEmpty(new String[0], 4));
        assertTrue(DecisionEngine.isWholeBatchEmpty(null, 4));
    }

    @Test
    void batchWithAnyContentIsConclusive() {
        assertFalse(DecisionEngine.isWholeBatchEmpty(
                new String[]{"key.freecam.toggle", "", "", ""}, 4));
    }

    @Test
    void shortReplyCarryingContentIsStillConclusive() {
        // A client may return fewer lines than were probed. Those lines are real
        // answers and must not be discarded as an empty batch.
        assertFalse(DecisionEngine.isWholeBatchEmpty(new String[]{"Toggle Freecam"}, 4));
    }
}
