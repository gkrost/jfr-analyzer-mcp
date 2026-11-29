package id.mahaat.jfranalyzer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.openjdk.jmc.common.item.IItemCollection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Issue #13: a chunk the JVM never closed is found by its header, named, and left out of a repository. */
class UnfinishedChunkTest {

    private static final Path FINISHED_A = Path.of("src/test/resources/hotspot-pid-70613-2025_12_25_17_28_40.jfr");

    private static final Path FINISHED_B = Path.of("src/test/resources/hotspot-pid-70613-2025_12_25_17_37_20.jfr");

    /** The file state byte of a chunk still being written was 121 in the recording this was checked on. */
    private static final byte OPEN_STATE = 121;

    @Test
    void headerStateTellsFinishedFromUnfinished() {
        byte[] header = new byte[68];
        header[0] = 'F';
        header[1] = 'L';
        header[2] = 'R';
        assertFalse(ChunkHeader.isUnfinished(header));
        header[64] = OPEN_STATE;
        assertTrue(ChunkHeader.isUnfinished(header));
    }

    @Test
    void notAChunkIsNotCalledUnfinished() {
        byte[] noMagic = new byte[68];
        noMagic[64] = OPEN_STATE;
        assertFalse(ChunkHeader.isUnfinished(noMagic));
        assertFalse(ChunkHeader.isUnfinished(new byte[10]));
        assertFalse(ChunkHeader.isUnfinished((byte[]) null));
    }

    @Test
    void realFinishedChunksAreNotUnfinished() {
        assertFalse(ChunkHeader.isUnfinished(FINISHED_A));
        assertFalse(ChunkHeader.isUnfinished(FINISHED_B));
        assertFalse(ChunkHeader.isUnfinished(Path.of("does-not-exist.jfr")));
    }

    @Test
    void repositorySkipsAnUnfinishedChunkAndNamesIt() throws Exception {
        Path directory = Files.createTempDirectory("jfr-repo-open");
        Files.copy(FINISHED_A, directory.resolve("2025_12_25_17_28_40.jfr"));
        Files.copy(FINISHED_B, directory.resolve("2025_12_25_17_37_20.jfr"));
        Path open = Files.copy(FINISHED_A, directory.resolve("2025_12_25_18_00_00.jfr"));
        markOpen(open);

        RecordingSource.Loaded loaded = RecordingSource.load(directory.toString());

        assertEquals(1, loaded.warnings().size(), loaded.warnings().toString());
        assertTrue(loaded.warnings().get(0).contains("Skipped unfinished chunk 2025_12_25_18_00_00.jfr"), loaded.warnings().get(0));
        IItemCollection twoChunks = RecordingSource.load(FINISHED_A.toString()).items();
        assertTrue(loaded.items().hasItems());
        assertTrue(twoChunks.hasItems());
    }

    @Test
    void anUnfinishedChunkInTheMiddleIsSkippedToo() throws Exception {
        Path directory = Files.createTempDirectory("jfr-repo-open-middle");
        Files.copy(FINISHED_A, directory.resolve("a.jfr"));
        markOpen(Files.copy(FINISHED_B, directory.resolve("b.jfr")));
        Files.copy(FINISHED_A, directory.resolve("c.jfr"));

        RecordingSource.Loaded loaded = RecordingSource.load(directory.toString());

        assertEquals(1, loaded.warnings().size());
        assertTrue(loaded.warnings().get(0).contains("b.jfr"), loaded.warnings().get(0));
    }

    @Test
    void aRepositoryOfOnlyUnfinishedChunksIsAnErrorThatSaysSo() throws Exception {
        Path directory = Files.createTempDirectory("jfr-repo-all-open");
        markOpen(Files.copy(FINISHED_A, directory.resolve("only.jfr")));

        RecordingProblem problem = assertThrows(RecordingProblem.class, () -> RecordingSource.load(directory.toString()));

        assertTrue(problem.getMessage().contains("only unfinished chunks"), problem.getMessage());
        assertTrue(problem.getMessage().contains("only.jfr"), problem.getMessage());
    }

    @Test
    void aSingleUnfinishedFileIsReadAndFlagged() throws Exception {
        Path open = markOpen(Files.copy(FINISHED_A, Files.createTempDirectory("jfr-single-open").resolve("open.jfr")));

        RecordingSource.Loaded loaded = RecordingSource.load(open.toString());

        assertTrue(loaded.items().hasItems());
        assertEquals(1, loaded.warnings().size());
        assertTrue(loaded.warnings().get(0).startsWith("Unfinished chunk open.jfr"), loaded.warnings().get(0));
    }

    @Test
    void aFinishedRepositoryHasNoWarnings() throws Exception {
        Path directory = Files.createTempDirectory("jfr-repo-closed");
        Files.copy(FINISHED_A, directory.resolve("a.jfr"));
        Files.copy(FINISHED_B, directory.resolve("b.jfr"));

        assertEquals(0, RecordingSource.load(directory.toString()).warnings().size());
    }

    private static Path markOpen(Path chunk) throws IOException {
        byte[] bytes = Files.readAllBytes(chunk);
        bytes[64] = OPEN_STATE;
        Files.write(chunk, bytes);
        assertTrue(ChunkHeader.isUnfinished(chunk), Arrays.toString(Arrays.copyOf(bytes, 4)));
        return chunk;
    }
}
