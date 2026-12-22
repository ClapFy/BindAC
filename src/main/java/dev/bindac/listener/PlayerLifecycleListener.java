package dev.bindac.listener;

import dev.bindac.BindACPlugin;
import dev.bindac.detect.ScanManager;
import org.bukkit.Bukkit;
import org.bukkit.Tag;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Starts scans on join and keeps running scans in step with what the player does. */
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
        // Delayed so the client has finished its loading screen.
        Bukkit.getScheduler().runTaskLater(plugin,
                () -> scans.request(event.getPlayer(), false),
                plugin.settings().timing().scanDelayTicks());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        scans.forgetPositions(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSignPlace(BlockPlaceEvent event) {
        // The server opens the editor after this event, so the player's text comes later.
        if (Tag.ALL_SIGNS.isTagged(event.getBlockPlaced().getType())) {
            scans.forgetPosition(event.getPlayer().getUniqueId(), event.getBlockPlaced());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        scans.cancel(event.getPlayer().getUniqueId());
    }
}
