import java.nio.file.*;
import java.util.*;
import jdk.jfr.consumer.*;

/** Per event type: how many events carry which (javaThreadId, javaName) pair, by the JDK's own parser. */
public class ThreadNames {
    public static void main(String[] a) throws Exception {
        String type = a[1];
        Map<String, Integer> pairs = new TreeMap<>();
        Map<Long, Set<String>> namesPerId = new TreeMap<>();
        long total = 0;
        try (RecordingFile f = new RecordingFile(Path.of(a[0]))) {
            while (f.hasMoreEvents()) {
                RecordedEvent e = f.readEvent();
                if (!e.getEventType().getName().equals(type)) continue;
                RecordedThread t = e.getThread();
                String name = t == null ? "?" : t.getJavaName();
                long id = t == null ? -1 : t.getJavaThreadId();
                pairs.merge(id + ":" + name, 1, Integer::sum);
                namesPerId.computeIfAbsent(id, k -> new TreeSet<>()).add(name);
                total++;
            }
        }
        System.out.println("events=" + total + " distinct (id:name)=" + pairs.size() + " ids=" + namesPerId.size()
                + " ids with more than one name=" + namesPerId.values().stream().filter(s -> s.size() > 1).count());
        for (Map.Entry<String, Integer> en : pairs.entrySet()) System.out.println(en.getKey() + "\t" + en.getValue());
    }
}
