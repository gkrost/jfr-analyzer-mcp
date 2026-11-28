package id.mahaat.jfranalyzer.query;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JfrQueryServiceTest {

    private static final String FIXTURE = "src/test/resources/hotspot-pid-70613-2025_12_25_17_28_40.jfr";
    private static final String OTHER_FIXTURE = "src/test/resources/hotspot-pid-70613-2025_12_25_17_37_20.jfr";

    private final JfrQueryService service = new JfrQueryService();

    @Test
    void eventTypesMatchCountsAndSecondCallReusesTheRecording() {
        String first = service.eventTypes(FIXTURE);
        String second = service.eventTypes(FIXTURE);
        assertEquals(first, second);
        Map<String, Long> counts = parseEventTypes(first);
        assertFalse(counts.isEmpty(), first);
        boolean jdkType = false;
        for (String typeId : counts.keySet()) {
            if (typeId.startsWith("jdk.")) {
                jdkType = true;
                break;
            }
        }
        assertTrue(jdkType, first);

        Map<String, Long> other = parseEventTypes(service.eventTypes(OTHER_FIXTURE));
        assertFalse(other.isEmpty());
    }

    @Test
    void changedMtimeIsADifferentCacheKey() {
        RecordingCache<String> cache = new RecordingCache<>();
        RecordingCache.Key current = cache.keyFor(Path.of(FIXTURE));
        RecordingCache.Key shifted = RecordingCache.key(
                current.canonicalPath(), current.lastModifiedMillis() + 1L, current.size());
        assertNotEquals(current, shifted);
    }

    @Test
    void eventsHonorLimit() {
        String type = busiestType(parseEventTypes(service.eventTypes(FIXTURE)));
        String body = service.events(FIXTURE, type, null, null, Integer.valueOf(2), null);
        List<String> lines = nonBlankLines(body);
        assertTrue(lines.size() <= 2, body);
        long available = parseEventTypes(service.eventTypes(FIXTURE)).get(type).longValue();
        if (available >= 2L) {
            assertEquals(2, lines.size(), body);
        } else {
            assertEquals(available, lines.size(), body);
        }
        for (String line : lines) {
            assertTrue(line.length() <= 500, line);
            int split = line.indexOf(' ');
            String stamp = split < 0 ? line : line.substring(0, split);
            Long.parseLong(stamp);
        }
    }

    @Test
    void aggregateByThreadReturnsRows() {
        String type = preferredType(parseEventTypes(service.eventTypes(FIXTURE)));
        String body = service.aggregate(FIXTURE, type, "thread", null, null, null, null, null, null);
        List<String> lines = nonBlankLines(body);
        assertFalse(lines.isEmpty(), body);
        assertTrue(lines.get(0).startsWith("count"), body);
        assertTrue(lines.size() >= 2, body);
    }

    @Test
    void timeseriesCountsMatchEventTotal() {
        Map<String, Long> counts = parseEventTypes(service.eventTypes(FIXTURE));
        String type = preferredType(counts);
        String body = service.timeseries(FIXTURE, type, null, null, null, null);
        long bucketSum = 0L;
        for (String line : nonBlankLines(body)) {
            String[] parts = line.split("\t");
            assertTrue(parts.length >= 2, line);
            Long.parseLong(parts[0]);
            bucketSum += Long.parseLong(parts[1]);
        }
        assertEquals(counts.get(type).longValue(), bucketSum, body);
    }

    @Test
    void offsetPastTheRecordingReturnsNoEvents() {
        String body = service.events(FIXTURE, "jdk.ExecutionSample", null, null, Integer.valueOf(5), null, null,
                "+10000d", null);
        assertTrue(nonBlankLines(body).isEmpty(), body);
    }

    @Test
    void framesAllReturnsRowsAndUnknownFramesFails() {
        String body = service.aggregate(FIXTURE, "jdk.ExecutionSample", "stack", null, null, null, Integer.valueOf(3),
                null, null, null, null, null, "all", null, null);
        List<String> lines = nonBlankLines(body);
        assertFalse(lines.isEmpty(), body);
        assertTrue(lines.get(0).startsWith("count"), body);
        JfrQueryService.QueryException exception = assertThrows(JfrQueryService.QueryException.class,
                () -> service.aggregate(FIXTURE, "jdk.ExecutionSample", "stack", null, null, null, null, null, null,
                        null, null, null, "nope", null, null));
        assertTrue(exception.getMessage().contains("frames"), exception.getMessage());
    }

    @Test
    void packageGroupingIsInclusiveAndBoundsItsDepth() {
        String stack = service.aggregate(FIXTURE, "jdk.ExecutionSample", "stack", null, null, Integer.valueOf(64),
                Integer.valueOf(100), null, null, null, null, null, "all", null, null);
        String packages = service.aggregate(FIXTURE, "jdk.ExecutionSample", "package", null, null, Integer.valueOf(2),
                Integer.valueOf(100), null, null, null, null, null, "all", null, null);
        List<String> rows = nonBlankLines(packages);
        assertTrue(rows.size() >= 2, packages);
        long top = Long.parseLong(rows.get(1).split("\t")[0]);
        // inclusive: one package (java.lang under every thread's run frame) is in nearly every stack, more than any one stack
        assertTrue(top > Long.parseLong(nonBlankLines(stack).get(1).split("\t")[0]), packages + "\n" + stack);
        assertTrue(rows.get(1).split("\t")[1].split("\\.").length <= 2, packages);
        JfrQueryService.QueryException exception = assertThrows(JfrQueryService.QueryException.class,
                () -> service.aggregate(FIXTURE, "jdk.ExecutionSample", "package", null, null, Integer.valueOf(9),
                        null, null, null, null, null, null, "all", null, null));
        assertTrue(exception.getMessage().contains("depth"), exception.getMessage());
    }

    @Test
    void unknownTypeThrows() {
        JfrQueryService.QueryException exception = assertThrows(JfrQueryService.QueryException.class,
                () -> service.events(FIXTURE, "not.a.RealEventType", null, null, null, null));
        assertTrue(exception.getMessage().contains("Unknown event type:"), exception.getMessage());
    }

    @Test
    void missingFileThrows() {
        JfrQueryService.QueryException exception = assertThrows(JfrQueryService.QueryException.class,
                () -> service.eventTypes("src/test/resources/missing-recording.jfr"));
        assertTrue(exception.getMessage().contains("does not exist"), exception.getMessage());
    }

    private static Map<String, Long> parseEventTypes(String text) {
        List<String> lines = nonBlankLines(text);
        assertFalse(lines.isEmpty(), text);
        boolean sawStart = false;
        boolean sawEnd = false;
        boolean sawDuration = false;
        int eventsIndex = -1;
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index);
            if (line.startsWith("start\t")) {
                sawStart = true;
            } else if (line.startsWith("end\t")) {
                sawEnd = true;
            } else if (line.startsWith("duration\t")) {
                sawDuration = true;
            } else if (eventsIndex < 0 && line.startsWith("events\t")) {
                eventsIndex = index;
            }
        }
        assertTrue(sawStart && sawEnd && sawDuration, text);
        assertTrue(eventsIndex >= 0, text);
        long total = Long.parseLong(lines.get(eventsIndex).substring("events\t".length()).trim());
        Map<String, Long> counts = new LinkedHashMap<>();
        long sum = 0L;
        long previousCount = Long.MAX_VALUE;
        String previousType = "";
        for (int index = eventsIndex + 1; index < lines.size(); index++) {
            String[] parts = lines.get(index).split("\t", 2);
            assertEquals(2, parts.length, lines.get(index));
            long count = Long.parseLong(parts[0]);
            String typeId = parts[1];
            assertTrue(count < previousCount || (count == previousCount && typeId.compareTo(previousType) >= 0), text);
            counts.put(typeId, Long.valueOf(count));
            sum += count;
            previousCount = count;
            previousType = typeId;
        }
        assertEquals(total, sum, text);
        return counts;
    }

    private static String preferredType(Map<String, Long> counts) {
        if (counts.containsKey("jdk.ExecutionSample") && counts.get("jdk.ExecutionSample").longValue() > 0L) {
            return "jdk.ExecutionSample";
        }
        return busiestType(counts);
    }

    private static String busiestType(Map<String, Long> counts) {
        String chosen = null;
        long highest = Long.MIN_VALUE;
        for (Map.Entry<String, Long> entry : counts.entrySet()) {
            if (chosen == null || entry.getValue().longValue() > highest) {
                chosen = entry.getKey();
                highest = entry.getValue().longValue();
            }
        }
        assertTrue(chosen != null && highest > 0L);
        return chosen;
    }

    private static List<String> nonBlankLines(String text) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return lines;
        }
        for (String line : text.split("\\R")) {
            if (!line.isBlank()) {
                lines.add(line);
            }
        }
        return lines;
    }
}
