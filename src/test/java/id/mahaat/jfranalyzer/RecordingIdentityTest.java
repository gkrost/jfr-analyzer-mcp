package id.mahaat.jfranalyzer;

import org.junit.jupiter.api.Test;
import org.openjdk.jmc.common.item.IItemCollection;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecordingIdentityTest {

    private static final String FIXTURE = "src/test/resources/hotspot-pid-70613-2025_12_25_17_28_40.jfr";

    @Test
    void redactsForeignUserDirectoriesWithoutKnowingThatAccount() {
        String input = "win=C:\\Users\\someoneelse\\proj\\File.java"
                + ";unix=/home/someoneelse/proj"
                + ";mac=/Users/someoneelse/proj"
                + ";fwd=C:/Users/someoneelse/proj/File.java"
                + ";lower=c:\\users\\someoneelse\\proj";
        String expected = "win=${user.home}\\proj\\File.java"
                + ";unix=${user.home}/proj"
                + ";mac=${user.home}/proj"
                + ";fwd=${user.home}/proj/File.java"
                + ";lower=${user.home}\\proj";
        String redacted = Redactor.redact(input);
        assertEquals(Redactor.redact(expected), redacted);
        assertFalse(redacted.contains("someoneelse"));
        assertEquals(redacted, Redactor.redact(redacted));
    }

    @Test
    void redactsRecordedHomeAndDelimitedNameButNotLongerIdentifier() {
        RecordingIdentity identity = RecordingIdentity.of("D:\\data\\alice", "alice");
        String input = "home=D:\\data\\alice\\proj;slash=D:/data/alice/proj; token= alice ;keep=alice_kept;embed=xxaliceyy";
        String expected = "home=${user.home}\\proj;slash=${user.home}/proj; token= ${user} ;keep=alice_kept;embed=xxaliceyy";
        String redacted = Redactor.redact(input, identity);
        assertEquals(Redactor.redact(expected), redacted);
        assertTrue(redacted.contains("alice_kept"));
        assertTrue(redacted.contains("xxaliceyy"));
        assertFalse(redacted.contains(" alice "));
        assertEquals("${user.home}", Redactor.redact("D:\\data\\alice", identity));
        assertEquals(redacted, Redactor.redact(redacted));
        assertEquals(redacted, Redactor.redact(redacted, identity));
    }

    @Test
    void recordedHomeIgnoresCaseOnWindows() {
        if (File.separatorChar != '\\') {
            return;
        }
        RecordingIdentity identity = RecordingIdentity.of("D:\\data\\alice", "alice");
        assertEquals("${user.home}", Redactor.redact("d:\\data\\alice", identity));
        assertEquals("${user.home}", Redactor.redact("D:/DATA/alice", identity));
        assertEquals("(${user})", Redactor.redact("(Alice)", identity));
        assertEquals(Redactor.redact("Alice_kept"), Redactor.redact("Alice_kept", identity));
    }

    @Test
    void redactsEmailSlugAndAConfiguredTerm() {
        RecordingIdentity identity = RecordingIdentity.of(null, null, List.of("ada.lovelace@example.com"));
        String input = "thread=ada-lovelace-example-com mail=ada.lovelace@example.com";
        String redacted = Redactor.redact(input, identity);
        assertEquals("thread=${email} mail=${email}", redacted);
        assertEquals(redacted, Redactor.redact(redacted, identity));

        String property = "jfr.mcp.redact.terms";
        String previous = System.getProperty(property);
        try {
            System.setProperty(property, "synthetic-term");
            String termed = Redactor.redact("name synthetic-term end");
            assertEquals("name ${user} end", termed);
            assertEquals(termed, Redactor.redact(termed));
        } finally {
            if (previous == null) {
                System.clearProperty(property);
            } else {
                System.setProperty(property, previous);
            }
        }
    }

    @Test
    void emptyIdentityMatchesPlainRedaction() {
        String input = "C:\\Users\\someoneelse\\proj /home/someoneelse/proj";
        assertEquals(Redactor.redact(input), Redactor.redact(input, RecordingIdentity.from(null)));
        assertEquals(Redactor.redact(input), Redactor.redact(input, (RecordingIdentity) null));
    }

    @Test
    void fixtureIdentityDoesNotThrow() throws Exception {
        IItemCollection items = new JfrAnalysisService().loadRecording(FIXTURE);
        List<String> keys = RecordingIdentity.propertyKeys(items);
        assertTrue(keys.contains("java.home"), () -> "count=" + keys.size() + " keys=" + keys);
        RecordingIdentity identity = RecordingIdentity.from(items);
        String home = identity.home();
        if (home != null && !home.isEmpty()) {
            String redacted = Redactor.redact("see " + home + " there", identity);
            assertFalse(redacted.contains(home));
            assertTrue(redacted.contains("${user.home}"));
        }
    }
}
