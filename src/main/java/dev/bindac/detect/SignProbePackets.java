package dev.bindac.detect;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenSignEditor;
import org.bukkit.entity.Player;

/**
 * The client-facing packets of a probe.
 *
 * <p>The sign block itself is placed through the Bukkit world rather than faked with
 * packets: clients connecting through ViaFabricPlus reject the editor unless a real
 * client-side sign block entity exists. Only the editor open and visual restore are
 * sent directly.
 */
public class SignProbePackets {
    /**
     * Opens the sign editor on the probe block. Removing the real sign a few ticks later
     * closes the editor and makes the client submit its flattened lines.
     */
    public void open(Player player, Vector3i position, boolean frontSide) {
        if (player.isOnline()) {
            PacketEvents.getAPI().getPlayerManager().sendPacket(player,
                    new WrapperPlayServerOpenSignEditor(position, frontSide));
        }
    }

    /** Shows the player the block that really occupies the probe position. */
    public void restore(Player player, Vector3i position, WrappedBlockState realState) {
        if (player.isOnline()) {
            PacketEvents.getAPI().getPlayerManager().sendPacket(player,
                    new WrapperPlayServerBlockChange(position, realState));
        }
    }
}
