package id.mahaat.jfranalyzer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads the 68-byte header of a JFR chunk to tell a finished chunk from one the JVM was still writing.
 *
 * <pre>
 *   0  magic "FLR\0"          8  chunk size (8 bytes)   ...   64  file state (1 byte)   67  flags (1 byte)
 * </pre>
 *
 * A finished chunk has file state 0. The chunk a JVM was writing when it died has a non-zero state (121 in the recording
 * this was checked on), while its chunk size already equals the file size, so size against file size does not give it
 * away. {@code jfr summary} calls the same state "locked stream state"; JMC reads such a chunk without a word.
 */
final class ChunkHeader {

    private static final int HEADER_BYTES = 68;

    private static final int FILE_STATE_OFFSET = 64;

    private ChunkHeader() {
    }

    /** True when the file starts like a JFR chunk and its header says the chunk was never closed. */
    static boolean isUnfinished(Path chunk) {
        byte[] header = new byte[HEADER_BYTES];
        try (InputStream in = Files.newInputStream(chunk)) {
            if (in.readNBytes(header, 0, HEADER_BYTES) < HEADER_BYTES) {
                return false;
            }
        } catch (IOException exception) {
            return false;
        }
        return isUnfinished(header);
    }

    static boolean isUnfinished(byte[] header) {
        if (header == null || header.length < HEADER_BYTES) {
            return false;
        }
        boolean magic = header[0] == 'F' && header[1] == 'L' && header[2] == 'R' && header[3] == 0;
        return magic && header[FILE_STATE_OFFSET] != 0;
    }
}
