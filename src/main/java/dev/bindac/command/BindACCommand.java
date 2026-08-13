package dev.bindac.command;

import dev.bindac.BindACPlugin;
import dev.bindac.action.DetectionStore;
import dev.bindac.action.Messages;
import dev.bindac.config.ModSignature;
import dev.bindac.config.Permissions;
import dev.bindac.config.PluginConfig;
import dev.bindac.detect.ScanManager;
import dev.bindac.result.ScanResult;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Handles {@code /bindac} and its tab completion. */
public final class BindACCommand implements CommandExecutor, TabCompleter {
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss z").withZone(ZoneId.systemDefault());

    private static final Map<String, String> SUBCOMMANDS = Map.of(
            "check", Permissions.CHECK,
            "reload", Permissions.ADMIN,
            "list", Permissions.ADMIN,
            "mods", Permissions.ADMIN,
            "result", Permissions.ADMIN,
            "status", Permissions.ADMIN);

    private static final List<String> PLAYER_ARGUMENT = List.of("check", "result");

    private final BindACPlugin plugin;
    private final ScanManager scans;
    private final DetectionStore store;

    public BindACCommand(BindACPlugin plugin, ScanManager scans, DetectionStore store) {
        this.plugin = plugin;
        this.scans = scans;
        this.store = store;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            sendHelp(sender, label);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "check" -> check(sender, args);
            case "reload" -> reload(sender);
            case "list" -> list(sender, true);
            case "mods" -> list(sender, false);
            case "result" -> result(sender, args);
            case "status" -> status(sender);
            default -> sendHelp(sender, label);
        }
        return true;
    }

    private void check(CommandSender sender, String[] args) {
        if (denied(sender, Permissions.CHECK)) {
            return;
        }
        if (args.length < 2) {
            send(sender, "Usage: /bindac check <player>");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            send(sender, "That player is not online.");
            return;
        }
        ScanManager.StartResult started = scans.request(target, true);
        send(sender, "Scan " + started.name().toLowerCase(Locale.ROOT).replace('_', ' ') + ".");
    }

    private void reload(CommandSender sender) {
        if (denied(sender, Permissions.ADMIN)) {
            return;
        }
        // Sessions capture placement settings, so they cannot safely span a reload.
        scans.cancelAll();
        try {
            plugin.reloadSettings();
            send(sender, "BindAC configuration and signatures reloaded.");
        } catch (RuntimeException failure) {
            send(sender, "Reload failed: " + failure.getMessage() + " (see console)");
            plugin.getLogger().warning("Reload failed: " + failure.getMessage());
        }
    }

    private void list(CommandSender sender, boolean enabledOnly) {
        if (denied(sender, Permissions.ADMIN)) {
            return;
        }
        List<ModSignature> signatures = enabledOnly
                ? plugin.modRegistry().enabled()
                : plugin.modRegistry().all();

        send(sender, enabledOnly ? "Enabled BindAC signatures:" : "All BindAC signatures:");
        if (signatures.isEmpty()) {
            send(sender, "- none");
            return;
        }
        for (ModSignature signature : signatures) {
            send(sender, "- " + signature.displayName() + " [" + signature.category() + "; "
                    + describeState(signature) + "; " + signature.probes().size() + " probe(s)]");
        }
    }

    private static String describeState(ModSignature signature) {
        if (!signature.enabled()) {
            return "disabled";
        }
        return signature.blocked() ? "enabled, blocked" : "enabled, log";
    }

    private void result(CommandSender sender, String[] args) {
        if (denied(sender, Permissions.ADMIN)) {
            return;
        }
        if (args.length < 2) {
            send(sender, "Usage: /bindac result <player>");
            return;
        }

        // Prefer the UUID of an online player; fall back to the name index for someone
        // who has since disconnected.
        Player online = Bukkit.getPlayerExact(args[1]);
        PluginConfig.Reporting reporting = plugin.settings().reporting();
        Optional<ScanResult> found = online == null
                ? store.find(args[1], reporting)
                : store.find(online.getUniqueId(), reporting);

        if (found.isEmpty()) {
            send(sender, "No in-memory scan result for that player.");
            return;
        }
        ScanResult result = found.get();
        String mods = result.detectedMods().isEmpty()
                ? "none"
                : String.join(", ", result.detectedMods());
        send(sender, result.playerName() + ": " + result.status().name().toLowerCase(Locale.ROOT)
                + ", installed mod hits=" + mods
                + ", action=" + result.action()
                + ", time=" + TIME.format(result.timestamp()));
    }

    private void status(CommandSender sender) {
        if (denied(sender, Permissions.ADMIN)) {
            return;
        }
        PluginConfig config = plugin.settings();
        PluginConfig.Performance limits = config.performance();

        send(sender, "BindAC status:");
        send(sender, "- scans: " + scans.activeScans() + " active of " + limits.maxConcurrentScans()
                + " max, " + scans.queuedScans() + " queued of " + limits.maxQueuedScans() + " max");
        send(sender, "- signatures: " + plugin.modRegistry().enabled().size() + " enabled of "
                + plugin.modRegistry().all().size() + " total");
        send(sender, "- action: " + config.enforcement().action()
                + ", kick-on-no-response=" + config.enforcement().kickOnNoResponse()
                + ", scan-all-mods=" + config.enforcement().scanAllMods());
        send(sender, "- rescan: " + (config.timing().rescanEnabled()
                ? "every " + config.timing().rescanIntervalSeconds() + "s"
                : "disabled"));
    }

    private static void sendHelp(CommandSender sender, String label) {
        sender.sendMessage(Messages.color("&e/" + label + " check <player>&7 - scan a player now"));
        sender.sendMessage(Messages.color("&e/" + label + " result <player>&7 - show their last result"));
        sender.sendMessage(Messages.color("&e/" + label + " list|mods&7 - show signatures"));
        sender.sendMessage(Messages.color("&e/" + label + " status&7 - show scan load and settings"));
        sender.sendMessage(Messages.color("&e/" + label + " reload&7 - reload config and signatures"));
    }

    private static boolean denied(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) {
            return false;
        }
        send(sender, "You do not have permission.");
        return true;
    }

    private static void send(CommandSender sender, String message) {
        sender.sendMessage(Component.text(message));
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        // Only suggest what the sender may actually run. Execution re-checks the
        // permission independently; this just avoids advertising unavailable commands.
        if (args.length == 1) {
            List<String> permitted = SUBCOMMANDS.entrySet().stream()
                    .filter(entry -> sender.hasPermission(entry.getValue()))
                    .map(Map.Entry::getKey)
                    .sorted()
                    .toList();
            return matching(permitted, args[0]);
        }
        if (args.length == 2) {
            String subcommand = args[0].toLowerCase(Locale.ROOT);
            String permission = SUBCOMMANDS.get(subcommand);
            if (permission == null || !sender.hasPermission(permission)
                    || !PLAYER_ARGUMENT.contains(subcommand)) {
                return List.of();
            }
            return matching(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[1]);
        }
        return List.of();
    }

    private static List<String> matching(List<String> values, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return values.stream()
                .filter(value -> value.toLowerCase(Locale.ROOT).startsWith(lower))
                .toList();
    }
}
