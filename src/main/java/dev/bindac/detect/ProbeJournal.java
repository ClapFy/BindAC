package dev.bindac.detect;

import dev.bindac.BindACPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Durable list of probe blocks that may need repair after an unclean shutdown. */
public final class ProbeJournal {
    private static final String FILE_NAME = "outstanding-probes.yml";

    private final BindACPlugin plugin;
    private final File file;
    private final YamlConfiguration yaml;
    private final ExecutorService writer;

    public ProbeJournal(BindACPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), FILE_NAME);
        this.yaml = YamlConfiguration.loadConfiguration(file);
        this.writer = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "BindAC-probe-journal");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Records intent asynchronously; completion occurs only after durable persistence. */
    CompletableFuture<Void> add(ScanSession session) {
        ScanSession.ProbeSite site = session.site();
        String path = "sites." + session.playerId();
        return CompletableFuture.runAsync(() -> {
            yaml.set(path + ".world", site.worldId().toString());
            yaml.set(path + ".x", site.position().getX());
            yaml.set(path + ".y", site.position().getY());
            yaml.set(path + ".z", site.position().getZ());
            yaml.set(path + ".restore-support", site.supportState().getType().isAir());
            save();
        }, writer);
    }

    /** Clears a restored entry without making the server thread wait for disk I/O. */
    void remove(ScanSession session) {
        writer.execute(() -> {
            yaml.set("sites." + session.playerId(), null);
            try {
                save();
            } catch (RuntimeException failure) {
                // A stale record is safe: reconciliation only changes exact probe materials.
                plugin.getLogger().warning("Could not clear the restored probe journal entry: "
                        + failure.getMessage());
            }
        });
    }

    /** Repairs exact probe materials left by a prior process and retains unavailable worlds. */
    public void reconcile() {
        ConfigurationSection sites = yaml.getConfigurationSection("sites");
        if (sites == null) {
            return;
        }
        for (String key : sites.getKeys(false)) {
            String path = "sites." + key;
            UUID worldId;
            try {
                worldId = UUID.fromString(yaml.getString(path + ".world", ""));
            } catch (IllegalArgumentException invalid) {
                plugin.getLogger().warning("Discarding invalid probe journal entry " + key);
                yaml.set(path, null);
                continue;
            }
            World world = Bukkit.getWorld(worldId);
            if (world == null) {
                plugin.getLogger().warning("Cannot reconcile probe " + key + ": world "
                        + worldId + " is not loaded; keeping the journal entry");
                continue;
            }
            int x = yaml.getInt(path + ".x");
            int y = yaml.getInt(path + ".y");
            int z = yaml.getInt(path + ".z");
            Block sign = world.getBlockAt(x, y, z);
            if (sign.getType() == Material.OAK_SIGN) {
                sign.setType(Material.AIR, false);
            }
            if (yaml.getBoolean(path + ".restore-support")) {
                Block support = world.getBlockAt(x, y - 1, z);
                if (support.getType() == Material.BARRIER) {
                    support.setType(Material.AIR, false);
                }
            }
            yaml.set(path, null);
        }
        try {
            save();
        } catch (RuntimeException failure) {
            // Repairs already ran. Stale records only re-check exact probe materials.
            plugin.getLogger().warning("Could not rewrite the probe journal after reconciliation: "
                    + failure.getMessage());
        }
    }

    /** Flushes queued updates during plugin shutdown. */
    public void shutdown() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(2, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("Probe journal did not finish flushing before shutdown");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void save() {
        plugin.getDataFolder().mkdirs();
        File temporary = new File(plugin.getDataFolder(), FILE_NAME + ".tmp");
        try {
            yaml.save(temporary);
            try {
                Files.move(temporary.toPath(), file.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException failure) {
            throw new IllegalStateException("could not save " + FILE_NAME, failure);
        }
    }
}
