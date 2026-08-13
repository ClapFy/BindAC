package dev.bindac.listener;

import dev.bindac.BindACPlugin;
import dev.bindac.detect.ScanManager;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Starts a scan when a player joins and tears it down when they leave. */
public final class PlayerLifecycleListener implements Listener {
    private final BindACPlugin plugin;
    private final ScanManager scans;

    public PlayerLifecycleListener(BindACPlugin plugin, ScanManager scans) {
        this.plugin = plugin;
        this.scans = scans;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!plugin.settings().timing().scanOnJoin()) {
            return;
        }
        // Delayed so the client has loaded the chunk the probe sign will appear in.
        Bukkit.getScheduler().runTaskLater(plugin,
                () -> scans.request(event.getPlayer(), false),
                plugin.settings().timing().scanDelayTicks());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        scans.cancel(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        // Coordinates are world-relative. End the old-world session before accepting
        // any sign packet in the destination world.
        scans.cancel(event.getPlayer().getUniqueId());
    }
}
