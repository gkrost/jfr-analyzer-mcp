package id.mahaat.jfranalyzer.query;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import org.jboss.logging.Logger;

/**
 * LRU cache of loaded recordings. The key is the canonical path plus mtime and size,
 * so a rewritten file is not served from a previous load.
 */
public final class RecordingCache<T> {

    public static final int MAX_RECORDINGS = 2;

    private static final Logger LOG = Logger.getLogger(RecordingCache.class);

    private final int maxEntries;
    private final Map<Key, T> entries;

    public RecordingCache() {
        this(MAX_RECORDINGS);
    }

    public RecordingCache(int maxEntries) {
        if (maxEntries < 1) {
            throw new IllegalArgumentException("maxEntries must be at least 1");
        }
        this.maxEntries = maxEntries;
        this.entries = new LinkedHashMap<>(Math.max(maxEntries, 1), 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Key, T> eldest) {
                return size() > RecordingCache.this.maxEntries;
            }
        };
    }

    public static Key key(String canonicalPath, long lastModifiedMillis, long size) {
        return new Key(canonicalPath, lastModifiedMillis, size);
    }

    public Key keyFor(Path path) {
        if (path == null) {
            throw new IllegalArgumentException("path is required");
        }
        Path absolute = path.toAbsolutePath().normalize();
        if (!Files.exists(absolute)) {
            throw new UncheckedIOException(new IOException("JFR file does not exist: " + absolute));
        }
        try {
            Path real = absolute.toRealPath();
            BasicFileAttributes attributes = Files.readAttributes(real, BasicFileAttributes.class);
            return new Key(real.toString(), attributes.lastModifiedTime().toMillis(), attributes.size());
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    public T load(Path path, Function<Path, T> loader) {
        if (loader == null) {
            throw new IllegalArgumentException("loader is required");
        }
        Key key = keyFor(path);
        return load(key, () -> loader.apply(path));
    }

    public T load(Key key, Supplier<T> loader) {
        if (key == null) {
            throw new IllegalArgumentException("key is required");
        }
        if (loader == null) {
            throw new IllegalArgumentException("loader is required");
        }
        synchronized (entries) {
            T cached = entries.get(key);
            if (cached != null) {
                LOG.debugf("Recording cache hit %s", key.canonicalPath());
                return cached;
            }
        }
        LOG.debugf("Recording cache miss %s", key.canonicalPath());
        T loaded = loader.get();
        if (loaded == null) {
            throw new IllegalStateException("Recording loader returned null");
        }
        synchronized (entries) {
            T raced = entries.get(key);
            if (raced != null) {
                return raced;
            }
            entries.put(key, loaded);
            return loaded;
        }
    }

    public T getIfPresent(Key key) {
        synchronized (entries) {
            return entries.get(key);
        }
    }

    public int size() {
        synchronized (entries) {
            return entries.size();
        }
    }

    public record Key(String canonicalPath, long lastModifiedMillis, long size) {
    }
}
