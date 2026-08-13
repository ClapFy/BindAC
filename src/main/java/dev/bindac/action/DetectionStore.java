package dev.bindac.action;

import dev.bindac.config.PluginConfig;
import dev.bindac.result.ScanResult;

import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The most recent scan result per player.
 *
 * <p>In-memory only: results do not survive a restart. The name index lets staff look
 * up a player who has since disconnected.
 *
 * <p>Access is synchronized rather than concurrent: eviction has to update two maps as
 * one unit, and writes only happen once per finished scan.
 */
public final class DetectionStore {
    private final Map<UUID, ScanResult> byId = new LinkedHashMap<>();
    private final Map<String, UUID> idsByName = new LinkedHashMap<>();

    public synchronized void put(ScanResult result, PluginConfig.Reporting config) {
        ScanResult previous = byId.get(result.playerId());
        if (previous != null && !previous.playerName().equalsIgnoreCase(result.playerName())) {
            idsByName.remove(normalize(previous.playerName()));
        }

        // Removed before reinsertion so insertion order tracks recency. LinkedHashMap
        // keeps the original position on a plain overwrite, which would make both the
        // size eviction and the early exit in expire() read the wrong entry as oldest.
        byId.remove(result.playerId());
        byId.put(result.playerId(), result);
        idsByName.put(normalize(result.playerName()), result.playerId());
        evict(config);
    }

    public synchronized Optional<ScanResult> find(UUID playerId, PluginConfig.Reporting config) {
        expire(config);
        return Optional.ofNullable(byId.get(playerId));
    }

    public synchronized Optional<ScanResult> find(String playerName, PluginConfig.Reporting config) {
        expire(config);
        return Optional.ofNullable(idsByName.get(normalize(playerName))).map(byId::get);
    }

    private void evict(PluginConfig.Reporting config) {
        expire(config);
        Iterator<Map.Entry<UUID, ScanResult>> oldest = byId.entrySet().iterator();
        while (byId.size() > config.maxStoredResults() && oldest.hasNext()) {
            Map.Entry<UUID, ScanResult> entry = oldest.next();
            oldest.remove();
            forgetName(entry.getValue(), entry.getKey());
        }
    }

    private void expire(PluginConfig.Reporting config) {
        Instant cutoff = Instant.now().minus(Duration.ofMinutes(config.resultRetentionMinutes()));
        Iterator<Map.Entry<UUID, ScanResult>> entries = byId.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry<UUID, ScanResult> entry = entries.next();
            if (!entry.getValue().timestamp().isBefore(cutoff)) {
                return;
            }
            entries.remove();
            forgetName(entry.getValue(), entry.getKey());
        }
    }

    private void forgetName(ScanResult result, UUID playerId) {
        idsByName.remove(normalize(result.playerName()), playerId);
    }

    private static String normalize(String playerName) {
        return playerName.toLowerCase(Locale.ROOT);
    }
}
