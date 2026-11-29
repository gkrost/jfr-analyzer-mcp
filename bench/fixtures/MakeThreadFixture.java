import java.nio.file.Files;
import java.nio.file.Path;

import jdk.jfr.Category;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;
import jdk.jfr.Recording;
import jdk.jfr.StackTrace;

/**
 * A multi-chunk recording where the right answer to "which thread emitted this event" is known by construction:
 * every event carries, in its own field, the name of the thread that emitted it. Thread names are reused across
 * phases by different threads (as Kotlin's DefaultDispatcher-worker-N and other pools do), and each phase ends with a
 * dump, which rotates the disk chunk. A tool that resolves thread names across chunks wrongly will disagree with the field.
 *
 * Usage: java bench/fixtures/MakeThreadFixture.java bench/fixtures/generated
 */
public class MakeThreadFixture {

    @Name("bench.Tick")
    @Label("Tick")
    @Category("bench")
    @StackTrace(false)
    static class Tick extends Event {
        @Label("Thread name when emitted")
        String emitter;
        @Label("Phase")
        int phase;
    }

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]);
        Files.createDirectories(out);
        int phases = 8, perPhase = 4, events = 200;
        try (Recording recording = new Recording()) {
            recording.setToDisk(true);
            recording.enable("bench.Tick");
            recording.start();
            for (int phase = 0; phase < phases; phase++) {
                Thread[] threads = new Thread[perPhase];
                for (int i = 0; i < perPhase; i++) {
                    // the names are a rotation of w-0..w-3, so a name is held by a different thread in every phase
                    String name = "w-" + ((i + phase) % perPhase);
                    final int p = phase;
                    threads[i] = new Thread(() -> {
                        for (int n = 0; n < events; n++) {
                            Tick t = new Tick();
                            t.emitter = Thread.currentThread().getName();
                            t.phase = p;
                            t.commit();
                        }
                    }, name);
                    threads[i].start();
                }
                for (Thread t : threads) t.join();
                recording.dump(out.resolve("scratch-" + phase + ".jfr"));   // rotates the chunk
            }
            recording.stop();
            recording.dump(out.resolve("threads.jfr"));
        }
        for (int phase = 0; phase < phases; phase++) Files.deleteIfExists(out.resolve("scratch-" + phase + ".jfr"));
        System.out.println("wrote " + out.resolve("threads.jfr"));
    }
}
