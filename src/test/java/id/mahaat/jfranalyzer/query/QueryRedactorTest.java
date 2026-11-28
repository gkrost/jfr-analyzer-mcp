package id.mahaat.jfranalyzer.query;

import id.mahaat.jfranalyzer.Redactor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QueryRedactorTest {

    @Test
    void redactsUserHomeInBothSlashStyles() {
        String home = System.getProperty("user.home");
        String forward = home.replace('\\', '/');
        String backward = home.replace('/', '\\');
        String input = "left=" + forward + " right=" + backward + " tail";
        String redacted = Redactor.redact(input);

        assertFalse(redacted.contains(forward), redacted);
        if (!backward.equals(forward)) {
            assertFalse(redacted.contains(backward), redacted);
        }
        assertTrue(redacted.contains("${user.home}"), redacted);
        assertFalse(redacted.contains(home), redacted);
    }

    @Test
    void redactsUserNameAsPathSegmentAndWhenDelimited() {
        String name = System.getProperty("user.name");
        String input = "/srv/" + name + "/data (" + name + ") end";
        assertFalse(containsHome(input), input);
        String redacted = Redactor.redact(input);

        assertFalse(redacted.contains(name), redacted);
        assertTrue(redacted.contains("${user}"), redacted);
        assertTrue(redacted.contains("/srv/${user}/data"), redacted);
    }

    @Test
    void doesNotRedactUserNameEmbeddedInIdentifier() {
        String name = System.getProperty("user.name");
        String input = "xx" + name + "yy " + name + "_kept " + "pre" + name;
        assertFalse(containsHome(input), input);
        assertEquals(input, Redactor.redact(input));
    }

    @Test
    void redactsEmailLikeTokens() {
        String input = "owner zzmailbox@zzexample.com end";
        assertFalse(containsHome(input), input);
        String redacted = Redactor.redact(input);
        assertFalse(redacted.contains("zzmailbox@zzexample.com"), redacted);
        assertTrue(redacted.contains("${email}"), redacted);
        assertFalse(redacted.contains("@"), redacted);
    }

    private static boolean containsHome(String text) {
        String home = System.getProperty("user.home");
        if (home == null || home.isEmpty()) {
            return false;
        }
        String forward = home.replace('\\', '/');
        String backward = home.replace('/', '\\');
        return text.contains(home) || text.contains(forward) || text.contains(backward);
    }
}
