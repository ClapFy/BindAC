package dev.bindac.detect;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.util.Vector3i;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.function.Predicate;

/**
 * Chooses the block a probe sign may temporarily occupy and captures what was there.
 *
 * <p>The site must be air: the sign replaces the block for a few ticks, and only an
 * empty one can be swapped back without destroying anything.
 */
final class ProbeSiteBuilder {
    /** Vertical offsets searched above the player when the configured spot is occupied. */
    private static final int FALLBACK_MIN_OFFSET = 3;
    private static final int FALLBACK_MAX_OFFSET = 7;

    private ProbeSiteBuilder() {
    }

    /**
     * Captures a usable probe site near the player, or {@code null} if no free air block
     * was found or the original block could not be encoded for the client.
     *
     * <p>{@code reserved} reports whether a candidate is already claimed by another
     * running scan, so two players standing in the same place do not fight over one
     * block. It is consulted while searching rather than afterwards, letting the search
     * fall through to the next candidate instead of failing outright.
     */
    static ScanSession.ProbeSite create(Player player, String configuredY,
                                        Predicate<ScanSession.SiteKey> reserved) {
        UUID worldId = player.getWorld().getUID();
        Location location = findAir(player, configuredY, worldId, reserved);
        if (location == null) {
            return null;
        }

        BlockState originalState = location.getBlock().getState();
        WrappedBlockState clientState =
                WrappedBlockState.getByString(originalState.getBlockData().getAsString());
        if (clientState == null) {
            return null;
        }

        BlockState supportState = location.clone().subtract(0, 1, 0).getBlock().getState();
        Vector3i position = new Vector3i(location.getBlockX(), location.getBlockY(), location.getBlockZ());
        return new ScanSession.ProbeSite(worldId, position, clientState, originalState, supportState);
    }

    private static Location findAir(Player player, String configuredY, UUID worldId,
                                    Predicate<ScanSession.SiteKey> reserved) {
        Location configured = configuredLocation(player, configuredY);
        if (isUsable(configured, worldId, reserved)) {
            return configured;
        }

        // The configured spot is taken; look for headroom above the player instead.
        World world = player.getWorld();
        Location base = player.getLocation().getBlock().getLocation();
        for (int offset = FALLBACK_MIN_OFFSET; offset <= FALLBACK_MAX_OFFSET; offset++) {
            Location candidate = base.clone().add(0, offset, 0);
            if (candidate.getBlockY() < world.getMaxHeight() && isUsable(candidate, worldId, reserved)) {
                return candidate;
            }
        }
        return null;
    }

    /** A candidate is usable when it is air and no other scan has claimed it. */
    private static boolean isUsable(Location candidate, UUID worldId,
                                    Predicate<ScanSession.SiteKey> reserved) {
        World world = candidate.getWorld();
        if (world == null || candidate.getBlockY() <= world.getMinHeight()
                || candidate.getBlockY() >= world.getMaxHeight()
                || !candidate.getBlock().getType().isAir()) {
            return false;
        }
        Vector3i position = new Vector3i(
                candidate.getBlockX(), candidate.getBlockY(), candidate.getBlockZ());
        return !reserved.test(new ScanSession.SiteKey(worldId, position));
    }

    /**
     * Resolves {@code fake-sign-y}: the keywords {@code under-player} and
     * {@code world-min}, or an explicit Y clamped into the world's build range.
     */
    private static Location configuredLocation(Player player, String configuredY) {
        World world = player.getWorld();
        Location location = player.getLocation().getBlock().getLocation();
        String setting = configuredY == null ? "" : configuredY.trim();

        int y;
        if ("under-player".equalsIgnoreCase(setting)) {
            y = location.getBlockY() - 2;
        } else if ("world-min".equalsIgnoreCase(setting)) {
            y = world.getMinHeight() + 1;
        } else {
            try {
                y = Integer.parseInt(setting);
            } catch (NumberFormatException notANumber) {
                y = world.getMinHeight() + 1;
            }
        }

        y = clampToSupportableY(y, world.getMinHeight(), world.getMaxHeight());
        location.setY(y);
        return location;
    }

    /** Keeps one block of build height below the standing sign for its support. */
    static int clampToSupportableY(int requestedY, int minHeight, int maxHeight) {
        return Math.max(minHeight + 1, Math.min(maxHeight - 1, requestedY));
    }
}
