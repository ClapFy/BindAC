package dev.bindac.detect;

import com.github.retrooper.packetevents.util.Vector3i;
import dev.bindac.BindACPlugin;
import dev.bindac.action.ActionExecutor;
import dev.bindac.config.ModSignature;
import dev.bindac.config.PluginConfig;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.scheduler.BukkitTask;

import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runs scans: sends each probe sign, collects the reply or times out, and hands the outcome
 * to the {@link ActionExecutor}. {@link ScanSession} makes the decisions.
 *
 * <p>Everything except {@link #intercept} runs on the main server thread.
 */
public final class ScanManager {
    /** Ticks between checks while a player is dead, loading, or using a container. */
    private static final long BUSY_RETRY_TICKS = 20L;
    /** Gives up on a player who stays busy for five minutes. */
    private static final int MAX_BUSY_RETRIES = 300;

    private final BindACPlugin plugin;
    private final ActionExecutor actions;
    private final ProbeSender sender = new ProbeSender();
    private final SecureRandom random = new SecureRandom();
    private final Map<UUID, ActiveScan> scans = new ConcurrentHashMap<>();
    private final ScanQueue queue;

    /** One player's running scan and its scheduled work. */
    private static final class ActiveScan {
        private final UUID playerId;
        private final ScanSession session;
        /** Read by the packet listener from the network thread. */
        private final Set<Vector3i> positions = ConcurrentHashMap.newKeySet();

        private ProbeSite heldSite;
        private BukkitTask nextTask;
        private BukkitTask releaseTask;
        private int busyRetries;

        private ActiveScan(UUID playerId, ScanSession session) {
            this.playerId = playerId;
            this.session = session;
        }
    }

    /** What happened to a scan request. */
    public enum StartResult {
        STARTED,
        BYPASSED,
        OFFLINE,
        NO_PROBES,
        ALREADY_RUNNING,
        /** Accepted and waiting for a free slot. */
        QUEUED,
        /** Already waiting; the duplicate request was ignored. */
        ALREADY_QUEUED,
        /** The queue is at its configured limit and rejected the request. */
        QUEUE_FULL,
        /** As many scans are already running as the configuration allows. */
        AT_CAPACITY
    }

    public ScanManager(BindACPlugin plugin, ActionExecutor actions) {
        this.plugin = plugin;
        this.actions = actions;
        this.queue = new ScanQueue(plugin, plugin::settings, this::start);
    }

    /**
     * Queues a scan.
     *
     * @param admin true for an operator-initiated check, which is served ahead of others
     */
    public StartResult request(Player player, boolean admin) {
        if (!player.isOnline()) {
            return StartResult.OFFLINE;
        }
        if (player.hasPermission(plugin.settings().bypassPermission())) {
            return StartResult.BYPASSED;
        }
        if (scans.containsKey(player.getUniqueId())) {
            return StartResult.ALREADY_RUNNING;
        }
        return queue.submit(player, admin);
    }

    /** Number of scans waiting to start, for diagnostics. */
    public int queuedScans() {
        return queue.size();
    }

    /** Number of scans currently running, for diagnostics. */
    public int activeScans() {
        return scans.size();
    }

    /** Starts a scan. Only the queue calls this, so every scan respects the limits. */
    private StartResult start(Player player) {
        PluginConfig config = plugin.settings();
        if (player.hasPermission(config.bypassPermission())) {
            return StartResult.BYPASSED;
        }
        List<ModSignature> signatures = plugin.modRegistry().enabled();
        if (signatures.isEmpty()) {
            return StartResult.NO_PROBES;
        }
        UUID playerId = player.getUniqueId();
        if (scans.containsKey(playerId)) {
            return StartResult.ALREADY_RUNNING;
        }
        if (scans.size() >= config.performance().maxConcurrentScans()) {
            return StartResult.AT_CAPACITY;
        }
        ActiveScan scan = new ActiveScan(playerId, new ScanSession(signatures, random));
        scans.put(playerId, scan);
        sendNext(scan);
        return StartResult.STARTED;
    }

    /**
     * Handles a sign update from the packet listener, off the main thread.
     *
     * @return true if the packet answers a probe and must not reach the server
     */
    public boolean intercept(Player player, Vector3i position, String[] lines) {
        ActiveScan scan = scans.get(player.getUniqueId());
        if (scan == null || !scan.positions.contains(position)) {
            return false;
        }
        String[] copy = lines == null ? new String[0] : lines.clone();
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (isCurrent(scan)) {
                    advance(scan, scan.session.onReply(copy));
                }
            });
        }
        return true;
    }

    /**
     * Stops treating sign edits at earlier probe positions as replies. Coordinates repeat in
     * every world, so after a world change they could belong to a real sign. A reply lost
     * this way times out and is asked for again.
     */
    public void forgetPositions(UUID playerId) {
        ActiveScan scan = scans.get(playerId);
        if (scan != null) {
            scan.positions.clear();
        }
    }

    /** Lets the player write on a sign they just placed where a probe was shown before. */
    public void forgetPosition(UUID playerId, Block placed) {
        ActiveScan scan = scans.get(playerId);
        if (scan != null) {
            scan.positions.remove(new Vector3i(placed.getX(), placed.getY(), placed.getZ()));
        }
    }

    /** Ends a player's scan without a result and drops any queued request. */
    public void cancel(UUID playerId) {
        queue.remove(playerId);
        ActiveScan scan = scans.remove(playerId);
        if (scan != null) {
            cleanUp(scan);
        }
    }

    /** Ends every running scan and clears the queue, for reload and shutdown. */
    public void cancelAll() {
        queue.clear();
        List.copyOf(scans.keySet()).forEach(this::cancel);
    }

    private void sendNext(ActiveScan scan) {
        Player player = Bukkit.getPlayer(scan.playerId);
        if (player == null || !isCurrent(scan)) {
            return;
        }
        ProbeSite site = isBusy(player) ? null : ProbeSite.choose(player);
        if (site == null) {
            if (++scan.busyRetries > MAX_BUSY_RETRIES) {
                finish(scan, player, true);
            } else {
                scan.nextTask = later(() -> sendNext(scan), BUSY_RETRY_TICKS);
            }
            return;
        }

        PluginConfig.ScanTiming timing = plugin.settings().timing();
        ProbeSheet sheet = scan.session.nextSheet();
        boolean held = scan.session.needsCompatibilityDelivery();
        scan.positions.add(site.position());
        try {
            if (held) {
                sender.sendHeld(player, site, sheet, failure -> onSendFailure(scan, failure));
                scan.heldSite = site;
                scan.releaseTask = later(() -> release(scan), timing.signHoldTicks());
            } else {
                sender.sendInstant(player, site, sheet, failure -> onSendFailure(scan, failure));
            }
        } catch (RuntimeException failure) {
            failToSend(scan, player, failure);
            return;
        }
        long window = timing.replyWindowTicks(player.getPing()) + (held ? timing.signHoldTicks() : 0L);
        scan.nextTask = later(() -> advance(scan, scan.session.onTimeout()), window);
    }

    /** Called from the network thread; the scan itself ends on the main thread. */
    private void onSendFailure(ActiveScan scan, Throwable failure) {
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                Player player = Bukkit.getPlayer(scan.playerId);
                if (player != null && isCurrent(scan)) {
                    failToSend(scan, player, failure);
                }
            });
        }
    }

    private void failToSend(ActiveScan scan, Player player, Throwable failure) {
        plugin.getLogger().warning("Could not send a probe to " + player.getName()
                + ": " + failure.getMessage());
        finish(scan, player, true);
    }

    private void advance(ActiveScan scan, ScanSession.Step step) {
        if (!isCurrent(scan) || step == ScanSession.Step.WAIT) {
            return;
        }
        cancelTask(scan.nextTask);
        release(scan);
        if (step == ScanSession.Step.SEND) {
            sendNext(scan);
            return;
        }
        Player player = Bukkit.getPlayer(scan.playerId);
        if (player != null) {
            finish(scan, player, false);
        } else {
            cancel(scan.playerId);
        }
    }

    /** @param protocolError true if the scan could not be carried out, whatever the client did */
    private void finish(ActiveScan scan, Player player, boolean protocolError) {
        // Only the caller that removes the scan reports it, so it never reports twice.
        if (scans.remove(scan.playerId, scan)) {
            cleanUp(scan);
            actions.finish(player, scan.session.outcome(), protocolError);
        }
    }

    private void cleanUp(ActiveScan scan) {
        cancelTask(scan.nextTask);
        release(scan);
    }

    /** Takes a held sign away again, which makes the client close it and reply. */
    private void release(ActiveScan scan) {
        cancelTask(scan.releaseTask);
        ProbeSite site = scan.heldSite;
        scan.heldSite = null;
        Player player = Bukkit.getPlayer(scan.playerId);
        if (site != null && player != null) {
            sender.restore(player, site);
        }
    }

    /**
     * Whether a probe would disturb the player or could not work right now. Closing the sign
     * editor closes whatever screen is open, and the client ignores signs in chunks it has
     * not received.
     */
    private static boolean isBusy(Player player) {
        InventoryType open = player.getOpenInventory().getType();
        return player.isDead()
                || (open != InventoryType.CRAFTING && open != InventoryType.CREATIVE)
                || !player.isChunkSent(player.getChunk());
    }

    private boolean isCurrent(ActiveScan scan) {
        return scans.get(scan.playerId) == scan;
    }

    private BukkitTask later(Runnable task, long ticks) {
        return Bukkit.getScheduler().runTaskLater(plugin, task, ticks);
    }

    private static void cancelTask(BukkitTask task) {
        if (task != null) {
            task.cancel();
        }
    }
}
