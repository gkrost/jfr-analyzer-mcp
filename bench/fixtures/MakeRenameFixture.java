import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CyclicBarrier;

import jdk.jfr.Category;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;
import jdk.jfr.Recording;
import jdk.jfr.StackTrace;

/**
 * Threads that live through the whole recording and RENAME themselves between phases (kotlinx.coroutines does this: a
 * worker whose index in the scheduler changes gets a new thread name). Every event carries the emitter's name and id at
 * the moment of emission, so the right answer is in the event. Each phase ends with a dump, which rotates the chunk; the threads are still alive when the recording is stopped.
 *
 * Usage: java bench/fixtures/MakeRenameFixture.java bench/fixtures/generated
 */
public class MakeRenameFixture {

    @Name("bench.Tick")
    @Label("Tick")
    @Category("bench")
    @StackTrace(false)
    static class Tick extends Event {
        @Label("Name of the emitting thread")
        String emitter;
        @Label("Id of the emitting thread")
        long tid;
    }

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]);
        Files.createDirectories(out);
        int phases = 6, threads = 4, events = 300;
        CyclicBarrier barrier = new CyclicBarrier(threads + 1);
        try (Recording recording = new Recording()) {
            recording.setToDisk(true);
            recording.enable("bench.Tick");
            recording.start();
            Thread[] pool = new Thread[threads];
            for (int i = 0; i < threads; i++) {
                final int slot = i;
                pool[i] = new Thread(() -> {
                    try {
                        for (int phase = 0; phase < phases; phase++) {
                            // a different name in every phase, and a name another thread had in an earlier phase
                            Thread.currentThread().setName("worker-" + ((slot + phase) % threads) + "-p" + phase);
                            for (int n = 0; n < events; n++) {
                                Tick t = new Tick();
                                t.emitter = Thread.currentThread().getName();
                                t.tid = Thread.currentThread().threadId();
                                t.commit();
                            }
                            barrier.await();   // phase over: main dumps (new chunk), then everybody renames
                            barrier.await();
                        }
                        barrier.await();       // the threads stay alive until the recording is stopped and dumped
                        barrier.await();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }, "start-" + slot);
                pool[i].start();
            }
            for (int phase = 0; phase < phases; phase++) {
                barrier.await();
                recording.dump(out.resolve("scratch-" + phase + ".jfr"));
                barrier.await();
            }
            barrier.await();                   // all threads idle, alive
            recording.stop();
            recording.dump(out.resolve("rename.jfr"));
            barrier.await();
            for (Thread t : pool) t.join();
        }
        for (int phase = 0; phase < phases; phase++) Files.deleteIfExists(out.resolve("scratch-" + phase + ".jfr"));
        System.out.println("wrote " + out.resolve("rename.jfr"));
    }
}
