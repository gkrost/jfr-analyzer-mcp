import java.nio.file.*;
import java.util.*;
import jdk.jfr.consumer.*;

public class TickTruth {
    public static void main(String[] a) throws Exception {
        long n = 0, wrong = 0;
        Map<String, Integer> byName = new TreeMap<>();
        try (RecordingFile f = new RecordingFile(Path.of(a[0]))) {
            while (f.hasMoreEvents()) {
                RecordedEvent e = f.readEvent();
                if (!e.getEventType().getName().equals("bench.Tick")) continue;
                n++;
                String resolved = e.getThread().getJavaName();
                if (!resolved.equals(e.getString("emitter"))) wrong++;
                byName.merge(resolved, 1, Integer::sum);
            }
        }
        System.out.println("JDK consumer: events=" + n + " resolved name != emitter field: " + wrong + "  per name: " + byName);
    }
}
