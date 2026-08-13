package dev.bindac;

import com.github.retrooper.packetevents.PacketEvents;
import dev.bindac.action.ActionExecutor;
import dev.bindac.action.DetectionStore;
import dev.bindac.command.BindACCommand;
import dev.bindac.config.DetectionAction;
import dev.bindac.config.ModRegistry;
import dev.bindac.config.PluginConfig;
import dev.bindac.detect.ScanManager;
import dev.bindac.detect.ProbeJournal;
import dev.bindac.detect.SignProbePackets;
import dev.bindac.detect.SignUpdateListener;
import dev.bindac.listener.PlayerLifecycleListener;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

/**
 * BindAC detects installed client mods through Minecraft's sign-editor translation
 * behaviour (MC-265322).
 *
 * <p>A detection means a mod is <em>installed</em>, not that it was used here, and a
 * scan reports some installed mods rather than all of them. Treat results as a
 * mod-policy signal, not as proof of cheating.
 */
public final class BindACPlugin extends JavaPlugin {
    private static final String COMMAND_NAME = "bindac";
    private static final String MODS_FILE = "mods.yml";

    private volatile PluginConfig settings;

    private ModRegistry modRegistry;
    private DetectionStore detectionStore;
    private ScanManager scanManager;
    private ProbeJournal probeJournal;
    private ActionExecutor actionExecutor;
    private RescanScheduler rescanScheduler;

    @Override
    public void onLoad() {
        // PacketEvents requires load() before listeners are registered in onEnable().
        PacketEvents.setAPI(SpigotPacketEventsBuilder.build(this));
        PacketEvents.getAPI().getSettings().checkForUpdates(false);
        PacketEvents.getAPI().load();
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), MODS_FILE).exists()) {
            saveResource(MODS_FILE, false);
        }

        modRegistry = new ModRegistry(this);
        detectionStore = new DetectionStore();

        try {
            reloadSettings();
        } catch (RuntimeException failure) {
            getLogger().severe("Could not load BindAC configuration: " + failure.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        probeJournal = new ProbeJournal(this);
        probeJournal.reconcile();
        actionExecutor = new ActionExecutor(this, detectionStore);
        scanManager = new ScanManager(this, new SignProbePackets(), actionExecutor, probeJournal);
        rescanScheduler = new RescanScheduler(this, scanManager);

        PacketEvents.getAPI().getEventManager().registerListener(new SignUpdateListener(scanManager));
        PacketEvents.getAPI().init();

        Bukkit.getPluginManager().registerEvents(new PlayerLifecycleListener(this, scanManager), this);
        registerCommand();
        rescanScheduler.restart();

        getLogger().info("BindAC enabled. A detection means a mod is installed, not that it was used.");
    }

    @Override
    public void onDisable() {
        if (rescanScheduler != null) {
            rescanScheduler.stop();
        }
        if (scanManager != null) {
            scanManager.cancelAll();
        }
        if (probeJournal != null) {
            probeJournal.shutdown();
        }
        if (actionExecutor != null) {
            actionExecutor.shutdown();
        }
        if (PacketEvents.getAPI() != null) {
            PacketEvents.getAPI().terminate();
        }
    }

    private void registerCommand() {
        PluginCommand command = getCommand(COMMAND_NAME);
        if (command == null) {
            throw new IllegalStateException("The " + COMMAND_NAME + " command is missing from plugin.yml");
        }
        BindACCommand handler = new BindACCommand(this, scanManager, detectionStore);
        command.setExecutor(handler);
        command.setTabCompleter(handler);
    }

    /** Reloads both YAML files and applies the new immutable configuration snapshot. */
    public void reloadSettings() {
        reloadConfig();
        PluginConfig reloaded = PluginConfig.load(getConfig());
        modRegistry.load();
        settings = reloaded;
        settings.warnings().forEach(getLogger()::warning);
        warnAboutEnforcement();
        if (actionExecutor != null) {
            actionExecutor.reconfigure(settings.reporting());
        }
        if (rescanScheduler != null) {
            rescanScheduler.restart();
        }
    }

    private void warnAboutEnforcement() {
        PluginConfig.Enforcement enforcement = settings.enforcement();
        if (enforcement.action() == DetectionAction.KICK) {
            getLogger().warning("action: KICK is enabled. Players will be disconnected on a single"
                    + " client-controlled reply, which resource packs and unrelated mods can also"
                    + " produce. Verify with LOG_ONLY before relying on this.");
        }
        if (enforcement.action() == DetectionAction.COMMAND && !enforcement.commands().isEmpty()) {
            getLogger().warning("action: COMMAND is enabled. " + enforcement.commands().size()
                    + " console command(s) will run with full server authority on a detection.");
        }
        if (enforcement.kickOnNoResponse()) {
            getLogger().warning("kick-on-no-response is enabled. A missing reply is not evidence of"
                    + " a mod, so laggy clients and privacy mods can be kicked.");
        }
    }

    public PluginConfig settings() {
        return settings;
    }

    public ModRegistry modRegistry() {
        return modRegistry;
    }
}
