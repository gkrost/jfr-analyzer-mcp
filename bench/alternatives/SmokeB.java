import io.jafar.tools.Scrubber;
import io.jafar.tools.Scrubber.ScrubField;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Smoke test B: JAFAR's Scrubber with a value guard, the most expressive thing its API offers. */
public class SmokeB {
    public static void main(String[] a) throws Exception {
        Path in = Path.of(a[0]);
        Path out = Path.of(a[1]);
        // anything that looks like one of the leak-trap values (address spellings, the secrets): decided per VALUE
        Pattern bad = Pattern.compile("vandelay|FAKE[-.]", Pattern.CASE_INSENSITIVE);
        Scrubber.scrubFile(in, out, type -> switch (type) {
            case "bench.Mail" -> new ScrubField("path", "path", (guardValue, fieldValue) -> bad.matcher(fieldValue).find());
            case "bench.Note" -> new ScrubField("message", "message", (guardValue, fieldValue) -> bad.matcher(fieldValue).find());
            default -> null;
        });
        System.out.println("scrubbed with a value guard -> done");
    }
}
