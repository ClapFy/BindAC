package dev.bindac.detect;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerCloseWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenSignEditor;
import org.bukkit.entity.Player;

/**
 * The client-facing packets of a probe.
 *
 * <p>The sign block itself is placed through the Bukkit world rather than faked with
 * packets: clients connecting through ViaFabricPlus reject the editor unless a real
 * client-side sign block entity exists. Only the editor open/close and the visual
 * restore are sent directly.
 */
public class SignProbePackets {
    /**
     * Opens the sign editor on the probe block and immediately closes the window.
     *
     * <p>Both handlers run on the client's render thread in packet order, so the close
     * lands after the editor has flattened its components into plain strings but before
     * a frame is drawn. The client then submits those lines as a normal sign update.
     */
    public void open(Player player, Vector3i position, boolean frontSide) {
        var manager = PacketEvents.getAPI().getPlayerManager();
        manager.sendPacket(player, new WrapperPlayServerOpenSignEditor(position, frontSide));
        manager.sendPacket(player, new WrapperPlayServerCloseWindow(0));
    }

    /** Shows the player the block that really occupies the probe position. */
    public void restore(Player player, Vector3i position, WrappedBlockState realState) {
        if (player.isOnline()) {
            PacketEvents.getAPI().getPlayerManager().sendPacket(player,
                    new WrapperPlayServerBlockChange(position, realState));
        }
    }
}
