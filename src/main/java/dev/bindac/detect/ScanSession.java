package dev.bindac.detect;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.util.Vector3i;
import dev.bindac.config.ModSignature;
import dev.bindac.config.Probe;
import org.bukkit.block.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One player's in-progress scan: the probe queue, the results gathered so far, and
 * the world state that must be put back when it ends.
 *
 * <p>All mutation happens on the main server thread. {@link #pending()} is volatile
 * only because the packet listener reads it off the netty thread to decide whether an
 * incoming sign update belongs to this scan.
 */
final class ScanSession {
    private final UUID playerId;
    private final List<ModSignature> signatures;
    private final List<Assignment> assignments;

    private final Map<String, List<Boolean>> results = new LinkedHashMap<>();

    private final ProbeSite site;
    private final boolean frontSide;

    private int nextAssignment;
    private boolean inconclusive;
    private boolean protocolError;
    private volatile PendingBatch pending;

    ScanSession(UUID playerId, List<ModSignature> signatures, ProbeSite site, boolean frontSide) {
        this.playerId = playerId;
        this.signatures = List.copyOf(signatures);
        this.site = site;
        this.frontSide = frontSide;
        this.assignments = new ArrayList<>();

        for (ModSignature signature : this.signatures) {
            List<Probe> probes = signature.probes();
            List<Boolean> values = new ArrayList<>(probes.size());
            for (int index = 0; index < probes.size(); index++) {
                assignments.add(new Assignment(signature, index, probes.get(index)));
                values.add(false);
            }
            results.put(signature.id(), values);
        }
    }

    UUID playerId() {
        return playerId;
    }

    ProbeSite site() {
        return site;
    }

    boolean frontSide() {
        return frontSide;
    }

    PendingBatch pending() {
        return pending;
    }

    void clearPending() {
        this.pending = null;
    }

    boolean isInconclusive() {
        return inconclusive;
    }

    void markInconclusive() {
        this.inconclusive = true;
    }

    boolean isProtocolError() {
        return protocolError;
    }

    void markProtocolError() {
        this.protocolError = true;
        this.inconclusive = true;
    }

    boolean hasMoreProbes() {
        return nextAssignment < assignments.size();
    }

    PendingBatch beginNextBatch(int size) {
        int end = Math.min(nextAssignment + size, assignments.size());
        PendingBatch batch = new PendingBatch(assignments.subList(nextAssignment, end));
        nextAssignment = end;
        this.pending = batch;
        return batch;
    }

    void recordBatch(PendingBatch batch, String[] lines) {
        List<Assignment> batched = batch.assignments();
        for (int index = 0; index < batched.size(); index++) {
            Assignment assignment = batched.get(index);
            String returned = index < lines.length ? lines[index] : null;
            boolean present = DecisionEngine.isPresent(assignment.probe().key(), returned);
            results.get(assignment.signature().id()).set(assignment.probeIndex(), present);
        }
    }

    boolean hasBlockedDetection() {
        return signatures.stream()
                .anyMatch(signature -> signature.blocked() && isPresent(signature));
    }

    List<ModSignature> detectedSignatures() {
        return signatures.stream().filter(this::isPresent).toList();
    }

    private boolean isPresent(ModSignature signature) {
        return signature.isPresent(results.get(signature.id()));
    }

    record Assignment(ModSignature signature, int probeIndex, Probe probe) {
    }

    /**
     * The block the probe sign temporarily replaces, plus the block below it.
     *
     * <p>{@code clientState} is the PacketEvents encoding of the original block, used
     * to visually restore the player's view without waiting for a chunk resend.
     *
     * <p>{@code worldId} is what makes a site globally unique. Block coordinates repeat
     * across worlds, so a bare position identifies neither a reservation nor the sender
     * of a sign reply on its own.
     */
    record ProbeSite(
            UUID worldId,
            Vector3i position,
            WrappedBlockState clientState,
            BlockState originalState,
            BlockState supportState
    ) {
        SiteKey key() {
            return new SiteKey(worldId, position);
        }
    }

    record SiteKey(UUID worldId, Vector3i position) {
    }
}
