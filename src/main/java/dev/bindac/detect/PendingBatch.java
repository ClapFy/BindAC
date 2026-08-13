package dev.bindac.detect;

import org.bukkit.scheduler.BukkitTask;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One sign's worth of probes awaiting a reply, along with the scheduled work and the
 * world changes that have to be undone when it finishes.
 *
 * <p>Exactly one of the reply and the timeout may finish a batch. {@link #claim()}
 * resolves that race: the packet listener calls it from a netty thread, the timeout
 * task from the main thread, and only the winner proceeds.
 */
final class PendingBatch {
    private final List<ScanSession.Assignment> assignments;
    private final AtomicBoolean claimed = new AtomicBoolean();
    private final String ownerToken = UUID.randomUUID().toString();

    private volatile BukkitTask openTask;
    private volatile BukkitTask closeTask;
    private volatile BukkitTask timeoutTask;

    private boolean signPlaced;
    private boolean supportPlaced;
    private boolean signMarked;
    private boolean supportMarked;

    PendingBatch(List<ScanSession.Assignment> assignments) {
        this.assignments = List.copyOf(assignments);
    }

    List<ScanSession.Assignment> assignments() {
        return assignments;
    }

    int size() {
        return assignments.size();
    }

    String ownerToken() {
        return ownerToken;
    }

    boolean claim() {
        return claimed.compareAndSet(false, true);
    }

    boolean isClaimed() {
        return claimed.get();
    }

    void trackOpen(BukkitTask task) {
        this.openTask = task;
    }

    void trackClose(BukkitTask task) {
        this.closeTask = task;
    }

    void trackTimeout(BukkitTask task) {
        this.timeoutTask = task;
    }

    void cancelTasks() {
        openTask = cancel(openTask);
        closeTask = cancel(closeTask);
        timeoutTask = cancel(timeoutTask);
    }

    private static BukkitTask cancel(BukkitTask task) {
        if (task != null) {
            task.cancel();
        }
        return null;
    }

    void markSignPlaced() {
        this.signPlaced = true;
    }

    void markSupportPlaced() {
        this.supportPlaced = true;
    }

    void markSignOwned() {
        this.signMarked = true;
    }

    void markSupportOwned() {
        this.supportMarked = true;
    }

    boolean signPlaced() {
        return signPlaced;
    }

    boolean supportPlaced() {
        return supportPlaced;
    }

    boolean signMarked() {
        return signMarked;
    }

    boolean supportMarked() {
        return supportMarked;
    }

    void clearSignPlaced() {
        this.signPlaced = false;
        this.signMarked = false;
    }

    void clearSupportPlaced() {
        this.supportPlaced = false;
        this.supportMarked = false;
    }
}
