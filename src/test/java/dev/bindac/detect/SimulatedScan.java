package dev.bindac.detect;

import dev.bindac.config.ModSignature;
import dev.bindac.config.PluginConfig;

import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Random;

/**
 * Runs a whole scan against a {@link SimulatedClient} on a virtual clock, with the same
 * timeouts as the plugin. Packets are delayed but stay in order, as they do over TCP.
 */
final class SimulatedScan {
    private static final PluginConfig.ScanTiming TIMING =
            new PluginConfig.ScanTiming(true, 40L, 0L, 3000L, 4L);

    private record Event(long at, long order, String[] reply, int timeoutOf) {
    }

    /**
     * @param reportedPing ping the server knows about
     * @param realPing     actual round trip, which can be far higher during a lag spike
     */
    static ScanOutcome run(List<ModSignature> signatures, SimulatedClient client,
                           int reportedPing, int realPing, long seed) {
        Random random = new Random(seed);
        ScanSession session = new ScanSession(signatures, random);
        PriorityQueue<Event> events = new PriorityQueue<>(
                Comparator.comparingLong(Event::at).thenComparingLong(Event::order));
        long now = 0;
        long order = 0;
        long lastArrival = 0;
        int signs = 0;
        ScanSession.Step step = ScanSession.Step.SEND;

        while (step != ScanSession.Step.DONE) {
            if (step == ScanSession.Step.SEND) {
                ProbeSheet sheet = session.nextSheet();
                signs++;
                boolean held = session.needsCompatibilityDelivery();
                for (String[] reply : client.answer(sheet, held)) {
                    long jitter = random.nextInt(realPing / 2 + 1);
                    lastArrival = Math.max(lastArrival, now + realPing + jitter);
                    events.add(new Event(lastArrival, order++, reply, 0));
                }
                long window = TIMING.replyWindowTicks(reportedPing) * 50L;
                events.add(new Event(now + window, order++, null, signs));
            }
            Event event = events.remove();
            now = event.at();
            if (event.reply() != null) {
                step = session.onReply(event.reply());
            } else {
                // The plugin cancels a sign's timeout when it moves on to another sign.
                step = event.timeoutOf() == signs ? session.onTimeout() : ScanSession.Step.WAIT;
            }
        }
        return session.outcome();
    }

    private SimulatedScan() {
    }
}
