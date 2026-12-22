package dev.bindac.detect;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUpdateSign;
import org.bukkit.entity.Player;

/** Catches the sign updates clients send in reply to a probe. */
public final class SignUpdateListener extends PacketListenerAbstract {
    private final ScanManager scans;

    public SignUpdateListener(ScanManager scans) {
        this.scans = scans;
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.UPDATE_SIGN
                || !(event.getPlayer() instanceof Player player)) {
            return;
        }

        WrapperPlayClientUpdateSign packet = new WrapperPlayClientUpdateSign(event);
        if (scans.intercept(player, packet.getBlockPosition(), packet.getTextLines())) {
            // The server has no sign there and would treat the reply as an invalid edit.
            event.setCancelled(true);
        }
    }
}
