package dev.bindac.detect;

import dev.bindac.config.Probe;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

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
    private static final String SUPPORT_METADATA = "bindac-probe-owner";

    private final SignProbePackets packets;
    private final JavaPlugin plugin;
    private final Logger logger;
    private final NamespacedKey ownerKey;

    ProbeSign(SignProbePackets packets, JavaPlugin plugin) {
        this.packets = packets;
        this.plugin = plugin;
        this.logger = plugin.getLogger();
        this.ownerKey = new NamespacedKey(plugin, "probe-owner");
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
        Block block = site.originalState().getBlock();

        // A site is captured once and reused for every batch. Do not erase a block
        // placed in the gap after the previous batch restored the world.
        if (!block.getType().isAir()) {
            throw new IllegalStateException("probe site changed before placement");
        }
        if (site.supportState().getType().isAir() && !support.getType().isAir()) {
            throw new IllegalStateException("probe support site changed before placement");
        }

        if (support.getType().isAir()) {
            support.setType(Material.BARRIER, false);
            batch.markSupportPlaced();
            support.setMetadata(SUPPORT_METADATA,
                    new FixedMetadataValue(plugin, batch.ownerToken()));
            batch.markSupportOwned();
        }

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
        sign.getPersistentDataContainer().set(
                ownerKey, PersistentDataType.STRING, batch.ownerToken());
        if (!sign.update(true, false)) {
            throw new IllegalStateException("temporary probe sign state did not update");
        }
        batch.markSignOwned();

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
     * overwrite whatever occupies the block now. Each temporary block therefore carries
     * the batch's ownership marker. A missing or different marker means the current state
     * is kept, even when its material still looks like one of BindAC's probe blocks.
     */
    boolean restoreWorld(ScanSession session, PendingBatch batch) {
        if (batch == null) {
            return true;
        }
        ScanSession.ProbeSite site = session.site();
        if (batch.signPlaced()
                && restoreSignIfOwned(site.originalState(), batch)) {
            batch.clearSignPlaced();
        }
        if (batch.supportPlaced()
                && restoreSupportIfOwned(site.supportState(), batch)) {
            batch.clearSupportPlaced();
        }
        return !batch.signPlaced() && !batch.supportPlaced();
    }

    private boolean restoreSignIfOwned(BlockState captured, PendingBatch batch) {
        Block block = captured.getBlock();
        boolean owned = block.getType() == Material.OAK_SIGN;
        if (owned && batch.signMarked()) {
            owned = block.getState() instanceof Sign sign
                    && batch.ownerToken().equals(sign.getPersistentDataContainer()
                    .get(ownerKey, PersistentDataType.STRING));
        }
        return restoreIfOwned(captured, owned, "probe sign", batch.ownerToken());
    }

    private boolean restoreSupportIfOwned(BlockState captured, PendingBatch batch) {
        Block block = captured.getBlock();
        boolean owned = block.getType() == Material.BARRIER;
        if (owned && batch.supportMarked()) {
            owned = block.getMetadata(SUPPORT_METADATA).stream()
                    .filter(value -> value.getOwningPlugin() == plugin)
                    .map(MetadataValue::asString)
                    .anyMatch(batch.ownerToken()::equals);
        }
        boolean restored = restoreIfOwned(
                captured, owned, "probe support block", batch.ownerToken());
        if (owned && restored) {
            block.removeMetadata(SUPPORT_METADATA, plugin);
        }
        return restored;
    }

    /** Returns true when the block was restored or is no longer owned by this batch. */
    private boolean restoreIfOwned(BlockState captured, boolean owned,
                                   String description, String ownerToken) {
        Block block = captured.getBlock();
        if (!owned) {
            logger.warning("Leaving the " + description + " at " + block.getX() + ","
                    + block.getY() + "," + block.getZ() + " in " + block.getWorld().getName()
                    + " alone: its ownership marker no longer matches batch " + ownerToken);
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
