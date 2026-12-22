package dev.bindac.detect;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.netty.channel.ChannelHelper;
import com.github.retrooper.packetevents.protocol.nbt.NBTByte;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTList;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.nbt.NBTType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityTypes;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBundle;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerCloseWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenSignEditor;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import io.netty.channel.ChannelFuture;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.function.Consumer;

/**
 * Shows a probe sign to one client. The sign exists only in packets: the server's world is
 * never changed and no other player receives anything.
 */
final class ProbeSender {
    /**
     * Opens and closes the sign editor inside one packet bundle.
     *
     * <p>The client handles a bundle in one go, before it draws the next frame. It reads the
     * sign text when the editor opens and submits it when the editor closes, so it answers
     * without the editor being drawn.
     *
     * @param onFailure called on the network thread if the packets could not be written
     */
    void sendInstant(Player player, ProbeSite site, ProbeSheet sheet,
                     Consumer<Throwable> onFailure) {
        send(player, List.of(
                new WrapperPlayServerBundle(),
                signBlock(site),
                signText(site, sheet),
                new WrapperPlayServerOpenSignEditor(site.position(), true),
                new WrapperPlayServerCloseWindow(0),
                originalBlock(site),
                new WrapperPlayServerBundle()), onFailure);
    }

    /**
     * Opens the editor and leaves it open until {@link #restore} removes the sign.
     *
     * @param onFailure called on the network thread if the packets could not be written
     */
    void sendHeld(Player player, ProbeSite site, ProbeSheet sheet,
                  Consumer<Throwable> onFailure) {
        send(player, List.of(
                signBlock(site),
                signText(site, sheet),
                new WrapperPlayServerOpenSignEditor(site.position(), true)), onFailure);
    }

    /**
     * Shows the real block again. Clients close a sign editor whose sign is gone, so this
     * also ends a held probe without closing any other screen.
     */
    void restore(Player player, ProbeSite site) {
        // The client has already dropped the chunk if the player changed world.
        if (player.isOnline() && player.getWorld().equals(site.block().getWorld())) {
            player.sendBlockChange(site.block().getLocation(), site.block().getBlockData());
        }
    }

    private static void send(Player player, List<PacketWrapper<?>> packets,
                             Consumer<Throwable> onFailure) {
        User user = PacketEvents.getAPI().getPlayerManager().getUser(player);
        if (user == null) {
            throw new IllegalStateException("the connection is not ready");
        }
        // Writing from the event loop keeps other packets from landing inside the bundle.
        ChannelHelper.runInEventLoop(user.getChannel(), () -> {
            try {
                packets.forEach(packet -> write(user.getChannel(), packet, onFailure));
                user.flushPackets();
            } catch (RuntimeException failure) {
                onFailure.accept(failure);
            }
        });
    }

    /**
     * Writes one packet the way {@link User#writePacket} does, but keeps the write's future.
     * Encoders report their errors only there.
     */
    private static void write(Object channel, PacketWrapper<?> packet,
                              Consumer<Throwable> onFailure) {
        if (!ChannelHelper.isOpen(channel)) {
            return;
        }
        Object[] buffers = PacketEvents.getAPI().getProtocolManager()
                .transformWrappers(packet, channel, true);
        for (Object buffer : buffers) {
            ((ChannelFuture) ChannelHelper.write(channel, buffer)).addListener(written -> {
                if (!written.isSuccess()) {
                    onFailure.accept(written.cause());
                }
            });
        }
    }

    private static PacketWrapper<?> signBlock(ProbeSite site) {
        WrappedBlockState sign =
                SpigotConversionUtil.fromBukkitBlockData(Material.OAK_SIGN.createBlockData());
        return new WrapperPlayServerBlockChange(site.position(), sign);
    }

    private static PacketWrapper<?> originalBlock(ProbeSite site) {
        return new WrapperPlayServerBlockChange(site.position(),
                SpigotConversionUtil.fromBukkitBlockData(site.block().getBlockData()));
    }

    private static PacketWrapper<?> signText(ProbeSite site, ProbeSheet sheet) {
        return new WrapperPlayServerBlockEntityData(
                site.position(), BlockEntityTypes.SIGN, encode(sheet));
    }

    /** Encodes a sheet in the sign block entity format used since Minecraft 1.21.5. */
    static NBTCompound encode(ProbeSheet sheet) {
        NBTList<NBTCompound> messages = new NBTList<>(NBTType.COMPOUND);
        for (List<ProbeSheet.Part> line : sheet.content()) {
            NBTCompound message = text("");
            if (!line.isEmpty()) {
                NBTList<NBTCompound> extra = new NBTList<>(NBTType.COMPOUND);
                line.forEach(part -> extra.addTag(encode(part)));
                message.setTag("extra", extra);
            }
            messages.addTag(message);
        }

        NBTCompound front = new NBTCompound();
        front.setTag("messages", messages);
        front.setTag("color", new NBTString("black"));
        front.setTag("has_glowing_text", new NBTByte((byte) 0));

        NBTCompound sign = new NBTCompound();
        sign.setTag("front_text", front);
        sign.setTag("is_waxed", new NBTByte((byte) 0));
        return sign;
    }

    private static NBTCompound encode(ProbeSheet.Part part) {
        return switch (part) {
            case ProbeSheet.Text text -> text(text.value());
            case ProbeSheet.Keybind keybind -> {
                NBTCompound tag = new NBTCompound();
                tag.setTag("keybind", new NBTString(keybind.key()));
                yield tag;
            }
            case ProbeSheet.Translation translation -> {
                NBTCompound tag = new NBTCompound();
                tag.setTag("translate", new NBTString(translation.key()));
                tag.setTag("fallback", new NBTString(translation.fallback()));
                yield tag;
            }
        };
    }

    private static NBTCompound text(String value) {
        NBTCompound tag = new NBTCompound();
        tag.setTag("text", new NBTString(value));
        return tag;
    }
}
