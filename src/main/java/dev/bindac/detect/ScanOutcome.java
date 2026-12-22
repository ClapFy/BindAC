package dev.bindac.detect;

import dev.bindac.config.ModSignature;

import java.util.List;

/**
 * What a finished scan established.
 *
 * @param detected  mods whose keybind was found registered in two separate rounds
 * @param suspected mods with weaker evidence, such as a translation without a keybind
 * @param complete  false if some keys never got a trustworthy answer
 */
public record ScanOutcome(List<ModSignature> detected, List<ModSignature> suspected, boolean complete) {
    public ScanOutcome {
        detected = List.copyOf(detected);
        suspected = List.copyOf(suspected);
    }
}
