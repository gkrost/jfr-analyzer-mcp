package id.mahaat.jfranalyzer.query;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RecordingCacheTest {

    @Test
    void evictsLeastRecentlyUsedWithoutReadingARecording() {
        RecordingCache<String> cache = new RecordingCache<>(2);
        RecordingCache.Key first = RecordingCache.key("a.jfr", 1L, 10L);
        RecordingCache.Key second = RecordingCache.key("b.jfr", 1L, 10L);
        RecordingCache.Key third = RecordingCache.key("c.jfr", 1L, 10L);

        assertEquals("A", cache.load(first, () -> "A"));
        assertEquals("B", cache.load(second, () -> "B"));
        assertEquals("A", cache.load(first, () -> "reloaded-A"));
        assertEquals("C", cache.load(third, () -> "C"));

        assertEquals(2, cache.size());
        assertNull(cache.getIfPresent(second));
        assertEquals("A", cache.getIfPresent(first));
        assertEquals("C", cache.getIfPresent(third));
    }

    @Test
    void reusesCachedSentinelForTheSameKey() {
        RecordingCache<String> cache = new RecordingCache<>();
        RecordingCache.Key key = RecordingCache.key("sentinel.jfr", 5L, 20L);
        AtomicInteger loads = new AtomicInteger();

        assertEquals("sentinel", cache.load(key, () -> {
            loads.incrementAndGet();
            return "sentinel";
        }));
        assertEquals("sentinel", cache.load(key, () -> {
            loads.incrementAndGet();
            return "other";
        }));
        assertEquals(1, loads.get());
    }

    @Test
    void changedMtimeMissesWithoutRewritingTheFixture() {
        Path fixture = Path.of("src/test/resources/hotspot-pid-70613-2025_12_25_17_28_40.jfr");
        RecordingCache<String> cache = new RecordingCache<>();
        RecordingCache.Key current = cache.keyFor(fixture);
        RecordingCache.Key shifted = RecordingCache.key(
                current.canonicalPath(), current.lastModifiedMillis() + 1L, current.size());

        assertNotEquals(current, shifted);
        assertEquals("cached", cache.load(current, () -> "cached"));
        assertEquals("cached", cache.load(current, () -> "reloaded"));
        assertEquals("miss", cache.load(shifted, () -> "miss"));
        assertEquals("cached", cache.getIfPresent(current));
    }
}
