import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;

/**
 * Ground truth for bench/holdout.json, scenarios H01 to H04, computed with the JDK's own parser
 * (jdk.jfr.consumer), independent of every tool under test. Prints numbers only.
 *
 * Usage: java bench/holdout-truth/GroundTruth.java <the role "mo-final" recording>
 */
public class GroundTruth {

    static final String HOLD = "org.krost.unidrive.StateDatabaseHold";

    public static void main(String[] args) throws Exception {
        List<Double> reads = new ArrayList<>();
        Map<Long, List<Double>> readsPerHour = new TreeMap<>();
        Map<String, Integer> writersOver50 = new TreeMap<>();
        Set<String> holdThreads = new TreeSet<>();
        Map<String, Integer> slowReadsPerThread = new TreeMap<>();
        Map<Long, String> nameOfId = new TreeMap<>();
        Set<Long> holdThreadIds = new TreeSet<>();
        Map<Long, Integer> slowReadsPerId = new TreeMap<>();
        try (RecordingFile file = new RecordingFile(Path.of(args[0]))) {
            while (file.hasMoreEvents()) {
                RecordedEvent event = file.readEvent();
                String type = event.getEventType().getName();
                if (type.equals("jdk.SocketRead")) {
                    double ms = event.getDuration().toNanos() / 1e6;
                    reads.add(ms);
                    readsPerHour.computeIfAbsent(event.getStartTime().getEpochSecond() / 3600, k -> new ArrayList<>()).add(ms);
                    if (ms > 1000) {
                        slowReadsPerThread.merge(thread(event), 1, Integer::sum);
                        slowReadsPerId.merge(id(event), 1, Integer::sum);
                        nameOfId.put(id(event), thread(event));
                    }
                } else if (type.equals(HOLD)) {
                    double heldMs = event.getLong("heldNanos") / 1e6;
                    if (!event.getBoolean("reader") && heldMs > 50) {
                        writersOver50.merge(event.getString("method"), 1, Integer::sum);
                    }
                    if (heldMs > 200) {
                        holdThreads.add(thread(event));
                        holdThreadIds.add(id(event));
                    }
                }
            }
        }
        // H01
        System.out.println("H01 socket reads > 100 ms: " + reads.stream().filter(v -> v > 100).count() + " of " + reads.size());
        // H02
        for (Map.Entry<Long, List<Double>> hour : readsPerHour.entrySet()) {
            List<Double> values = hour.getValue();
            Collections.sort(values);
            System.out.printf("H02 %s n=%d p99=%.1f ms%n", Instant.ofEpochSecond(hour.getKey() * 3600), values.size(),
                    values.get((int) Math.ceil(0.99 * values.size()) - 1));
        }
        // H03
        System.out.println("H03 writer holds > 50 ms by method: " + writersOver50);
        // H04
        int total = 0;
        for (String thread : holdThreads) {
            int slow = slowReadsPerThread.getOrDefault(thread, 0);
            total += slow;
            System.out.println("H04 " + thread + " socket reads > 1 s: " + slow);
        }
        System.out.println("H04 total on the threads with a hold > 200 ms: " + total);
        // by thread id: a name is a label of a chunk, the id is the thread (issue #24)
        int totalById = 0;
        for (Long id : holdThreadIds) {
            int slow = slowReadsPerId.getOrDefault(id, 0);
            totalById += slow;
            System.out.println("H04 by id " + id + " (" + nameOfId.getOrDefault(id, "-") + " in the JDK parser) socket reads > 1 s: " + slow);
        }
        System.out.println("H04 total by thread id: " + totalById + " on " + holdThreadIds.size() + " threads with a hold > 200 ms");
    }

    static long id(RecordedEvent event) {
        return event.getThread() == null ? -1 : event.getThread().getJavaThreadId();
    }

    static String thread(RecordedEvent event) {
        return event.getThread() == null ? "?" : event.getThread().getJavaName();
    }
}
