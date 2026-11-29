package id.mahaat.jfranalyzer.query;

import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import org.openjdk.jmc.common.item.IItem;
import org.openjdk.jmc.common.unit.UnitLookup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The where filter on stub values: no recording needed. */
class WhereTest {

    private static Predicate<IItem> compile(String where, Map<String, Object> fields) {
        Function<String, Where.Access> resolve = name -> fields.containsKey(name)
                ? new Where.Access(name, item -> fields.get(name)) : null;
        return Where.parse(where).bind(resolve, String::valueOf, null);
    }

    private static boolean test(String where, Map<String, Object> fields) {
        return compile(where, fields).test(null);
    }

    @Test
    void noWhereMeansNoFilter() {
        assertNull(Where.parse(null));
        assertNull(Where.parse("   "));
    }

    @Test
    void timeSpansAreComparedInMillisecondsWhateverTheRecordingStores() {
        // the same 250 ms, stored as nanoseconds and as milliseconds
        for (Object duration : new Object[] {UnitLookup.NANOSECOND.quantity(250_000_000L), UnitLookup.MILLISECOND.quantity(250)}) {
            Map<String, Object> event = Map.of("duration", duration);
            assertTrue(test("duration>100ms", event));
            assertTrue(test("duration>=250ms", event));
            assertFalse(test("duration>250ms", event));
            assertTrue(test("duration<1s", event));
            assertTrue(test("duration=250", event), "a bare number is milliseconds");
            assertTrue(test("duration>0.2s", event));
            assertTrue(test("duration>200000us", event));
            assertFalse(test("duration>1m", event));
        }
    }

    @Test
    void sizesAreComparedInBytes() {
        Map<String, Object> event = Map.of("bytesRead", UnitLookup.BYTE.quantity(5000));
        assertTrue(test("bytesRead>4KB", event));
        assertFalse(test("bytesRead>5KB", event));
        assertTrue(test("bytesRead=5000", event));
        assertTrue(test("bytesRead<1MB", event));
    }

    @Test
    void numbersTakeNoUnit() {
        Map<String, Object> event = Map.of("count", Integer.valueOf(7));
        assertTrue(test("count>=7", event));
        assertFalse(test("count>7", event));
        assertThrows(JfrQueryService.QueryException.class, () -> test("count>5ms", event));
    }

    @Test
    void booleansAndText() {
        Map<String, Object> event = Map.of("reader", Boolean.FALSE, "method", "batch", "host", "graph.microsoft.com");
        assertTrue(test("reader=false", event));
        assertFalse(test("reader=true", event));
        assertTrue(test("reader!=true", event));
        assertTrue(test("method=batch", event));
        assertTrue(test("method=\"batch\"", event));
        assertTrue(test("method!='upsert'", event));
        assertTrue(test("host~\"graph\\\\..*\\\\.com\"", event) || test("host~graph", event));
        assertFalse(test("host~^microsoft", event));
        assertThrows(JfrQueryService.QueryException.class, () -> test("method>batch", event));
        assertThrows(JfrQueryService.QueryException.class, () -> test("reader=maybe", event));
    }

    @Test
    void andBindsTighterThanOrAndNotAndParenthesesWork() {
        Map<String, Object> event = Map.of("a", Integer.valueOf(1), "b", Integer.valueOf(2), "c", Integer.valueOf(3));
        assertTrue(test("a=9 or b=2 and c=3", event));
        assertFalse(test("(a=9 or b=2) and c=9", event));
        assertTrue(test("not a=9", event));
        assertFalse(test("not (a=1 and b=2)", event));
        assertTrue(test("a=1 AND b=2", event), "keywords are not case-sensitive");
        assertThrows(JfrQueryService.QueryException.class, () -> test("A=1", event), "field names are");
    }

    @Test
    void anEventWithoutTheValueMatchesOnlyNotEqual() {
        java.util.HashMap<String, Object> event = new java.util.HashMap<>();
        event.put("x", null);
        assertFalse(test("x=1", event));
        assertFalse(test("x>1", event));
        assertTrue(test("x!=1", event));
    }

    @Test
    void mistakesAreQueryErrorsThatSayWhat() {
        Map<String, Object> event = Map.of("a", Integer.valueOf(1));
        assertThrows(JfrQueryService.QueryException.class, () -> compile("nofield=1", event));
        for (String bad : new String[] {"a", "a=", "a=1 and", "(a=1", "a=1)", "a ?? 1", "a~[unclosed"}) {
            assertThrows(JfrQueryService.QueryException.class, () -> compile(bad, event).test(null), bad);
        }
        String message = assertThrows(JfrQueryService.QueryException.class, () -> Where.parse("a=1 and")).getMessage();
        assertTrue(message.contains("position"), message);
        assertEquals("Unknown field in where: nofield",
                assertThrows(JfrQueryService.QueryException.class, () -> compile("nofield=1", event)).getMessage());
    }

    /** Joins on stub data: events of type "lock" carry thread ids 1 and 3 when they match duration>200ms. */
    private static final Where.Joins LOCKS = new Where.Joins() {
        @Override
        public java.util.Set<String> keys(Object token, String type, Where condition, String field) {
            assertEquals("lock", type);
            assertEquals("thread", field);
            // the condition is only checked for its presence here; the service evaluates it (see QueryFilterTest)
            return condition == null ? java.util.Set.of("t1", "t2", "t3") : java.util.Set.of("t1", "t3");
        }

        @Override
        public String key(Object value) {
            return String.valueOf(value);
        }
    };

    private static boolean joined(String where, Object thread) {
        Function<String, Where.Access> resolve = name -> name.equals("thread") ? new Where.Access(name, item -> thread) : null;
        return Where.parse(where).bind(resolve, String::valueOf, LOCKS).test(null);
    }

    @Test
    void inEventsKeepsTheValuesTheOtherTypeHas() {
        assertTrue(joined("thread in events(lock)", "t2"));
        assertFalse(joined("thread in events(lock)", "t9"));
        assertTrue(joined("thread in events(lock, held>200ms)", "t3"));
        assertFalse(joined("thread in events(lock, held>200ms)", "t2"), "the condition narrows the other side");
        assertTrue(joined("not thread in events(lock, held>200ms)", "t2"));
        assertTrue(joined("thread in events(lock, held>200ms and held<1s) and thread in events(lock)", "t1"));
        assertFalse(joined("thread IN events( lock )", null));
    }

    @Test
    void inEventsMistakesAreQueryErrors() {
        for (String bad : new String[] {"thread in lock", "thread in events", "thread in events(", "thread in events()",
                "thread in events(lock", "thread in events(lock, )", "thread in events(lock, held>1ms"}) {
            assertThrows(JfrQueryService.QueryException.class, () -> joined(bad, "t1"), bad);
        }
        Function<String, Where.Access> resolve = name -> new Where.Access(name, item -> "x");
        assertThrows(JfrQueryService.QueryException.class,
                () -> Where.parse("thread in events(lock)").bind(resolve, String::valueOf, null), "no joins available");
    }
}
