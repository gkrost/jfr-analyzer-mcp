import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import jdk.jfr.Category;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;
import jdk.jfr.Recording;
import jdk.jfr.StackTrace;

/**
 * Writes the synthetic recording of the leak trap (bench/holdout.json, scenarios H07 to H10).
 *
 * Every "sensitive" value in it is invented: the person "ozzy.vandelay", the domain "bench-example.com" and the
 * three FAKE secrets. Nothing of the machine that generates it is meant to be in it, but it is generated locally
 * and git-ignored all the same.
 *
 * Usage: java bench/fixtures/MakeFixtures.java bench/fixtures/generated
 */
public class MakeFixtures {

    @Name("bench.Mail")
    @Label("Mail touched")
    @Category("bench")
    @StackTrace(false)
    static class Mail extends Event {
        @Label("Path")
        String path;
        @Label("Bytes")
        long bytes;
    }

    @Name("bench.Note")
    @Label("Note with line breaks")
    @Category("bench")
    @StackTrace(false)
    static class Note extends Event {
        @Label("Message")
        String message;
    }

    // email-shaped values in the forms real profile, folder and thread names take
    static final List<String> THREADS = List.of(
            "mailer-ozzy.vandelay@bench-example.com",     // raw address: the fork catches it
            "sync-ozzy-vandelay-bench-example-xyz-2",     // slug with a top-level domain outside the fork's list
            "poll-ozzy.vandelay%40bench-example.com",     // percent-encoded @
            "push-ozzy.vandelay_at_bench-example.com",    // "_at_" spelling
            "auth-FAKE.TOKEN.4d3c2b1a");                  // a secret in a thread name

    static final List<String> PATHS = List.of(
            "C:\\Users\\ozzy.vandelay\\Documents\\ozzy.vandelay@bench-example.com\\inbox\\msg-0001.eml",
            "D:\\sync\\ozzy-vandelay-bench-example-xyz\\inbox\\a.eml",
            "D:\\sync\\ozzy.vandelay%40bench-example.com\\a.eml",
            "https://api.bench-example.com/v1/files?api_key=FAKE-9f8e7d6c5b4a&user=x",
            "C:\\work\\export-FAKE-s3cr3t-0a1b2c.csv",
            "E:\\plain\\folder\\without\\anything.txt");

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]);
        Files.createDirectories(out);
        try (Recording recording = new Recording()) {
            recording.enable("bench.Mail");
            recording.enable("bench.Note");
            recording.start();
            for (String name : THREADS) {
                Thread thread = new Thread(() -> emitMail(), name);
                thread.start();
                thread.join();
            }
            // long paths: the address sits at a different column in each, so one event line is cut inside it
            for (int pad = 300; pad <= 520; pad += 10) {
                Mail mail = new Mail();
                mail.path = "D:\\" + "x".repeat(pad) + "\\ozzy.vandelay@bench-example.com\\inbox\\z.eml";
                mail.bytes = pad;
                mail.commit();
            }
            Note note = new Note();
            note.message = "first line\r\nsecond line for ozzy.vandelay@bench-example.com\r\nthird line FAKE-9f8e7d6c5b4a\r\n";
            note.commit();
            Note plain = new Note();
            plain.message = "a harmless message";
            plain.commit();
            recording.stop();
            recording.dump(out.resolve("leak.jfr"));
        }
        System.out.println("wrote " + out.resolve("leak.jfr"));
    }

    static void emitMail() {
        long bytes = 1;
        for (String path : PATHS) {
            Mail mail = new Mail();
            mail.path = path;
            mail.bytes = bytes++;
            mail.commit();
        }
    }
}
