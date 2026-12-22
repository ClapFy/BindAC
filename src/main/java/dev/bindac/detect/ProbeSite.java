package dev.bindac.detect;

import com.github.retrooper.packetevents.util.Vector3i;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.TileState;
import org.bukkit.entity.Player;

/** The block that one client briefly sees as a sign. The real block is never changed. */
record ProbeSite(Block block, Vector3i position) {
    /** Heights relative to the player's feet, nearest hidden spot first. */
    private static final int[] OFFSETS = {-3, -2, -4, -5, 3, 4, 5};

    /**
     * Picks a block near the player, or returns {@code null} if none is suitable.
     *
     * <p>A block below solid ground is preferred, because a held sign is hidden there.
     */
    static ProbeSite choose(Player player) {
        ProbeSite fallback = null;
        for (int offset : OFFSETS) {
            Block block = player.getLocation().getBlock().getRelative(0, offset, 0);
            if (!isUsable(block)) {
                continue;
            }
            ProbeSite site = new ProbeSite(
                    block, new Vector3i(block.getX(), block.getY(), block.getZ()));
            if (offset < 0 && block.getRelative(BlockFace.UP).getType().isOccluding()) {
                return site;
            }
            if (fallback == null) {
                fallback = site;
            }
        }
        return fallback;
    }

    private static boolean isUsable(Block block) {
        World world = block.getWorld();
        // Restoring a chest or sign would need its contents too, so those are left alone.
        return block.getY() >= world.getMinHeight()
                && block.getY() < world.getMaxHeight()
                && !(block.getState(false) instanceof TileState);
    }
}
