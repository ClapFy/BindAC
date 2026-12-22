package dev.bindac.detect;

import dev.bindac.config.ModSignature;
import dev.bindac.config.Probe;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Players who do have a listed mod are still caught, whatever else changes their packets. */
class DetectionTest {
    private static final List<ModSignature> SIGNATURES = ShippedSignatures.enabled();
    private static final int[][] CONNECTIONS = {{5, 5}, {250, 300}, {800, 1200}, {50, 4000}};

    static Stream<Arguments> players() {
        Map<String, Supplier<SimulatedClient>> kinds = new LinkedHashMap<>();
        kinds.put("plain", SimulatedClient::new);
        kinds.put("ViaFabric, client before 1.19.4", () -> new SimulatedClient().withoutFallbacks());
        kinds.put("ViaFabricPlus, opens screens late", () -> new SimulatedClient().opensScreensLate());
        kinds.put("adds colour codes", () -> new SimulatedClient()
                .rewritesLines(line -> "\u00a7c" + line));
        kinds.put("sends old replies again", () -> new SimulatedClient().replaysOldReplies());

        List<Arguments> players = new ArrayList<>();
        for (ModSignature signature : SIGNATURES) {
            kinds.forEach((name, client) -> {
                for (int[] connection : CONNECTIONS) {
                    players.add(Arguments.of(signature.id(), name, connection[0], connection[1],
                            client, players.size()));
                }
            });
        }
        return players.stream();
    }

    @ParameterizedTest(name = "{0}, {1}, ping {2} ms, real delay {3} ms")
    @MethodSource("players")
    void installedModIsDetected(String id, String name, int ping, int delay,
                                Supplier<SimulatedClient> kind, int seed) {
        SimulatedClient client = kind.get();
        ModSignature installed = SIGNATURES.stream()
                .filter(signature -> signature.id().equals(id)).findFirst().orElseThrow();
        String bind = seed % 2 == 0 ? "F4" : "Not Bound";
        installed.probes().stream().map(Probe::key)
                .forEach(key -> client.registers(key, "Label of " + key.hashCode(), bind));

        ScanOutcome outcome = SimulatedScan.run(SIGNATURES, client, ping, delay, seed);

        assertEquals(List.of(installed), outcome.detected());
        assertTrue(outcome.complete());
    }

    @Test
    void modThatHidesItsKeysLooksClean() {
        // Known limit: a client that answers exactly like vanilla cannot be told apart.
        SimulatedClient client = new SimulatedClient();
        SIGNATURES.stream().flatMap(signature -> signature.probes().stream()).map(Probe::key)
                .forEach(key -> client.registers(key, "Label", "F4").hides(key));

        ScanOutcome outcome = SimulatedScan.run(SIGNATURES, client, 50, 50, 1);

        assertEquals(List.of(), outcome.detected());
        assertEquals(List.of(), outcome.suspected());
    }

    @Test
    void answerThatChangesBetweenRoundsIsNotADetection() {
        ScanSession session = new ScanSession(SIGNATURES, new Random(1));
        SimulatedClient first = new SimulatedClient()
                .registers("key.freecam.toggle", "Toggle Freecam", "F4");
        assertEquals(ScanSession.Step.SEND,
                session.onReply(first.answer(session.nextSheet(), false).getFirst()));
        assertEquals(ScanSession.Step.DONE,
                session.onReply(new SimulatedClient().answer(session.nextSheet(), false).getFirst()));

        assertEquals(List.of(), session.outcome().detected());
        assertFalse(session.outcome().complete());
    }

    @Test
    void keysAreSplitOverSeveralSignsWhenTheyDoNotFit() {
        List<Probe> probes = Stream.iterate(0, index -> index + 1).limit(40)
                .map(index -> new Probe(Probe.Type.KEYBIND, "key.some-long-mod-name.action_" + index))
                .toList();
        ModSignature big = new ModSignature("big", "Big", "utility", true, true,
                ModSignature.Match.ALL, probes, null);
        SimulatedClient client = new SimulatedClient();
        probes.forEach(probe -> client.registers(probe.key(), "Label", "F4"));

        assertEquals(List.of(big),
                SimulatedScan.run(List.of(big), client, 50, 50, 1).detected());
    }

    @Test
    void longTranslationsStayBelowTheProtocolLineLimit() {
        SimulatedClient client = new SimulatedClient();
        List<String> keys = SIGNATURES.stream().flatMap(signature -> signature.probes().stream())
                .map(Probe::key).distinct().toList();
        keys.forEach(key -> client.registers(key, "L".repeat(40), "K".repeat(40)));
        for (List<String> group : ProbeSheet.group(keys)) {
            for (String line : client.answer(ProbeSheet.create(group, new Random(1)), false).getFirst()) {
                assertTrue(line.length() <= 384, "line of " + line.length() + " characters");
            }
        }
    }

    @Test
    void repliesStayBelowTheProtocolLineLimit() {
        // The longest key that Probe accepts, with the longest possible decoy.
        String longest = "k".repeat(62) + ".k";
        List<String> keys = Stream.concat(Stream.of(longest), SIGNATURES.stream()
                .flatMap(signature -> signature.probes().stream()).map(Probe::key))
                .distinct().toList();
        for (List<String> group : ProbeSheet.group(keys)) {
            ProbeSheet sheet = ProbeSheet.create(group, new Random(1));
            for (String line : new SimulatedClient().withoutFallbacks().answer(sheet, false).getFirst()) {
                assertTrue(line.length() <= 384, "line of " + line.length() + " characters");
            }
        }
    }
}
