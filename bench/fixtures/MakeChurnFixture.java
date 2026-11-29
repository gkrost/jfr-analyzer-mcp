import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import jdk.jfr.Category;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;
import jdk.jfr.StackTrace;

/**
 * The oracle for "which thread emitted this event" (issue on thread names): a pool whose threads die after 20 ms idle and
 * whose names are reused by the next thread (slot indices, like Kotlin's DefaultDispatcher-worker-N), emitting a custom
 * event that carries, in its own fields, the emitter's name and thread id. The recording is made by the JVM's own live
 * disk repository with a small chunk size, NOT by Recording.dump, and written on exit. Run it with:
 *
 *   java -XX:FlightRecorderOptions:maxchunksize=2m -XX:StartFlightRecording:settings=profile,filename=<out.jfr>,dumponexit=true
 *        bench/fixtures/MakeChurnFixture.java [seconds]
 *
 * Then compare, per event, the thread a parser reports against the two fields (see bench/alternatives/ChurnTruth.java).
 */
public class MakeChurnFixture {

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
        int seconds = args.length > 0 ? Integer.parseInt(args[0]) : 90;
        ConcurrentSkipListSet<Integer> free = new ConcurrentSkipListSet<>();
        for (int i = 0; i < 64; i++) free.add(i);
        ThreadFactory factory = r -> {
            Integer slot = free.pollFirst();
            int index = slot == null ? 1000 : slot;
            return new Thread(() -> {
                try {
                    r.run();
                } finally {
                    if (index < 1000) free.add(index);
                }
            }, "pool-worker-" + index);
        };
        ThreadPoolExecutor pool = new ThreadPoolExecutor(0, 48, 20, TimeUnit.MILLISECONDS, new SynchronousQueue<>(), factory,
                new ThreadPoolExecutor.CallerRunsPolicy());
        AtomicLong emitted = new AtomicLong();
        long end = System.nanoTime() + seconds * 1_000_000_000L;
        while (System.nanoTime() < end) {
            pool.execute(() -> {
                for (int n = 0; n < 5; n++) {
                    Tick t = new Tick();
                    t.emitter = Thread.currentThread().getName();
                    t.tid = Thread.currentThread().threadId();
                    t.commit();
                    emitted.incrementAndGet();
                    java.util.concurrent.locks.LockSupport.parkNanos(200_000);
                }
            });
            if (args.length < 2) Thread.sleep(1);   // a second argument ("fast") submits without pausing: more events, more chunks
        }
        pool.shutdown();
        pool.awaitTermination(30, TimeUnit.SECONDS);
        System.out.println("emitted " + emitted.get() + " events");
    }
}
