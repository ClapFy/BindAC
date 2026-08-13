package dev.bindac.action;

import dev.bindac.config.PluginConfig;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

/** Asynchronously writes detection records without blocking the server thread. */
final class DetectionLog {
    private static final int QUEUE_CAPACITY = 4096;
    private static final long DROP_REPORT_INTERVAL_MILLIS = 60_000L;
    private static final long SHUTDOWN_TIMEOUT_MILLIS = 2_000L;
    private static final LogEntry STOP = new LogEntry(null, null);

    private final JavaPlugin plugin;
    private final BlockingQueue<LogEntry> pending = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private final AtomicLong dropped = new AtomicLong();

    private volatile Path destination;
    private volatile long lastDropReport;
    private volatile Thread writer;

    DetectionLog(JavaPlugin plugin, PluginConfig.Reporting config) {
        this.plugin = plugin;
        configure(config);
    }

    /** Resolves reporting changes once during startup or reload. */
    void configure(PluginConfig.Reporting config) {
        destination = config.logToFile() ? resolveLogFile(config.logFile()) : null;
    }

    /** Queues a line for the destination active at the time of the detection. */
    void append(String line) {
        Path file = destination;
        if (file == null) {
            return;
        }
        ensureWriter();
        if (!pending.offer(new LogEntry(
                file, Instant.now() + " " + line + System.lineSeparator()))) {
            reportDrops(dropped.incrementAndGet());
        }
    }

    private Path resolveLogFile(String configuredName) {
        if (configuredName == null || configuredName.isBlank()) {
            plugin.getLogger().warning("Detection log file name is blank; file logging is disabled");
            return null;
        }

        try {
            Path relative = Path.of(configuredName.trim());
            if (relative.isAbsolute() || relative.getNameCount() != 1
                    || ".".equals(relative.toString()) || "..".equals(relative.toString())) {
                plugin.getLogger().warning(
                        "Detection log must be a file name inside the BindAC data folder: "
                                + configuredName);
                return null;
            }

            Path dataFolder = plugin.getDataFolder().toPath();
            Files.createDirectories(dataFolder);
            Path file = dataFolder.toRealPath().resolve(relative);
            if (Files.isSymbolicLink(file)) {
                plugin.getLogger().warning(
                        "Refusing to write the detection log through a symbolic link: "
                                + configuredName);
                return null;
            }
            return file;
        } catch (InvalidPathException | IOException failure) {
            plugin.getLogger().warning("Could not resolve the detection log path: "
                    + failure.getMessage());
            return null;
        }
    }

    private synchronized void ensureWriter() {
        if (writer != null && writer.isAlive()) {
            return;
        }
        Thread thread = new Thread(this::drainForever, "BindAC-detection-log");
        thread.setDaemon(true);
        writer = thread;
        thread.start();
    }

    /** Batches records by destination while preserving their order within each file. */
    private void drainForever() {
        List<LogEntry> batch = new ArrayList<>();
        while (true) {
            try {
                LogEntry first = pending.take();
                if (first == STOP) {
                    return;
                }
                batch.add(first);
                pending.drainTo(batch);

                boolean stopping = batch.remove(STOP);
                writeBatch(batch);
                batch.clear();
                if (stopping) {
                    return;
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void writeBatch(List<LogEntry> entries) {
        Map<Path, StringBuilder> grouped = new LinkedHashMap<>();
        for (LogEntry entry : entries) {
            grouped.computeIfAbsent(entry.destination(), ignored -> new StringBuilder())
                    .append(entry.text());
        }

        grouped.forEach((file, content) -> {
            try {
                Files.writeString(file, content, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND,
                        LinkOption.NOFOLLOW_LINKS);
            } catch (IOException | UncheckedIOException | UnsupportedOperationException failure) {
                plugin.getLogger().warning(
                        "Could not append to the detection log: " + failure.getMessage());
            }
        });
    }

    private void reportDrops(long total) {
        long now = System.currentTimeMillis();
        if (now - lastDropReport < DROP_REPORT_INTERVAL_MILLIS) {
            return;
        }
        lastDropReport = now;
        plugin.getLogger().warning("Detection log queue is full; " + total
                + " record(s) dropped so far. The disk may not be keeping up.");
    }

    /** Flushes queued records and stops the writer during plugin shutdown. */
    void shutdown() {
        Thread thread = writer;
        if (thread == null || !thread.isAlive()) {
            return;
        }
        if (!pending.offer(STOP)) {
            thread.interrupt();
        }
        try {
            thread.join(SHUTDOWN_TIMEOUT_MILLIS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        int remaining = pending.size();
        if (remaining > 0) {
            plugin.getLogger().warning(
                    "Shut down with " + remaining + " unwritten detection log record(s).");
        }
    }

    private record LogEntry(Path destination, String text) {
    }
}
