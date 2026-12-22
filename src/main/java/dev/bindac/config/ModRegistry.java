package dev.bindac.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The signature registry loaded from {@code mods.yml}.
 *
 * <p>Adding a detectable mod requires no Java change: only keys verified against the
 * mod's current source or language assets should be enabled, since an invented key
 * yields a signature that can never match.
 */
public final class ModRegistry {
    private static final String FILE_NAME = "mods.yml";

    private final JavaPlugin plugin;

    private record Snapshot(List<ModSignature> all, List<ModSignature> enabled) {
    }

    /** Replaced wholesale on reload; readers get a consistent pair without locking. */
    private volatile Snapshot snapshot = new Snapshot(List.of(), List.of());

    public ModRegistry(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Reloads the registry from disk.
     *
     * <p>An invalid individual entry is skipped with a warning so one bad signature
     * cannot take the whole registry down.
     *
     * @throws IllegalStateException if the file has no {@code mods} section at all
     */
    public void load() {
        File file = new File(plugin.getDataFolder(), FILE_NAME);
        if (!file.exists()) {
            plugin.saveResource(FILE_NAME, false);
        }

        ConfigurationSection mods = YamlConfiguration.loadConfiguration(file)
                .getConfigurationSection("mods");
        if (mods == null) {
            throw new IllegalStateException(FILE_NAME + " does not contain a 'mods' section");
        }

        List<ModSignature> loaded = new ArrayList<>();
        for (String id : mods.getKeys(false)) {
            ConfigurationSection section = mods.getConfigurationSection(id);
            if (section == null) {
                continue;
            }
            try {
                loaded.add(readSignature(id, section));
            } catch (RuntimeException invalid) {
                plugin.getLogger().warning("Skipping invalid signature '" + id + "': " + invalid.getMessage());
            }
        }

        List<ModSignature> all = List.copyOf(loaded);
        Snapshot reloaded = new Snapshot(
                all, all.stream().filter(ModSignature::enabled).toList());
        snapshot = reloaded;
        plugin.getLogger().info("Loaded " + reloaded.all().size() + " mod signatures ("
                + reloaded.enabled().size() + " enabled)");
    }

    private ModSignature readSignature(String id, ConfigurationSection section) {
        ModSignature.Match match = ModSignature.Match.parse(section.getString("match", "any"));
        List<Probe> probes = readProbes(id, section);
        // Dropping a key from an all-of rule would make the rule easier to match.
        if (match == ModSignature.Match.ALL && probes.size() < section.getList("probes", List.of()).size()) {
            throw new IllegalArgumentException("match: all needs every probe to be valid");
        }

        // A signature with no probes can never match, so leaving it enabled would only
        // cost editor cycles on every scan.
        boolean enabled = section.getBoolean("enabled", false);
        if (enabled && probes.isEmpty()) {
            plugin.getLogger().warning("Disabling signature '" + id + "': it has no probes");
            enabled = false;
        }

        String actionValue = section.getString("on-detect");
        DetectionAction onDetect = DetectionAction.parse(actionValue, null);
        if (actionValue != null && !actionValue.isBlank() && onDetect == null) {
            throw new IllegalArgumentException("Unknown on-detect action: " + actionValue);
        }

        return new ModSignature(
                id,
                section.getString("display-name", id),
                section.getString("category", "utility"),
                enabled,
                section.getBoolean("blocked", false),
                match,
                probes,
                onDetect);
    }

    private List<Probe> readProbes(String id, ConfigurationSection section) {
        List<Probe> probes = new ArrayList<>();
        for (Map<?, ?> entry : section.getMapList("probes")) {
            Object type = entry.get("type");
            Object key = entry.get("key");
            if (type == null || key == null) {
                plugin.getLogger().warning("Ignoring a probe of '" + id + "' that is missing type or key");
                continue;
            }
            try {
                probes.add(new Probe(Probe.Type.parse(type.toString()), key.toString()));
            } catch (IllegalArgumentException invalid) {
                plugin.getLogger().warning("Ignoring an invalid probe of '" + id + "': " + invalid.getMessage());
            }
        }
        return probes;
    }

    /** Every entry in the file, including disabled ones. */
    public List<ModSignature> all() {
        return snapshot.all();
    }

    /** Only the entries scans actually probe. */
    public List<ModSignature> enabled() {
        return snapshot.enabled();
    }
}
