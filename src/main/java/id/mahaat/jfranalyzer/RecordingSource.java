package id.mahaat.jfranalyzer;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.openjdk.jmc.common.item.IItemCollection;
import org.openjdk.jmc.flightrecorder.JfrLoaderToolkit;

import id.mahaat.jfranalyzer.query.RecordingCache;

import org.jboss.logging.Logger;

/**
 * Opens one JFR file or a repository directory of {@code .jfr} chunks.
 * An unfinished chunk (by its header) in a repository is dropped and reported as a warning; a single file that is
 * one is read and flagged.
 */
public final class RecordingSource {

    private static final Logger LOG = Logger.getLogger(RecordingSource.class);

    private static final int LOADER_MESSAGE_LIMIT = 300;

    private static final String UNFINISHED =
            "Recording is unfinished. Assemble the repository with jfr assemble, dropping the open chunk.";

    private RecordingSource() {
    }

    public record Loaded(IItemCollection items, List<String> warnings) {
    }

    @FunctionalInterface
    interface ChunkLoader {
        IItemCollection load(List<Path> chunks) throws Exception;
    }

    public static Loaded load(String filePath) throws RecordingProblem {
        Path path = resolve(filePath);
        if (Files.isDirectory(path)) {
            List<Path> chunks = listChunks(path);
            if (chunks.isEmpty()) {
                throw new RecordingProblem(filePath + " is a JFR repository directory and contains no .jfr chunks");
            }
            // JMC reads a chunk the JVM never closed without a word, so the header decides, not a load failure
            List<Path> finished = new ArrayList<>(chunks.size());
            List<String> warnings = new ArrayList<>();
            for (Path chunk : chunks) {
                if (ChunkHeader.isUnfinished(chunk)) {
                    warnings.add("Skipped unfinished chunk " + chunk.getFileName() + ": the JVM was still writing it.");
                } else {
                    finished.add(chunk);
                }
            }
            if (finished.isEmpty()) {
                throw new RecordingProblem(filePath + " holds only unfinished chunks: " + String.join(" ", warnings));
            }
            Loaded loaded = assemble(finished, RecordingSource::loadChunks);
            if (warnings.isEmpty()) {
                return loaded;
            }
            List<String> all = new ArrayList<>(warnings);
            all.addAll(loaded.warnings());
            return new Loaded(loaded.items(), List.copyOf(all));
        }
        try {
            LOG.debugf("Reading JFR events from %s", path);
            List<String> warnings = ChunkHeader.isUnfinished(path)
                    ? List.of("Unfinished chunk " + path.getFileName() + ": the JVM was still writing it, so events after its"
                            + " last checkpoint are missing.")
                    : List.of();
            return new Loaded(JfrLoaderToolkit.loadEvents(path.toFile()), warnings);
        } catch (Exception exception) {
            throw toProblem(exception);
        }
    }

    public static RecordingCache.Key cacheKey(Path path) throws RecordingProblem {
        if (path == null) {
            throw new RecordingProblem("JFR file path does not exist");
        }
        Path absolute = path.toAbsolutePath().normalize();
        if (!Files.exists(absolute)) {
            throw new RecordingProblem(absolute + " does not exist");
        }
        try {
            Path real = absolute.toRealPath();
            if (Files.isDirectory(real)) {
                long modified = 0L;
                long size = 0L;
                for (Path chunk : listChunks(real)) {
                    size += Files.size(chunk);
                    modified = Math.max(modified, Files.getLastModifiedTime(chunk).toMillis());
                }
                return RecordingCache.key(real.toString(), modified, size);
            }
            return RecordingCache.key(real.toString(), Files.getLastModifiedTime(real).toMillis(), Files.size(real));
        } catch (IOException exception) {
            throw new RecordingProblem(absolute + " exists but is not readable", exception);
        }
    }

    static Loaded assemble(List<Path> chunks, ChunkLoader loader) throws RecordingProblem {
        if (chunks == null || chunks.isEmpty()) {
            throw new RecordingProblem("JFR repository directory contains no .jfr chunks");
        }
        try {
            return new Loaded(loader.load(chunks), List.of());
        } catch (Exception first) {
            if (chunks.size() < 2 || !isUnfinished(first)) {
                throw toProblem(first);
            }
            List<Path> kept = chunks.subList(0, chunks.size() - 1);
            try {
                IItemCollection items = loader.load(List.copyOf(kept));
                String name = chunks.get(chunks.size() - 1).getFileName().toString();
                String warning = "Skipped unfinished chunk " + name + ". Assembled " + kept.size()
                        + (kept.size() == 1 ? " chunk." : " chunks.");
                return new Loaded(items, List.of(warning));
            } catch (Exception second) {
                throw toProblem(second);
            }
        }
    }

    public static RecordingProblem toProblem(Throwable failure) {
        if (isUnfinished(failure)) {
            return new RecordingProblem(UNFINISHED, failure);
        }
        String loaderMessage = failure == null ? null : failure.getMessage();
        if (loaderMessage == null || loaderMessage.isBlank()) {
            loaderMessage = failure == null ? "unknown error" : simpleName(failure);
        }
        if (loaderMessage.length() > LOADER_MESSAGE_LIMIT) {
            loaderMessage = loaderMessage.substring(0, LOADER_MESSAGE_LIMIT);
        }
        return new RecordingProblem("File is not a readable JFR recording: " + loaderMessage, failure);
    }

    static boolean isUnfinished(Throwable failure) {
        Throwable current = failure;
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        while (current != null && seen.add(current)) {
            String message = current.getMessage();
            if (message != null) {
                String lower = message.toLowerCase(Locale.ROOT);
                if (lower.contains("locked") || lower.contains("unfinished") || lower.contains("chunk in progress")) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }

    private static IItemCollection loadChunks(List<Path> chunks) throws Exception {
        List<File> files = new ArrayList<>(chunks.size());
        for (Path chunk : chunks) {
            files.add(chunk.toFile());
        }
        LOG.debugf("Reading %d JFR chunks", files.size());
        return JfrLoaderToolkit.loadEvents(files);
    }

    private static List<Path> listChunks(Path directory) throws RecordingProblem {
        List<Path> chunks = new ArrayList<>();
        try (var stream = Files.newDirectoryStream(directory)) {
            for (Path entry : stream) {
                if (!Files.isRegularFile(entry)) {
                    continue;
                }
                String name = entry.getFileName().toString();
                if (name.toLowerCase(Locale.ROOT).endsWith(".jfr")) {
                    chunks.add(entry);
                }
            }
        } catch (IOException exception) {
            throw new RecordingProblem(directory + " exists but is not readable", exception);
        }
        chunks.sort(Comparator.comparing(path -> path.getFileName().toString(), String.CASE_INSENSITIVE_ORDER));
        return chunks;
    }

    private static Path resolve(String filePath) throws RecordingProblem {
        if (filePath == null || filePath.isBlank()) {
            throw new RecordingProblem("JFR file path does not exist");
        }
        final Path path;
        try {
            path = Path.of(filePath);
        } catch (InvalidPathException exception) {
            throw new RecordingProblem(filePath + " does not exist", exception);
        }
        if (!Files.exists(path)) {
            throw new RecordingProblem(filePath + " does not exist");
        }
        if (Files.isDirectory(path)) {
            return path;
        }
        if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
            throw new RecordingProblem(filePath + " exists but is not readable");
        }
        return path;
    }

    private static String simpleName(Throwable failure) {
        String name = failure.getClass().getSimpleName();
        return name == null || name.isEmpty() ? failure.getClass().getName() : name;
    }
}
