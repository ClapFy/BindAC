package dev.bindac.detect;

import dev.bindac.config.ModSignature;
import dev.bindac.config.Probe;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;

/** The signatures enabled in the {@code mods.yml} that ships with the plugin. */
final class ShippedSignatures {
    @SuppressWarnings("unchecked")
    static List<ModSignature> enabled() {
        try (InputStream file = ShippedSignatures.class.getResourceAsStream("/mods.yml")) {
            Map<String, Map<String, Map<String, Object>>> root = new Yaml().load(file);
            return root.get("mods").entrySet().stream()
                    .filter(mod -> (boolean) mod.getValue().get("enabled"))
                    .map(mod -> signature(mod.getKey(), mod.getValue()))
                    .toList();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    @SuppressWarnings("unchecked")
    private static ModSignature signature(String id, Map<String, Object> mod) {
        List<Probe> probes = ((List<Map<String, String>>) mod.get("probes")).stream()
                .map(probe -> new Probe(Probe.Type.parse(probe.get("type")), probe.get("key")))
                .toList();
        return new ModSignature(id, (String) mod.get("display-name"), (String) mod.get("category"),
                true, (boolean) mod.get("blocked"),
                ModSignature.Match.parse((String) mod.get("match")), probes, null);
    }

    private ShippedSignatures() {
    }
}
