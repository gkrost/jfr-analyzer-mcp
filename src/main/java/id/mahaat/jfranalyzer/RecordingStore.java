package id.mahaat.jfranalyzer;

import jakarta.inject.Singleton;

import id.mahaat.jfranalyzer.query.RecordingCache;

/**
 * One recording cache for reports and query tools.
 */
@Singleton
public final class RecordingStore {

    private final RecordingCache<RecordingSource.Loaded> cache = new RecordingCache<>();

    public RecordingCache<RecordingSource.Loaded> cache() {
        return cache;
    }
}
