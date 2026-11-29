import java.nio.file.*;
import java.util.concurrent.atomic.AtomicLong;
import jdk.jfr.consumer.*;

/** Smoke test A: RecordingFile.write(Path, Predicate) on the unfinished last chunk (issue #13). Prints no paths. */
public class SmokeA {
    public static void main(String[] a) throws Exception {
        Path src = Path.of(a[0]);
        Path dst = Path.of(a[1]);
        System.out.println("source bytes: " + Files.size(src));
        // 1. does the consumer API open and read the unfinished chunk at all?
        long n = 0;
        try (RecordingFile f = new RecordingFile(src)) {
            System.out.println("RecordingFile opened; getEventTypes: " + f.readEventTypes().size());
            while (f.hasMoreEvents()) { f.readEvent(); n++; }
            System.out.println("events read: " + n);
        } catch (Throwable t) {
            System.out.println("READ THREW after " + n + " events: " + t.getClass().getName() + ": " + String.valueOf(t.getMessage()).replaceAll("[A-Za-z]:\\\\[^ ]*", "<path>"));
        }
        // 2. RecordingFile.write(Path, Predicate): clean copy or exception?
        AtomicLong kept = new AtomicLong();
        try (RecordingFile f = new RecordingFile(src)) {
            f.write(dst, e -> { kept.incrementAndGet(); return true; });
            System.out.println("write() returned normally; predicate saw " + kept.get() + " events; output bytes: " + Files.size(dst));
        } catch (Throwable t) {
            System.out.println("WRITE THREW after " + kept.get() + " events: " + t.getClass().getName() + ": " + String.valueOf(t.getMessage()).replaceAll("[A-Za-z]:\\\\[^ ]*", "<path>"));
        }
    }
}
