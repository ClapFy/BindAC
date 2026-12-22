package dev.bindac.detect;

import dev.bindac.config.ModSignature;
import dev.bindac.config.Probe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * The decision logic of one scan, without any server or network code.
 *
 * <p>A scan first surveys every key. Keys that look like registered keybinds are then asked
 * again on a fresh sign, and only a matching second answer counts as a detection.
 *
 * <p>Signs that get no usable answer are sent again. A slow reply to an earlier attempt is
 * still accepted, because its markers identify the sign it answers.
 *
 * <p>Not thread safe; the scan manager uses it on the main server thread only.
 */
final class ScanSession {
    static final int MAX_ATTEMPTS = 3;

    /** What the caller should do next. */
    enum Step { WAIT, SEND, DONE }

    private enum Phase { SURVEY, CONFIRM, DONE }

    private record Issued(int group, ProbeSheet sheet) {
    }

    private final List<ModSignature> signatures;
    private final RandomGenerator random;
    private final List<Issued> issued = new ArrayList<>();
    private final Map<String, KeyReading> readings = new HashMap<>();
    private final Set<String> confirmed = new HashSet<>();

    private Phase phase = Phase.SURVEY;
    private List<List<String>> remaining;
    private int group;
    private int attempts;
    private boolean complete = true;
    private boolean compatibility;

    ScanSession(List<ModSignature> signatures, RandomGenerator random) {
        this.signatures = List.copyOf(signatures);
        this.random = random;
        this.remaining = ProbeSheet.group(signatures.stream()
                .flatMap(signature -> signature.probes().stream())
                .map(Probe::key)
                .distinct()
                .toList());
        if (remaining.isEmpty()) {
            phase = Phase.DONE;
        }
    }

    /** Creates the next sign. Call only for a new session or after {@link Step#SEND}. */
    ProbeSheet nextSheet() {
        if (phase == Phase.DONE) {
            throw new IllegalStateException("The scan is finished");
        }
        attempts++;
        ProbeSheet sheet = ProbeSheet.create(remaining.getFirst(), random);
        issued.add(new Issued(group, sheet));
        return sheet;
    }

    /** Attempts made for the current sign, including the one in flight. */
    int attempts() {
        return attempts;
    }

    /**
     * Whether to hold the sign for a few ticks instead of closing it at once. Used after
     * silence, for clients that open screens later than the packet arrives.
     */
    boolean needsCompatibilityDelivery() {
        return compatibility;
    }

    Step onReply(String[] lines) {
        if (phase == Phase.DONE) {
            return Step.DONE;
        }
        for (Issued candidate : issued) {
            if (candidate.sheet().isAnsweredBy(lines)) {
                if (candidate.group() != group) {
                    return Step.WAIT;
                }
                Optional<Map<String, KeyReading>> answer = candidate.sheet().read(lines);
                return answer.isPresent() ? accept(answer.get()) : retry();
            }
        }
        return retry();
    }

    Step onTimeout() {
        if (phase == Phase.DONE) {
            return Step.DONE;
        }
        compatibility = true;
        return retry();
    }

    private Step retry() {
        if (attempts < MAX_ATTEMPTS) {
            return Step.SEND;
        }
        // A client that spoiled every attempt will spoil the next sign too.
        complete = false;
        return phase == Phase.SURVEY ? beginConfirmation() : finish();
    }

    private Step accept(Map<String, KeyReading> answer) {
        if (phase == Phase.SURVEY) {
            readings.putAll(answer);
        } else {
            answer.forEach(this::confirm);
        }
        remaining = remaining.subList(1, remaining.size());
        startGroup();
        if (!remaining.isEmpty()) {
            return Step.SEND;
        }
        return phase == Phase.SURVEY ? beginConfirmation() : finish();
    }

    private void confirm(String key, KeyReading second) {
        if (second.equals(readings.get(key))) {
            confirmed.add(key);
        } else {
            // The client contradicted itself, so neither answer means anything.
            readings.put(key, new KeyReading(KeyReading.Level.UNKNOWN, ""));
        }
    }

    private Step beginConfirmation() {
        List<String> candidates = readings.entrySet().stream()
                .filter(entry -> entry.getValue().level() == KeyReading.Level.REGISTERED)
                .map(Map.Entry::getKey)
                .sorted()
                .toList();
        if (candidates.isEmpty()) {
            return finish();
        }
        phase = Phase.CONFIRM;
        remaining = ProbeSheet.group(candidates);
        startGroup();
        return Step.SEND;
    }

    private void startGroup() {
        group++;
        attempts = 0;
    }

    private Step finish() {
        phase = Phase.DONE;
        return Step.DONE;
    }

    ScanOutcome outcome() {
        List<ModSignature> detected = new ArrayList<>();
        List<ModSignature> suspected = new ArrayList<>();
        for (ModSignature signature : signatures) {
            List<String> keys = signature.probes().stream().map(Probe::key).toList();
            // Any key that resolved counts towards the match mode, but a detection also
            // needs at least one confirmed keybind.
            boolean matched = signature.isPresent(keys.stream().map(this::isResolved).toList());
            if (matched) {
                (keys.stream().anyMatch(confirmed::contains) ? detected : suspected).add(signature);
            }
        }
        boolean answered = readings.values().stream()
                .noneMatch(reading -> reading.level() == KeyReading.Level.UNKNOWN);
        return new ScanOutcome(detected, suspected, phase == Phase.DONE && complete && answered);
    }

    private boolean isResolved(String key) {
        KeyReading reading = readings.get(key);
        return reading != null && (reading.level() == KeyReading.Level.REGISTERED
                || reading.level() == KeyReading.Level.LANGUAGE_ONLY);
    }
}
