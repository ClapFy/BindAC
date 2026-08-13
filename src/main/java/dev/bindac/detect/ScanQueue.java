package dev.bindac.detect;

import dev.bindac.config.PluginConfig;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Bounded dispatcher in front of {@link ScanManager#start}.
 *
 * <p>Join scans, manual checks, and periodic rescans all place real blocks, so starting
 * them the moment they are requested lets a join wave or a rescan tick mutate the world
 * hundreds of times in one tick. Requests are queued here instead and released a few per
 * tick, which turns a spike into flat background load.
 *
 * <p>Administrative requests jump the queue but cannot starve it: they are taken from a
 * separate deque that shares the same per-tick budget.
 *
 * <p>Everything here runs on the main server thread.
 */
final class ScanQueue {
    private final Plugin plugin;
    private final Supplier<PluginConfig> settings;
    private final Starter starter;

    private final Deque<UUID> priority = new ArrayDeque<>();
    private final Deque<UUID> standard = new ArrayDeque<>();

    /** Mirrors the deques so duplicate requests are cheap to reject. */
    private final Set<UUID> queued = new HashSet<>();

    private BukkitTask drainTask;

    /** Starts one scan immediately; returns whether it actually began. */
    @FunctionalInterface
    interface Starter {
        ScanManager.StartResult start(Player player);
    }

    ScanQueue(Plugin plugin, Supplier<PluginConfig> settings, Starter starter) {
        this.plugin = plugin;
        this.settings = settings;
        this.starter = starter;
    }

    /**
     * Queues a scan request.
     *
     * @param admin true for an operator-initiated check, which is served first
     */
    ScanManager.StartResult submit(Player player, boolean admin) {
        UUID id = player.getUniqueId();
        if (queued.contains(id)) {
            return ScanManager.StartResult.ALREADY_QUEUED;
        }
        PluginConfig.Performance limits = settings.get().performance();
        if (queued.size() >= limits.maxQueuedScans()) {
            return ScanManager.StartResult.QUEUE_FULL;
        }

        queued.add(id);
        (admin ? priority : standard).addLast(id);
        ensureDraining();
        return ScanManager.StartResult.QUEUED;
    }

    /** Drops a queued request, for a player who disconnected before it ran. */
    void remove(UUID playerId) {
        if (queued.remove(playerId)) {
            priority.remove(playerId);
            standard.remove(playerId);
        }
    }

    /** Clears every pending request, for reload and shutdown. */
    void clear() {
        queued.clear();
        priority.clear();
        standard.clear();
        stopDraining();
    }

    int size() {
        return queued.size();
    }

    private void ensureDraining() {
        if (drainTask == null) {
            drainTask = Bukkit.getScheduler().runTaskTimer(plugin, this::drain, 1L, 1L);
        }
    }

    private void stopDraining() {
        if (drainTask != null) {
            drainTask.cancel();
            drainTask = null;
        }
    }

    /**
     * Releases up to the per-tick budget, skipping requests that can no longer run.
     *
     * <p>A request that comes back {@code ALREADY_RUNNING} or {@code SITE_CONFLICT} is
     * dropped rather than requeued: both mean another scan already owns what this one
     * needs, and requeuing would spin. {@code AT_CAPACITY} is different — it is purely
     * temporary — so that request goes back to the front of its queue and the drain
     * stops for this tick rather than burning the budget on certain failures.
     */
    private void drain() {
        PluginConfig.Performance limits = settings.get().performance();
        int budget = limits.maxScanStartsPerTick();
        int started = 0;

        while (started < budget) {
            boolean fromPriority = !priority.isEmpty();
            UUID id = pollNext();
            if (id == null) {
                break;
            }

            Player player = Bukkit.getPlayer(id);
            if (player == null || !player.isOnline()) {
                queued.remove(id);
                continue;
            }

            ScanManager.StartResult result = starter.start(player);
            if (result == ScanManager.StartResult.AT_CAPACITY) {
                // Put it back on the deque it came from, so a deferred admin check keeps
                // its priority, and wait: retrying the rest of the queue now would only
                // produce the same answer for every one of them.
                (fromPriority ? priority : standard).addFirst(id);
                break;
            }

            queued.remove(id);
            // Counting only real starts keeps a run of bypassed or offline players from
            // consuming the budget and stalling the queue behind them.
            if (result == ScanManager.StartResult.STARTED) {
                started++;
            }
        }

        if (queued.isEmpty()) {
            stopDraining();
        }
    }

    private UUID pollNext() {
        UUID id = priority.pollFirst();
        return id != null ? id : standard.pollFirst();
    }
}
