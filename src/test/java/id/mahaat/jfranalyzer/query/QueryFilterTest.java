package id.mahaat.jfranalyzer.query;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** where, groupBy=all, millisecond time spans and per-bucket statistics, on a real recording. */
class QueryFilterTest {

    private static final String FIXTURE = "src/test/resources/hotspot-pid-70613-2025_12_25_17_28_40.jfr";

    private static final String TYPE = "jdk.JavaMonitorWait";

    private final JfrQueryService service = new JfrQueryService();

    private long eventCount() {
        for (String line : service.eventTypes(FIXTURE).split("\\R")) {
            String[] parts = line.split("\t");
            if (parts.length == 2 && parts[1].equals(TYPE)) {
                return Long.parseLong(parts[0]);
            }
        }
        return 0L;
    }

    private static List<String> lines(String body) {
        return Arrays.stream(body.split("\\R")).filter(line -> !line.isBlank()).toList();
    }

    @Test
    void groupByAllCountsEveryEvent() {
        long total = eventCount();
        assumeTrue(total > 0, "the fixture has no " + TYPE);
        List<String> rows = lines(service.aggregate(FIXTURE, TYPE, "all", null, null, null, null, null, null));
        assertEquals(2, rows.size(), rows.toString());
        assertEquals("count\tkey", rows.get(0));
        assertEquals(total + "\tall", rows.get(1));
    }

    @Test
    void whereNarrowsBeforeTheCount() {
        long total = eventCount();
        assumeTrue(total > 0, "the fixture has no " + TYPE);
        String everything = service.aggregate(FIXTURE, TYPE, "all", null, null, null, null, null, null, null, null, null,
                null, null, null, "duration>=0ms");
        assertEquals(total + "\tall", lines(everything).get(1));
        String nothing = service.aggregate(FIXTURE, TYPE, "all", null, null, null, null, null, null, null, null, null,
                null, null, null, "duration>1h");
        assertEquals(1, lines(nothing).size(), nothing);
        String rangeAndNot = service.aggregate(FIXTURE, TYPE, "all", null, null, null, null, null, null, null, null, null,
                null, null, null, "duration>=0ms and not (duration>=0ms)");
        assertEquals(1, lines(rangeAndNot).size(), rangeAndNot);
    }

    @Test
    void timeSpanWeightsAreInMillisecondsAndSaySo() {
        assumeTrue(eventCount() > 0, "the fixture has no " + TYPE);
        String body = service.aggregate(FIXTURE, TYPE, "all", null, "duration", null, null, null, null);
        assertEquals("count\tsum[ms]\tmax[ms]\tp50[ms]\tp90[ms]\tp99[ms]\tkey", lines(body).get(0));
        double max = Double.parseDouble(lines(body).get(1).split("\t")[2]);
        // a garbage collection that took more than an hour would be a bug in the conversion, not a slow recording
        assertTrue(max >= 0.0d && max < 3_600_000.0d, body);
    }

    @Test
    void eventsPrintTimeSpansInMillisecondsNotTicks() {
        assumeTrue(eventCount() > 0, "the fixture has no " + TYPE);
        String body = service.events(FIXTURE, TYPE, null, null, Integer.valueOf(3), null);
        assertFalse(body.contains("ticks"), body);
        assertTrue(body.matches("(?s).*duration=[0-9.]+ms.*"), body);
    }

    @Test
    void eventsAcceptWhere() {
        assumeTrue(eventCount() > 0, "the fixture has no " + TYPE);
        String none = service.events(FIXTURE, TYPE, null, null, null, null, null, null, null, "duration>1h");
        assertTrue(none.isBlank(), none);
        String all = service.events(FIXTURE, TYPE, null, null, Integer.valueOf(200), null, null, null, null, "duration>=0ms");
        assertFalse(all.isBlank());
    }

    @Test
    void timeseriesWithAFieldHasTheStatisticsColumns() {
        assumeTrue(eventCount() > 0, "the fixture has no " + TYPE);
        String body = service.timeseries(FIXTURE, TYPE, Integer.valueOf(3600), "duration", null, null, null, null, null, null);
        for (String row : lines(body)) {
            assertEquals(7, row.split("\t").length, row);
        }
        String plain = service.timeseries(FIXTURE, TYPE, Integer.valueOf(3600), null, null, null, null, null, null, null);
        for (String row : lines(plain)) {
            assertEquals(2, row.split("\t").length, row);
        }
    }

    @Test
    void threadIsAnAliasOfTheEventThreadAndTextMatchesByRegularExpression() {
        String samples = "jdk.ExecutionSample";
        String all = service.aggregate(FIXTURE, samples, "all", null, null, null, null, null, null);
        long total = Long.parseLong(lines(all).get(1).split("	")[0]);
        assertTrue(total > 0, all);
        String anyThread = service.aggregate(FIXTURE, samples, "all", null, null, null, null, null, null, null, null, null,
                null, null, null, "thread~.");
        assertEquals(total, Long.parseLong(lines(anyThread).get(1).split("	")[0]), anyThread);
        String nobody = service.aggregate(FIXTURE, samples, "all", null, null, null, null, null, null, null, null, null,
                null, null, null, "thread=\"no such thread\"");
        assertEquals(1, lines(nobody).size(), nobody);
        String notNobody = service.aggregate(FIXTURE, samples, "all", null, null, null, null, null, null, null, null, null,
                null, null, null, "thread!=\"no such thread\"");
        assertEquals(total, Long.parseLong(lines(notNobody).get(1).split("	")[0]), notNobody);
    }

    @Test
    void anUnknownFieldInWhereListsTheFields() {
        assumeTrue(eventCount() > 0, "the fixture has no " + TYPE);
        JfrQueryService.QueryException error = assertThrows(JfrQueryService.QueryException.class, () ->
                service.aggregate(FIXTURE, TYPE, "all", null, null, null, null, null, null, null, null, null, null, null, null,
                        "nofield>1"));
        assertTrue(error.getMessage().contains("nofield") && error.getMessage().contains("duration"), error.getMessage());
    }

    @Test
    void aSensitiveFieldCannotBeUsedAsAFilterWithoutOptingIn() {
        String types = service.eventTypes(FIXTURE);
        assumeTrue(types.contains("jdk.InitialEnvironmentVariable"), "the fixture has no environment events");
        JfrQueryService.QueryException error = assertThrows(JfrQueryService.QueryException.class, () ->
                service.events(FIXTURE, "jdk.InitialEnvironmentVariable", null, null, null, null, null, null, null, "value~secret"));
        assertTrue(error.getMessage().contains("sensitive"), error.getMessage());
    }

    private long countAll(String type, String where) {
        String body = service.aggregate(FIXTURE, type, "all", null, null, null, null, null, null, null, null, null, null, null,
                null, where);
        List<String> rows = lines(body);
        return rows.size() < 2 ? 0L : Long.parseLong(rows.get(1).split("\t")[0]);
    }

    @Test
    void threadGroupsCarryTheThreadId() {
        String body = service.aggregate(FIXTURE, "jdk.ExecutionSample", "thread", null, null, null, null, null, null);
        List<String> rows = lines(body);
        assertTrue(rows.size() > 1, body);
        for (String row : rows.subList(1, rows.size())) {
            String key = row.split("\t")[1];
            assertTrue(key.matches(".+#\\d+"), key);
        }
    }

    @Test
    void inEventsJoinsAcrossEventTypesByThread() {
        String samples = "jdk.ExecutionSample";
        long all = countAll(samples, null);
        long direct = countAll(samples, "thread~\"executor-thread-1\"");
        assertTrue(direct > 0 && direct < all, direct + " of " + all);
        // the same threads, found through another event type that those threads also have
        String viaCpuLoad = "thread in events(jdk.ThreadCPULoad, thread~\"executor-thread-1\")";
        assertEquals(direct, countAll(samples, viaCpuLoad));
        assertEquals(direct, countAll(samples, "thread in events(" + samples + ", thread~\"executor-thread-1\")"));
        assertEquals(all - direct, countAll(samples, "not " + viaCpuLoad));
        // the condition narrows the other side: none of its events, and the join composes with the filters around it
        assertEquals(0L, countAll(samples, "thread in events(jdk.ThreadCPULoad, user<0)"));
        assertEquals(direct, countAll(samples, viaCpuLoad + " and thread~."));
        assertEquals(0L, countAll(samples, viaCpuLoad + " and thread=\"no such thread\""));
        // and from the other side
        assertTrue(countAll("jdk.ThreadCPULoad", "thread in events(" + samples + ")") > 0);
    }

    @Test
    void inEventsAnUnknownTypeOrFieldIsAQueryError() {
        assertThrows(JfrQueryService.QueryException.class, () -> countAll("jdk.ExecutionSample", "thread in events(no.such.Type)"));
        assertThrows(JfrQueryService.QueryException.class, () -> countAll("jdk.ExecutionSample", "nofield in events(" + TYPE + ")"));
        assertThrows(JfrQueryService.QueryException.class, () -> countAll("jdk.ExecutionSample", "thread in events(" + TYPE + ", nofield>1)"));
    }

    @Test
    void groupByAllIsListedInTheGroupByError() {
        JfrQueryService.QueryException error = assertThrows(JfrQueryService.QueryException.class, () ->
                service.aggregate(FIXTURE, TYPE, "nope", null, null, null, null, null, null));
        assertTrue(error.getMessage().contains("all"), error.getMessage());
    }
}
