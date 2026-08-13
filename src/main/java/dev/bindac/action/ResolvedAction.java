package dev.bindac.action;

import dev.bindac.config.DetectionAction;
import dev.bindac.config.ModSignature;
import dev.bindac.config.PluginConfig;

import java.util.List;

/**
 * What enforcement should do about one finished scan.
 *
 * <p>Several blocked signatures can hit at once with different {@code on-detect}
 * overrides, so the effective response is the union of theirs: commands run and a kick
 * follows if any of them asked for one.
 */
record ResolvedAction(boolean kick, boolean command) {
    static final ResolvedAction NONE = new ResolvedAction(false, false);

    /** Combines the per-signature overrides of every blocked hit. */
    static ResolvedAction forDetections(List<ModSignature> blocked, PluginConfig.Enforcement config) {
        boolean kick = false;
        boolean command = false;
        for (ModSignature signature : blocked) {
            DetectionAction action = signature.onDetect() == null
                    ? config.action()
                    : signature.onDetect();
            kick |= action == DetectionAction.KICK;
            command |= action == DetectionAction.COMMAND;
        }
        return new ResolvedAction(kick, command);
    }

    /** {@code kick-on-no-response} is independent of the detection action. */
    static ResolvedAction forNoResponse() {
        return new ResolvedAction(true, false);
    }

    boolean isNothing() {
        return !kick && !command;
    }

    /** Label recorded in the result. */
    String describe() {
        if (kick && command) {
            return "COMMAND+KICK";
        }
        if (kick) {
            return "KICK";
        }
        return command ? "COMMAND" : "LOG_ONLY";
    }
}
