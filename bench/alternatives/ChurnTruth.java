import java.nio.file.Path;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;

/** JDK consumer vs the fields of bench.Tick written by MakeChurnFixture: how many events name another thread than their emitter. */
public class ChurnTruth {
    public static void main(String[] a) throws Exception {
        long n = 0, wrongName = 0, wrongId = 0;
        try (RecordingFile f = new RecordingFile(Path.of(a[0]))) {
            while (f.hasMoreEvents()) {
                RecordedEvent e = f.readEvent();
                if (!e.getEventType().getName().equals("bench.Tick")) continue;
                n++;
                if (!e.getThread().getJavaName().equals(e.getString("emitter"))) wrongName++;
                if (e.getThread().getJavaThreadId() != e.getLong("tid")) wrongId++;
            }
        }
        System.out.println("JDK consumer: events=" + n + " name != emitter: " + wrongName + " (" + String.format("%.2f", 100.0 * wrongName / n) + " %)  id != tid: " + wrongId);
    }
}
