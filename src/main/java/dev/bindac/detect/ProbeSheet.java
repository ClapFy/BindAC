package dev.bindac.detect;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;

/**
 * The text of one probe sign, and the reader for the client's answer to it.
 *
 * <p>Every key is asked for twice: as a keybind and as a translation with a random
 * fallback. Comparing the two separates a registered keybind from a translation pack.
 *
 * <p>Each answer sits between random one-time markers, so an answer cannot be credited to
 * the wrong key or the wrong sign. Each line also carries a decoy, an invented key that no
 * client can know, and the sign carries one vanilla key that every client knows. If the
 * markers, a decoy, or the vanilla key come back wrong, something rewrote the reply and
 * the whole sign is discarded.
 *
 * <p>This class has no server dependencies, so the tests run it against simulated clients.
 */
final class ProbeSheet {
    static final int LINES = 4;

    /**
     * Longest line a client that echoes every key can send back. The protocol disconnects
     * clients whose line exceeds 384 characters, so this leaves room for long translations.
     */
    static final int LINE_BUDGET = 240;

    private static final String CONTROL_KEY = "key.jump";
    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final int RANDOM_LENGTH = 6;
    private static final Pattern INVISIBLE =
            Pattern.compile("\u00a7.|[\\p{Cc}\\p{Cf}]", Pattern.DOTALL);

    /** One piece of sign text, sent to the client as a text component. */
    sealed interface Part {
    }

    record Text(String value) implements Part {
    }

    record Keybind(String key) implements Part {
    }

    record Translation(String key, String fallback) implements Part {
    }

    private enum Role { TARGET, DECOY, CONTROL }

    private record Entry(Role role, String key, String fallback,
                         String keybindMarker, String translationMarker) {
    }

    private record Line(List<Entry> entries, String endMarker) {
    }

    private final List<Line> lines;

    private ProbeSheet(List<Line> lines) {
        this.lines = lines;
    }

    /** Splits keys into groups that each fit on one sign. */
    static List<List<String>> group(List<String> keys) {
        List<List<String>> groups = new ArrayList<>();
        List<String> current = new ArrayList<>();
        for (String key : keys) {
            current.add(key);
            if (current.size() > 1 && layOut(current) == null) {
                current.removeLast();
                groups.add(List.copyOf(current));
                current = new ArrayList<>(List.of(key));
            }
        }
        if (!current.isEmpty()) {
            groups.add(List.copyOf(current));
        }
        return groups;
    }

    static ProbeSheet create(List<String> keys, RandomGenerator random) {
        List<List<String>> layout = layOut(keys);
        if (layout == null) {
            throw new IllegalArgumentException("Too many keys for one sign: " + keys);
        }
        Set<String> used = new HashSet<>();
        List<Line> lines = new ArrayList<>();
        for (int index = 0; index < layout.size(); index++) {
            List<Entry> entries = new ArrayList<>();
            if (index == 0) {
                entries.add(entry(Role.CONTROL, CONTROL_KEY, used, random));
            }
            List<String> targets = layout.get(index);
            for (String key : targets) {
                entries.add(entry(Role.TARGET, key, used, random));
            }
            String decoy = decoyPrefix(targets.getFirst()) + unique(used, random);
            entries.add(random.nextInt(entries.size() + 1),
                    entry(Role.DECOY, decoy, used, random));
            lines.add(new Line(List.copyOf(entries), unique(used, random)));
        }
        return new ProbeSheet(List.copyOf(lines));
    }

    /** The components of each of the four sign lines. */
    List<List<Part>> content() {
        List<List<Part>> content = new ArrayList<>();
        for (Line line : lines) {
            List<Part> parts = new ArrayList<>();
            for (Entry entry : line.entries()) {
                parts.add(new Text(entry.keybindMarker()));
                parts.add(new Keybind(entry.key()));
                parts.add(new Text(entry.translationMarker()));
                parts.add(new Translation(entry.key(), entry.fallback()));
            }
            parts.add(new Text(line.endMarker()));
            content.add(List.copyOf(parts));
        }
        while (content.size() < LINES) {
            content.add(List.of());
        }
        return content;
    }

    /** Whether this reply answers this sign: every marker is present, once and in order. */
    boolean isAnsweredBy(String[] reply) {
        return split(reply) != null;
    }

    /** Reads the answers, or returns empty if the reply cannot be trusted. */
    Optional<Map<String, KeyReading>> read(String[] reply) {
        List<List<String>> bodies = split(reply);
        if (bodies == null) {
            return Optional.empty();
        }
        Map<String, KeyReading> readings = new LinkedHashMap<>();
        for (int index = 0; index < lines.size(); index++) {
            List<Entry> entries = lines.get(index).entries();
            for (int position = 0; position < entries.size(); position++) {
                Entry entry = entries.get(position);
                String keybind = bodies.get(index).get(position * 2);
                String translation = bodies.get(index).get(position * 2 + 1);
                switch (entry.role()) {
                    case DECOY -> {
                        // Clients older than 1.19.4 ignore the fallback and echo the key.
                        if (!keybind.equals(entry.key())
                                || !(translation.equals(entry.fallback())
                                || translation.equals(entry.key()))) {
                            return Optional.empty();
                        }
                    }
                    case CONTROL -> {
                        if (!isResolved(entry, keybind)) {
                            return Optional.empty();
                        }
                    }
                    case TARGET -> readings.put(entry.key(), judge(entry, keybind, translation));
                }
            }
        }
        return Optional.of(readings);
    }

    private static KeyReading judge(Entry entry, String keybind, String translation) {
        KeyReading.Level level;
        if (keybind.isEmpty() || translation.isEmpty()) {
            level = KeyReading.Level.UNKNOWN;
        } else {
            boolean keybindResolved = isResolved(entry, keybind);
            boolean translated = isResolved(entry, translation);
            // An unregistered keybind falls back to the translation of its key, so equal
            // text only proves that a language file contains the key.
            if (keybindResolved && !keybind.equalsIgnoreCase(translation)) {
                level = KeyReading.Level.REGISTERED;
            } else {
                level = keybindResolved || translated
                        ? KeyReading.Level.LANGUAGE_ONLY
                        : KeyReading.Level.ABSENT;
            }
        }
        return new KeyReading(level, keybind.toLowerCase(Locale.ROOT));
    }

    private static boolean isResolved(Entry entry, String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        return !lower.isEmpty()
                && !lower.contains(entry.key().toLowerCase(Locale.ROOT))
                && !lower.contains(entry.fallback());
    }

    /** Cuts each line at its markers, or returns null if any marker is missing or moved. */
    private List<List<String>> split(String[] reply) {
        if (reply == null || reply.length < lines.size()) {
            return null;
        }
        List<List<String>> bodies = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            String text = normalize(reply[index]);
            Line line = lines.get(index);
            List<String> markers = new ArrayList<>();
            for (Entry entry : line.entries()) {
                markers.add(entry.keybindMarker());
                markers.add(entry.translationMarker());
            }
            markers.add(line.endMarker());

            if (!text.startsWith(markers.getFirst()) || !text.endsWith(markers.getLast())) {
                return null;
            }
            List<String> cut = new ArrayList<>();
            int start = RANDOM_LENGTH;
            for (String marker : markers.subList(1, markers.size())) {
                int found = text.indexOf(marker, start);
                if (found < 0 || found != text.lastIndexOf(marker)) {
                    return null;
                }
                cut.add(text.substring(start, found).trim());
                start = found + RANDOM_LENGTH;
            }
            if (start != text.length()) {
                return null;
            }
            bodies.add(cut);
        }
        return bodies;
    }

    /** Drops colour codes and invisible characters that some mods add to sign text. */
    private static String normalize(String text) {
        return text == null ? "" : INVISIBLE.matcher(text).replaceAll("").trim();
    }

    /**
     * Distributes keys over the lines, or returns null if they do not fit. A line always
     * accepts its first key: a very long one can pass the budget, but the length limit in
     * {@code Probe} still keeps the line below the protocol maximum.
     */
    private static List<List<String>> layOut(List<String> keys) {
        List<List<String>> layout = new ArrayList<>();
        Map<Integer, Integer> lengths = new HashMap<>();
        for (String key : keys) {
            boolean placed = false;
            for (int line = 0; line < layout.size() && !placed; line++) {
                int length = lengths.get(line) + cost(key.length());
                if (length <= LINE_BUDGET) {
                    layout.get(line).add(key);
                    lengths.put(line, length);
                    placed = true;
                }
            }
            if (!placed) {
                if (layout.size() == LINES) {
                    return null;
                }
                int line = layout.size();
                int length = RANDOM_LENGTH + cost(key.length())
                        + cost(decoyPrefix(key).length() + RANDOM_LENGTH)
                        + (line == 0 ? cost(CONTROL_KEY.length()) : 0);
                layout.add(new ArrayList<>(List.of(key)));
                lengths.put(line, length);
            }
        }
        return layout;
    }

    /** Length of one key's part of the line when both answers echo the key. */
    private static int cost(int keyLength) {
        return 2 * (RANDOM_LENGTH + keyLength);
    }

    /** A decoy looks like a sibling of a real key, so mods that match prefixes trip on it. */
    private static String decoyPrefix(String key) {
        int dot = key.lastIndexOf('.');
        return dot < 0 ? "key." : key.substring(0, dot + 1);
    }

    private static Entry entry(Role role, String key, Set<String> used, RandomGenerator random) {
        return new Entry(role, key, unique(used, random), unique(used, random), unique(used, random));
    }

    private static String unique(Set<String> used, RandomGenerator random) {
        while (true) {
            StringBuilder value = new StringBuilder(RANDOM_LENGTH);
            for (int index = 0; index < RANDOM_LENGTH; index++) {
                value.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            }
            if (used.add(value.toString())) {
                return value.toString();
            }
        }
    }
}
