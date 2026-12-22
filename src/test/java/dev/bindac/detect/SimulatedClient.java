package dev.bindac.detect;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Stands in for a Minecraft client: resolves sign text the way the game does, then applies
 * whatever its mods do to the outgoing reply.
 */
final class SimulatedClient {
    private final Map<String, String> language = new HashMap<>(Map.of("key.jump", "Jump"));
    private final Map<String, String> keybinds = new HashMap<>(Map.of("key.jump", "Space"));
    private final Set<String> hidden = new HashSet<>();
    private final List<String[]> sent = new ArrayList<>();

    private boolean knowsFallbacks = true;
    private boolean opensScreensLate;
    private boolean silent;
    private boolean replaysOldReplies;
    private UnaryOperator<String[]> outgoing = UnaryOperator.identity();

    SimulatedClient translates(String key, String text) {
        language.put(key, text);
        return this;
    }

    SimulatedClient registers(String key, String label, String boundTo) {
        language.put(key, label);
        keybinds.put(key, boundTo);
        return this;
    }

    /** Before 1.19.4 the client ignored fallbacks and showed the key. */
    SimulatedClient withoutFallbacks() {
        knowsFallbacks = false;
        return this;
    }

    /** Ignores an editor that opens and closes within one bundle. */
    SimulatedClient opensScreensLate() {
        opensScreensLate = true;
        return this;
    }

    SimulatedClient silent() {
        silent = true;
        return this;
    }

    SimulatedClient replaysOldReplies() {
        replaysOldReplies = true;
        return this;
    }

    /** Behaves like the privacy mods that answer with the key for every mod key. */
    SimulatedClient hides(String key) {
        hidden.add(key);
        return this;
    }

    SimulatedClient rewrites(UnaryOperator<String[]> change) {
        UnaryOperator<String[]> previous = outgoing;
        outgoing = lines -> change.apply(previous.apply(lines));
        return this;
    }

    SimulatedClient rewritesLines(UnaryOperator<String> change) {
        return rewrites(lines -> {
            String[] changed = new String[lines.length];
            for (int index = 0; index < lines.length; index++) {
                changed[index] = change.apply(lines[index]);
            }
            return changed;
        });
    }

    /** Returns the sign updates this client sends for one probe. */
    List<String[]> answer(ProbeSheet sheet, boolean held) {
        if (silent || (opensScreensLate && !held)) {
            return List.of();
        }
        String[] lines = sheet.content().stream()
                .map(line -> line.stream().map(this::render).reduce("", String::concat))
                .toArray(String[]::new);
        sent.add(outgoing.apply(lines));
        int first = replaysOldReplies ? 0 : sent.size() - 1;
        return List.copyOf(sent.subList(first, sent.size()));
    }

    private String render(ProbeSheet.Part part) {
        return switch (part) {
            case ProbeSheet.Text text -> text.value();
            case ProbeSheet.Keybind keybind -> hidden.contains(keybind.key())
                    ? keybind.key()
                    : keybinds.getOrDefault(keybind.key(),
                            language.getOrDefault(keybind.key(), keybind.key()));
            case ProbeSheet.Translation translation -> hidden.contains(translation.key())
                    ? translation.key()
                    : language.getOrDefault(translation.key(),
                            knowsFallbacks ? translation.fallback() : translation.key());
        };
    }
}
