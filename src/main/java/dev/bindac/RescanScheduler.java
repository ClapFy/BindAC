package dev.bindac;

import dev.bindac.detect.ScanManager;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;

/** Owns the periodic rescan task and its reload/shutdown lifecycle. */
final class RescanScheduler {
    private final BindACPlugin plugin;
    private final ScanManager scans;
    private BukkitTask task;

    RescanScheduler(BindACPlugin plugin, ScanManager scans) {
        this.plugin = plugin;
        this.scans = scans;
    }

    void restart() {
        stop();
        if (!plugin.settings().timing().rescanEnabled()) {
            return;
        }

        long period = plugin.settings().timing().rescanPeriodTicks();
        task = Bukkit.getScheduler().runTaskTimer(plugin,
                () -> Bukkit.getOnlinePlayers().forEach(player -> scans.request(player, false)),
                period,
                period);
    }

    void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }
}
