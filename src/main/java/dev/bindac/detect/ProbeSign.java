package dev.bindac.detect;

import dev.bindac.config.Probe;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.logging.Logger;

/**
 * Places and removes the short-lived sign a probe is written on.
 *
 * <p>Restoring the world is kept separate from restoring the player's view: the blocks
 * must go back even when the player has already disconnected, whereas the packet is
 * only meaningful while they are still online.
 */
final class ProbeSign {
    /** A sign side renders exactly four lines. */
    static final int LINES_PER_SIDE = 4;

    private final SignProbePackets packets;
    private final Logger logger;

    ProbeSign(SignProbePackets packets, Logger logger) {
        this.packets = packets;
        this.logger = logger;
    }

    /**
     * Replaces the probe block with a sign carrying {@code assignments} and pushes the
     * populated tile entity to the player.
     *
     * <p>A floating sign would pop off, so an air block below is temporarily filled with
     * a barrier. Placement flags are set only after each change succeeds, so a failure
     * part-way through still restores exactly what was placed.
     *
     * @throws IllegalStateException if the block did not become a sign
     */
    void place(Player player, ScanSession session, PendingBatch batch,
               List<ScanSession.Assignment> assignments) {
        ScanSession.ProbeSite site = session.site();
        Block support = site.supportState().getBlock();
        if (support.getType().isAir()) {
            support.setType(Material.BARRIER, false);
            batch.markSupportPlaced();
        }

        Block block = site.originalState().getBlock();
        block.setType(Material.OAK_SIGN, false);
        batch.markSignPlaced();

        if (!(block.getState() instanceof Sign sign)) {
            throw new IllegalStateException("temporary probe block did not create a sign entity");
        }

        SignSide side = sign.getSide(session.frontSide() ? Side.FRONT : Side.BACK);
        for (int line = 0; line < LINES_PER_SIDE; line++) {
            side.line(line, line < assignments.size()
                    ? probeComponent(assignments.get(line).probe())
                    : Component.empty());
        }
        sign.update(true, false);

        // Send the populated tile state explicitly. Otherwise the broadcast of the empty
        // sign placement can reach the client after our text and blank the probe.
        player.sendBlockUpdate(block.getLocation(), sign);
    }

    /**
     * A keybind or translate component: the client resolves it if some mod registered
     * that key and echoes the key itself if not.
     */
    private static Component probeComponent(Probe probe) {
        return probe.type() == Probe.Type.KEYBIND
                ? Component.keybind(probe.key())
                : Component.translatable(probe.key());
    }

    /** Opens the probe sign's editor on the player's client. */
    void open(Player player, ScanSession session) {
        packets.open(player, session.site().position(), session.frontSide());
    }

    /**
     * Puts the original blocks back, but only those this batch actually placed and
     * still owns. Does nothing if this batch placed none.
     *
     * <p>Restoration force-applies a captured {@link BlockState}, which would happily
     * overwrite whatever occupies the block now. Between placement and restore another
     * plugin, a piston, or a player can legitimately change it. Each block is therefore
     * checked against the material BindAC left there: anything else means ownership was
     * lost and the current state is kept.
     */
    boolean restoreWorld(ScanSession session, PendingBatch batch) {
        if (batch == null) {
            return true;
        }
        ScanSession.ProbeSite site = session.site();
        if (batch.signPlaced()
                && restoreIfOwned(site.originalState(), Material.OAK_SIGN, "probe sign")) {
            batch.clearSignPlaced();
        }
        if (batch.supportPlaced()
                && restoreIfOwned(site.supportState(), Material.BARRIER, "probe support block")) {
            batch.clearSupportPlaced();
        }
        return !batch.signPlaced() && !batch.supportPlaced();
    }

    /** Returns true when the block was restored or is no longer owned by this scan. */
    private boolean restoreIfOwned(BlockState captured, Material expected, String description) {
        Block block = captured.getBlock();
        if (block.getType() != expected) {
            logger.warning("Leaving the " + description + " at " + block.getX() + ","
                    + block.getY() + "," + block.getZ() + " in " + block.getWorld().getName()
                    + " alone: it now holds " + block.getType() + " rather than the expected "
                    + expected + ", so BindAC no longer owns it");
            return true;
        }
        if (captured.update(true, false)) {
            return true;
        }
        logger.warning("Could not restore the " + description + " at " + block.getX() + ","
                + block.getY() + "," + block.getZ() + " in " + block.getWorld().getName());
        return false;
    }

    /** Re-sends the real block so the player stops seeing the probe sign. */
    void restoreView(Player player, ScanSession session) {
        packets.restore(player, session.site().position(), session.site().clientState());
    }

    /** Full cleanup for a player who is still connected. */
    boolean restore(Player player, ScanSession session, PendingBatch batch) {
        boolean restored = restoreWorld(session, batch);
        restoreView(player, session);
        return restored;
    }
}
