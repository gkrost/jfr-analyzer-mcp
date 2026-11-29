package id.mahaat.jfranalyzer;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedactorTest {

    @Test
    void redactsHomeBothSlashStylesUserSegmentEmailButNotLongerToken() {
        String home = System.getProperty("user.home");
        String user = System.getProperty("user.name");
        String forward = home.replace('\\', '/');
        String backward = home.replace('/', '\\');

        String input = "L=" + backward + ";R=" + forward
                + ";seg=/" + user + "/;win=\\" + user + "\\"
                + ";mail=Ada.Lovelace@Example.com"
                + ";ident=xx" + user + "yy"
                + ";word=" + user + "Extra";
        String redacted = Redactor.redact(input);

        assertEquals("L=${user.home};R=${user.home}"
                + ";seg=/${user}/;win=\\${user}\\"
                + ";mail=${email}"
                + ";ident=xx" + user + "yy"
                + ";word=" + user + "Extra", redacted);
        assertFalse(redacted.contains(forward));
        assertFalse(redacted.contains(backward));
        assertFalse(redacted.contains("@"));
        assertTrue(redacted.contains("xx" + user + "yy"));
        assertTrue(redacted.contains(user + "Extra"));
        assertEquals("${user.home}", Redactor.redact(home));
        assertFalse(Redactor.redact(home).contains("${user}"));
    }

    @Test
    void redactsWindowsPathsIgnoringCase() {
        if (File.separatorChar != '\\') {
            return;
        }
        String home = System.getProperty("user.home");
        String user = System.getProperty("user.name");
        String swappedHome = swapCase(home);
        if (!swappedHome.equals(home)) {
            assertEquals("${user.home}", Redactor.redact(swappedHome));
            assertEquals("${user.home}", Redactor.redact(swappedHome.replace('\\', '/')));
        }
        String swappedUser = swapCase(user);
        if (!swappedUser.equals(user)) {
            assertEquals("(${user})", Redactor.redact("(" + swappedUser + ")"));
            assertEquals(swappedUser + "Extra", Redactor.redact(swappedUser + "Extra"));
        }
    }

    private static String swapCase(String value) {
        StringBuilder swapped = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isUpperCase(c)) {
                swapped.append(Character.toLowerCase(c));
            } else {
                swapped.append(Character.toUpperCase(c));
            }
        }
        String result = swapped.toString();
        if (result.equals(value)) {
            return result.toUpperCase(Locale.ROOT);
        }
        return result;
    }

    @Test
    void redactsAnAddressSpelledAsANameButNotOrdinaryHyphenatedWords() {
        assertEquals("telemetry-writer-${email}", Redactor.redact("telemetry-writer-jane.doe-example-com-4"));
        assertEquals("[${email}] ok", Redactor.redact("[someone-mail-de] ok"));
        assertEquals("kotlinx-coroutines-core", Redactor.redact("kotlinx-coroutines-core"));
        assertEquals("request-metrics-onedrive-5", Redactor.redact("request-metrics-onedrive-5"));
    }
}
