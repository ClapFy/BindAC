package dev.bindac.detect;

import com.github.retrooper.packetevents.util.Vector3i;
import dev.bindac.BindACPlugin;
import dev.bindac.action.ActionExecutor;
import dev.bindac.config.ModSignature;
import dev.bindac.config.PluginConfig;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Drives scans: one session per player, probes sent a signful at a time.
 *
 * <p>Each batch places a real sign, opens its editor, then removes the sign so the
 * client submits the flattened lines. A batch ends on either the client's reply or a
 * timeout, whichever claims it first, and the world is restored on every exit path.
 *
 * <p>Everything except {@link #intercept} runs on the main server thread.
 */
public final class ScanManager {
    private final BindACPlugin plugin;
    private final ActionExecutor actions;
    private final ProbeSign probeSign;
    private final ProbeJournal probeJournal;
    private final Map<UUID, ScanSession> sessions = new ConcurrentHashMap<>();

    /**
     * Probe blocks currently claimed by a running scan, mapped to their owner.
     *
     * <p>Two players in the same spot would otherwise pick the same block, and the
     * second placement would capture the first one's temporary sign as the "original"
     * state to restore. Keyed by world and position, since coordinates repeat per world.
     */
    private final Map<ScanSession.SiteKey, UUID> reservations = new ConcurrentHashMap<>();

    private final ScanQueue queue;

    public ScanManager(BindACPlugin plugin, SignProbePackets packets, ActionExecutor actions,
                       ProbeJournal probeJournal) {
        this.plugin = plugin;
        this.actions = actions;
        this.probeSign = new ProbeSign(packets, plugin);
        this.probeJournal = probeJournal;
        this.queue = new ScanQueue(plugin, plugin::settings, this::start);
    }

    /**
     * Queues a scan instead of starting it immediately.
     *
     * <p>This is the entry point for joins and periodic rescans, which can otherwise
     * request hundreds of scans in a single tick.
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
        if (sessions.containsKey(player.getUniqueId())) {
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
        return sessions.size();
    }

    /** Why a scan request did not turn into a running scan. */
    public enum StartResult {
        STARTED,
        BYPASSED,
        OFFLINE,
        NO_PROBES,
        ALREADY_RUNNING,
        /** Every candidate block near the player is already claimed by another scan. */
        SITE_CONFLICT,
        /** Accepted and waiting for a free slot in the dispatcher. */
        QUEUED,
        /** Already waiting in the queue; the duplicate request was ignored. */
        ALREADY_QUEUED,
        /** The queue is at its configured limit and rejected the request. */
        QUEUE_FULL,
        /** As many scans are already running as the configuration allows. */
        AT_CAPACITY,
        ERROR
    }

    /**
     * Starts a scan immediately, replacing nothing: a player already being scanned is
     * left alone.
     *
     * <p>Private on purpose. Callers go through {@link #request}, so every scan is paced
     * by the dispatcher and no path can bypass the per-tick budget.
     */
    private StartResult start(Player player) {
        if (!player.isOnline()) {
            return StartResult.OFFLINE;
        }
        PluginConfig config = plugin.settings();
        if (player.hasPermission(config.bypassPermission())) {
            return StartResult.BYPASSED;
        }
        List<ModSignature> signatures = plugin.modRegistry().enabled();
        if (signatures.isEmpty()) {
            return StartResult.NO_PROBES;
        }
        // Restarting mid-scan would strand the previous session's sign, and a periodic
        // rescan can easily land on a player who is still answering the last one.
        if (sessions.containsKey(player.getUniqueId())) {
            return StartResult.ALREADY_RUNNING;
        }
        // The queue paces how fast scans start; this caps how many run at once, which is
        // what actually bounds concurrent probe blocks and pending scheduler tasks.
        if (sessions.size() >= config.performance().maxConcurrentScans()) {
            return StartResult.AT_CAPACITY;
        }

        ScanSession.ProbeSite site =
                ProbeSiteBuilder.create(player, config.placement().signY(), reservations::containsKey);
        if (site == null) {
            plugin.getLogger().warning(
                    "No usable air block for a sign probe near " + player.getName() + "; scan skipped");
            return StartResult.ERROR;
        }
        // The search above skips reserved candidates, but only this claim is atomic:
        // another scan starting in the same tick could have taken the block in between.
        if (reservations.putIfAbsent(site.key(), player.getUniqueId()) != null) {
            return StartResult.SITE_CONFLICT;
        }

        ScanSession session = new ScanSession(
                player.getUniqueId(), signatures, site, config.placement().frontSide());
        sessions.put(player.getUniqueId(), session);
        // Disk I/O stays off the server thread, but the first world mutation waits for
        // durable persistence so an abrupt process death can still be reconciled.
        probeJournal.add(session).whenComplete((ignored, failure) -> {
            if (plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin,
                        () -> onJournalReady(session, failure));
            }
        });
        return StartResult.STARTED;
    }

    private void onJournalReady(ScanSession session, Throwable failure) {
        Player player = Bukkit.getPlayer(session.playerId());
        if (failure != null) {
            plugin.getLogger().severe("Could not journal a probe site; scan skipped: "
                    + failure.getMessage());
            if (sessions.remove(session.playerId(), session)) {
                cleanUp(session);
            }
            return;
        }
        if (player == null || !isCurrent(player, session)) {
            if (sessions.remove(session.playerId(), session)) {
                cleanUp(session);
            }
            return;
        }
        sendNextBatch(player, session);
    }

    /**
     * Handles a sign update from the packet listener, off the main thread.
     *
     * @return true if the packet was this plugin's probe reply and should be cancelled
     */
    public boolean intercept(Player player, Vector3i position, boolean frontSide, String[] lines) {
        ScanSession session = sessions.get(player.getUniqueId());
        if (session == null
                || !session.site().position().equals(position)
                || session.frontSide() != frontSide) {
            // World changes cancel sessions synchronously on the main thread. This
            // packet path intentionally reads only immutable/session-owned state and
            // never calls player.getWorld() from Netty.
            return false;
        }
        PendingBatch batch = session.pending();
        if (batch == null || !batch.claim()) {
            // Either nothing is awaiting a reply, or the timeout already ended this
            // batch. Still ours, so the packet is cancelled either way.
            return true;
        }

        String[] copy = lines == null ? new String[0] : lines.clone();
        Bukkit.getScheduler().runTask(plugin, () -> onReply(session, batch, copy));
        return true;
    }

    /** Ends a player's scan, drops any queued request, and undoes its world changes. */
    public void cancel(UUID playerId) {
        queue.remove(playerId);
        ScanSession session = sessions.remove(playerId);
        if (session != null) {
            cleanUp(session);
        }
    }

    /** Ends every running scan and clears the queue, for reload and shutdown. */
    public void cancelAll() {
        queue.clear();
        List.copyOf(sessions.keySet()).forEach(this::cancel);
    }

    private void sendNextBatch(Player player, ScanSession session) {
        if (!isCurrent(player, session)) {
            return;
        }
        if (!session.hasMoreProbes()) {
            complete(player, session);
            return;
        }

        PendingBatch batch = session.beginNextBatch(plugin.settings().placement().keysPerSign());
        try {
            probeSign.place(player, session, batch, batch.assignments());
        } catch (RuntimeException failure) {
            plugin.getLogger().warning(
                    "Could not place a sign probe for " + player.getName() + ": " + failure.getMessage());
            abort(player, session, batch, true);
            return;
        }

        // Give the client a tick to receive the block and its text before the editor
        // opens on it.
        batch.trackOpen(Bukkit.getScheduler().runTaskLater(plugin,
                () -> openEditor(session, batch), 1L));
    }

    private void openEditor(ScanSession session, PendingBatch batch) {
        Player player = currentPlayer(session, batch);
        if (player == null) {
            return;
        }
        try {
            probeSign.open(player, session);
        } catch (RuntimeException failure) {
            plugin.getLogger().warning(
                    "Could not open the sign editor for " + player.getName() + ": " + failure.getMessage());
            abort(player, session, batch, true);
            return;
        }

        PluginConfig.ScanTiming timing = plugin.settings().timing();

        // ViaFabricPlus may defer the open onto the render thread, so the sign is held
        // briefly: removing it is what makes the editor submit its flattened lines.
        batch.trackClose(Bukkit.getScheduler().runTaskLater(plugin,
                () -> removeSign(session, batch), timing.signHoldTicks()));

        batch.trackTimeout(Bukkit.getScheduler().runTaskLater(plugin,
                () -> onTimeout(session, batch), timing.responseDeadlineTicks()));
    }

    /** Removes the probe sign, which prompts the client to send its reply. */
    private void removeSign(ScanSession session, PendingBatch batch) {
        Player player = currentPlayer(session, batch);
        if (player == null) {
            return;
        }
        probeSign.restore(player, session, batch);
    }

    private void onReply(ScanSession session, PendingBatch batch, String[] lines) {
        Player player = Bukkit.getPlayer(session.playerId());
        if (player == null || !isCurrent(player, session) || session.pending() != batch) {
            // The player left, or the session was cancelled, between the packet arriving
            // and this task running. cancel() has already restored the world.
            return;
        }
        batch.cancelTasks();
        boolean restored = probeSign.restore(player, session, batch);

        if (!restored) {
            session.markProtocolError();
            complete(player, session);
            return;
        }

        if (DecisionEngine.isWholeBatchEmpty(lines, batch.size())) {
            session.markInconclusive();
        } else {
            session.recordBatch(batch, lines);
        }
        session.clearPending();

        // Enforcement only needs one confirmed blocked signature, and stopping there
        // saves several editor cycles. scan-all-mods keeps probing so the report lists
        // every mod the client resolved rather than the first in registry order.
        if (!plugin.settings().enforcement().scanAllMods() && session.hasBlockedDetection()) {
            complete(player, session);
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> sendNextBatch(player, session),
                plugin.settings().timing().batchDelayTicks());
    }

    private void onTimeout(ScanSession session, PendingBatch batch) {
        if (session.pending() != batch || !batch.claim()) {
            return;
        }
        Player player = Bukkit.getPlayer(session.playerId());
        if (player == null || !isCurrent(player, session)) {
            // The player vanished without a quit event reaching us first. Drop this
            // session so its probe sign is never left standing in the world.
            if (sessions.remove(session.playerId(), session)) {
                cleanUp(session);
            }
            return;
        }
        // A late reply cannot be told apart from the next batch's, since both use the
        // same position. Ending the scan avoids attributing a stale packet to unrelated
        // probes; the result stays explicitly inconclusive.
        abort(player, session, batch);
    }

    /** Restores the batch, marks the scan inconclusive, and reports what was gathered. */
    private void abort(Player player, ScanSession session, PendingBatch batch) {
        abort(player, session, batch, false);
    }

    /**
     * @param protocolError true when the probe could not be carried out at all, as
     *                      opposed to the client simply not answering
     */
    private void abort(Player player, ScanSession session, PendingBatch batch, boolean protocolError) {
        batch.cancelTasks();
        boolean restored = probeSign.restore(player, session, batch);
        if (protocolError) {
            session.markProtocolError();
        } else {
            session.markInconclusive();
        }
        if (restored) {
            session.clearPending();
        }
        complete(player, session);
    }

    private void complete(Player player, ScanSession session) {
        // Only the caller that removes the session reports it, so a reply racing a
        // cancel cannot produce two results for one scan.
        if (!sessions.remove(session.playerId(), session)) {
            return;
        }
        cleanUp(session);
        actions.finish(player, session.detectedSignatures(),
                session.isInconclusive(), session.isProtocolError());
    }

    /**
     * Restores whatever a session left behind. The world is always put back; the view
     * packet is sent only if the player is still connected to receive it.
     */
    private void cleanUp(ScanSession session) {
        PendingBatch batch = session.pending();
        if (batch != null) {
            batch.cancelTasks();
        }
        boolean restored = probeSign.restoreWorld(session, batch);
        if (restored) {
            probeJournal.remove(session);
        } else {
            plugin.getLogger().warning("Keeping the probe journal entry for "
                    + session.playerId() + " because world restoration failed");
        }
        session.clearPending();

        Player player = Bukkit.getPlayer(session.playerId());
        if (player != null && player.isOnline()) {
            probeSign.restoreView(player, session);
        }

        // Released last, and only if this session is still the owner, so a scan that
        // already restarted elsewhere cannot have its claim dropped by a late cleanup.
        // Every teardown path reaches here, which is what makes the release idempotent.
        reservations.remove(session.site().key(), session.playerId());
    }

    /** Returns the player only while this batch is still the live one. */
    private Player currentPlayer(ScanSession session, PendingBatch batch) {
        Player player = Bukkit.getPlayer(session.playerId());
        if (player == null || !isCurrent(player, session)
                || session.pending() != batch || batch.isClaimed()) {
            return null;
        }
        return player;
    }

    private boolean isCurrent(Player player, ScanSession session) {
        return player.isOnline() && sessions.get(player.getUniqueId()) == session;
    }
}
