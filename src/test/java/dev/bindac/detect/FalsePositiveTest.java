package dev.bindac.detect;

import dev.bindac.config.ModSignature;
import dev.bindac.config.Probe;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.IntFunction;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 200 scans of players without a listed mod: 20 kinds of client on 10 kinds of connection.
 * None may be detected.
 */
class FalsePositiveTest {
    private static final List<ModSignature> SIGNATURES = ShippedSignatures.enabled();

    /** Reported ping and actual round trip in milliseconds, including lag spikes. */
    private static final int[][] CONNECTIONS = {
            {5, 5}, {40, 60}, {120, 150}, {250, 300}, {400, 700},
            {800, 1200}, {1500, 2500}, {50, 4000}, {100, 9000}, {0, 20_000}};

    private enum Expected { CLEAN, INCONCLUSIVE, SUSPECTED }

    private record Kind(Expected expected, IntFunction<SimulatedClient> client) {
    }

    private static Map<String, Kind> kinds() {
        Map<String, Kind> kinds = new LinkedHashMap<>();
        // Ordinary and version-translated clients.
        kinds.put("vanilla", clean(seed -> new SimulatedClient()));
        kinds.put("vanilla, other language", clean(seed -> new SimulatedClient()
                .registers("key.jump", "Springen", "Leertaste")));
        kinds.put("vanilla, jump unbound", clean(seed -> new SimulatedClient()
                .registers("key.jump", "Jump", "Not Bound")));
        kinds.put("ViaFabric, client before 1.19.4", clean(seed -> new SimulatedClient()
                .withoutFallbacks()));
        kinds.put("ViaFabricPlus, opens screens late", clean(seed -> new SimulatedClient()
                .opensScreensLate()));
        kinds.put("ViaFabric, old client that opens screens late", clean(seed -> new SimulatedClient()
                .withoutFallbacks().opensScreensLate()));
        // Harmless mods and packs.
        kinds.put("unrelated mods", clean(seed -> new SimulatedClient()
                .registers("key.sodium.menu", "Open Sodium Menu", "F6")
                .registers("key.modmenu.open_menu", "Open Mod Menu", "Not Bound")));
        kinds.put("translation pack for mods that are not installed",
                new Kind(Expected.SUSPECTED, seed -> withTranslationPack(new SimulatedClient())));
        kinds.put("translation pack on an old client",
                new Kind(Expected.SUSPECTED, seed -> withTranslationPack(
                        new SimulatedClient().withoutFallbacks())));
        kinds.put("adds colour codes", clean(seed -> new SimulatedClient()
                .rewritesLines(line -> "\u00a7a" + line + "\u00a7r ")));
        kinds.put("adds invisible characters", clean(seed -> new SimulatedClient()
                .rewritesLines(line -> "\u200b" + line + "\u200b")));
        kinds.put("sends old replies again", clean(seed -> new SimulatedClient()
                .replaysOldReplies()));
        // Clients that spoil the reply.
        kinds.put("never replies", spoiled(seed -> new SimulatedClient().silent()));
        kinds.put("blanks every line", spoiled(seed -> new SimulatedClient()
                .rewritesLines(line -> "")));
        kinds.put("sends the same text for every line", spoiled(seed -> new SimulatedClient()
                .rewritesLines(line -> "Toggle Freecam")));
        kinds.put("cuts lines to 15 characters", spoiled(seed -> new SimulatedClient()
                .rewritesLines(line -> line.substring(0, Math.min(15, line.length())))));
        kinds.put("swaps lines", spoiled(seed -> new SimulatedClient()
                .rewrites(lines -> new String[]{lines[1], lines[0], lines[3], lines[2]})));
        kinds.put("prettifies unknown keys", spoiled(seed -> new SimulatedClient()
                .rewritesLines(line -> line.replaceAll("(?:key|message|xray|x13)[.]", "Missing "))));
        kinds.put("changes letter case", spoiled(seed -> new SimulatedClient()
                .rewritesLines(String::toUpperCase)));
        kinds.put("corrupts random characters", spoiled(seed -> {
            Random noise = new Random(seed);
            return new SimulatedClient().rewritesLines(line -> corrupt(line, noise));
        }));
        return kinds;
    }

    private static Kind clean(IntFunction<SimulatedClient> client) {
        return new Kind(Expected.CLEAN, client);
    }

    private static Kind spoiled(IntFunction<SimulatedClient> client) {
        return new Kind(Expected.INCONCLUSIVE, client);
    }

    private static SimulatedClient withTranslationPack(SimulatedClient client) {
        SIGNATURES.stream().flatMap(signature -> signature.probes().stream()).map(Probe::key)
                .forEach(key -> client.translates(key, "Translated " + key.hashCode()));
        return client;
    }

    private static String corrupt(String line, Random noise) {
        StringBuilder text = new StringBuilder(line);
        for (int index = 0; index < text.length(); index++) {
            if (noise.nextInt(10) == 0) {
                text.setCharAt(index, (char) ('A' + noise.nextInt(26)));
            }
        }
        return text.toString();
    }

    static Stream<Arguments> players() {
        List<Arguments> players = new ArrayList<>();
        kinds().forEach((name, kind) -> {
            for (int[] connection : CONNECTIONS) {
                players.add(Arguments.of(name, connection[0], connection[1], kind, players.size()));
            }
        });
        assertEquals(200, players.size());
        return players.stream();
    }

    @ParameterizedTest(name = "{0}, ping {1} ms, real delay {2} ms")
    @MethodSource("players")
    void cleanPlayerIsNeverDetected(String name, int ping, int delay, Kind kind, int seed) {
        ScanOutcome outcome = SimulatedScan.run(
                SIGNATURES, kind.client().apply(seed), ping, delay, seed);

        assertEquals(List.of(), outcome.detected(), "false positive");
        if (kind.expected() != Expected.SUSPECTED) {
            assertEquals(List.of(), outcome.suspected());
        }
        if (kind.expected() == Expected.INCONCLUSIVE) {
            assertTrue(!outcome.complete(), "a spoiled reply must not count as clean");
        }
        // Beyond the allowed waiting time a scan may give up, but it still accuses nobody.
        if (kind.expected() == Expected.CLEAN && delay <= 4000) {
            assertTrue(outcome.complete(), "the scan should have reached a result");
        }
    }
}
