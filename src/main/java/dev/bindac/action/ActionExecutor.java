package dev.bindac.action;

import dev.bindac.BindACPlugin;
import dev.bindac.config.CommandTemplate;
import dev.bindac.config.ModSignature;
import dev.bindac.config.Permissions;
import dev.bindac.config.PluginConfig;
import dev.bindac.detect.ScanOutcome;
import dev.bindac.result.ScanResult;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Applies policy to a finished scan: stores the result, enforces against the player,
 * and alerts staff.
 *
 * <p>Only signatures marked {@code blocked} lead to enforcement; the rest are recorded
 * and alerted on so operators can tune a registry before switching it on.
 */
public final class ActionExecutor {
    private final BindACPlugin plugin;
    private final DetectionStore store;
    private final DetectionLog log;

    public ActionExecutor(BindACPlugin plugin, DetectionStore store) {
        this.plugin = plugin;
        this.store = store;
        this.log = new DetectionLog(plugin, plugin.settings().reporting());
    }

    /** Applies reporting changes made by {@code /bindac reload}. */
    public void reconfigure(PluginConfig.Reporting reporting) {
        log.configure(reporting);
    }

    /**
     * Concludes a scan.
     *
     * @param protocolError true if the probe could not be sent, which is a server fault
     */
    public void finish(Player player, ScanOutcome outcome, boolean protocolError) {
        PluginConfig config = plugin.settings();
        List<ModSignature> detected = outcome.detected();
        ScanResult.Status status = statusOf(outcome, protocolError);
        List<ModSignature> blocked = detected.stream().filter(ModSignature::blocked).toList();

        boolean actOnNoResponse = config.enforcement().kickOnNoResponse()
                && isUnanswered(outcome, protocolError);

        ResolvedAction action = ResolvedAction.NONE;
        if (!blocked.isEmpty()) {
            action = ResolvedAction.forDetections(blocked, config.enforcement());
        } else if (actOnNoResponse) {
            action = ResolvedAction.forNoResponse();
        }

        List<ModSignature> reported =
                status == ScanResult.Status.SUSPECTED ? outcome.suspected() : detected;
        List<String> names = reported.stream().map(ModSignature::displayName).toList();
        ScanResult result = new ScanResult(
                player.getUniqueId(),
                player.getName(),
                Instant.now(),
                status,
                names,
                outcome.complete(),
                action.isNothing() ? "NONE" : action.describe());
        store.put(result, config.reporting());

        if (!blocked.isEmpty()) {
            apply(player, action, blocked, config);
        } else if (actOnNoResponse) {
            applyNoResponse(player, action, config);
        }

        record(player, result, names, config);
    }

    /**
     * Whether {@code kick-on-no-response} covers this scan: nothing was confirmed and some
     * keys never got a trustworthy answer. A suspicion neither causes nor prevents this. A
     * protocol error is excluded, because a server fault says nothing about the player.
     */
    static boolean isUnanswered(ScanOutcome outcome, boolean protocolError) {
        return outcome.detected().isEmpty() && !outcome.complete() && !protocolError;
    }

    static ScanResult.Status statusOf(ScanOutcome outcome, boolean protocolError) {
        if (!outcome.detected().isEmpty()) {
            return ScanResult.Status.DETECTED;
        }
        if (protocolError) {
            return ScanResult.Status.PROTOCOL_ERROR;
        }
        if (!outcome.suspected().isEmpty()) {
            return ScanResult.Status.SUSPECTED;
        }
        return outcome.complete() ? ScanResult.Status.CLEAN : ScanResult.Status.INCONCLUSIVE;
    }

    private void apply(Player player, ResolvedAction action,
                       List<ModSignature> blocked, PluginConfig config) {
        String primary = blocked.getFirst().displayName();
        String all = blocked.stream().map(ModSignature::displayName).collect(Collectors.joining(", "));

        // Commands run first so they still reach a player who is about to be kicked.
        // They receive signature ids rather than display names: ids are constrained by
        // the YAML key syntax, whereas a display name is free text an operator can edit
        // into something that would restructure the command line.
        if (action.command()) {
            dispatchCommands(player,
                    blocked.getFirst().id(),
                    blocked.stream().map(ModSignature::id).collect(Collectors.joining(",")),
                    config);
        }
        if (action.kick() && player.isOnline()) {
            kick(player, primary, all, config);
        }
    }

    private void applyNoResponse(Player player, ResolvedAction action, PluginConfig config) {
        if (action.command()) {
            dispatchCommands(player, "no-response", "no-response", config);
        }
        if (action.kick() && player.isOnline()) {
            kick(player, "no-response", "no-response", config);
        }
    }

    private void kick(Player player, String mod, String mods, PluginConfig config) {
        player.kick(Messages.color(
                Messages.fill(config.enforcement().kickMessage(), player.getName(), mod, mods)));
    }

    /**
     * Runs the configured console commands for a detection.
     *
     * <p>Every value substituted into a template is checked first. A name that fails
     * validation skips dispatch entirely rather than being cleaned up: a repaired name
     * still refers to some player, and acting on the wrong one is worse than not acting.
     * The registry-supplied mod names are substituted through their stable signature ids
     * so an edited {@code display-name} cannot reshape a command either.
     */
    private void dispatchCommands(Player player, String mod, String mods, PluginConfig config) {
        List<String> commands = config.enforcement().commands();
        if (commands.isEmpty()) {
            return;
        }

        String name = player.getName();
        if (!CommandTemplate.isSafeArgument(name)) {
            plugin.getLogger().warning("Skipping command-on-detect for a player whose name is not safe"
                    + " to substitute into a console command: " + player.getUniqueId());
            return;
        }
        if (!CommandTemplate.isSafeArgument(mod)) {
            plugin.getLogger().warning(
                    "Skipping command-on-detect: signature id '" + mod + "' is not a safe command argument");
            return;
        }

        for (String command : commands) {
            String resolved = CommandTemplate.stripLeadingSlash(
                    Messages.fill(command, name, mod, mods));
            plugin.getLogger().info("Running command-on-detect: " + resolved);
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), resolved);
        }
    }

    /** Flushes queued detection-log records, for plugin shutdown. */
    public void shutdown() {
        log.shutdown();
    }

    /** Writes the outcome to console, the log file, and staff chat. */
    private void record(Player player, ScanResult result, List<String> names, PluginConfig config) {
        if (result.status() == ScanResult.Status.DETECTED) {
            String mods = String.join(", ", names);
            String summary = player.getName() + " detected with installed mod(s): " + mods;
            plugin.getLogger().warning(summary);
            log.append(summary + " (action=" + result.action() + ")");
            alertStaff(player, names, mods, config);
            return;
        }

        // Staff are not alerted: this is a hint for the log, not a detection.
        if (result.status() == ScanResult.Status.SUSPECTED) {
            String summary = player.getName() + " has text but no confirmed keybind for: "
                    + String.join(", ", names) + " (a translation pack can cause this)"
                    + (result.complete() ? "" : "; some keys got no trustworthy answer")
                    + " (action=" + result.action() + ")";
            plugin.getLogger().info(summary);
            log.append(summary);
            return;
        }

        // A protocol error is a server-side fault, so it is reported as one rather than
        // as something the player did or failed to do.
        if (result.status() == ScanResult.Status.PROTOCOL_ERROR) {
            String summary = "Could not complete a sign probe for " + player.getName()
                    + "; no conclusion was reached about their client";
            plugin.getLogger().warning(summary);
            log.append(summary);
        } else if (result.status() == ScanResult.Status.INCONCLUSIVE) {
            String summary = player.getName() + " did not give a trustworthy answer"
                    + " (action=" + result.action() + ")";
            plugin.getLogger().warning(summary);
            log.append(summary);
        }
    }

    private void alertStaff(Player player, List<String> names, String mods, PluginConfig config) {
        if (!config.reporting().alertsInChat()) {
            return;
        }
        Component message = Messages.color(Messages.fill(
                config.reporting().alertMessage(), player.getName(), names.getFirst(), mods));
        Bukkit.getOnlinePlayers().stream()
                .filter(staff -> staff.hasPermission(Permissions.ALERTS))
                .forEach(staff -> staff.sendMessage(message));
    }
}
