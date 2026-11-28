package id.mahaat.jfranalyzer.query;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Redacts home directories, the account name, and email-like tokens from tool text.
 * Reads {@code user.home} and {@code user.name} properties only; never the environment.
 */
public final class QueryRedactor {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final String HOME_MARK = "\u0000HOME\u0000";
    private static final String EMAIL_MARK = "\u0000EMAIL\u0000";

    private QueryRedactor() {
    }

    public static String redact(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String redacted = replaceHome(text);
        redacted = EMAIL.matcher(redacted).replaceAll(Matcher.quoteReplacement(EMAIL_MARK));
        redacted = replaceUserName(redacted);
        redacted = redacted.replace(HOME_MARK, "${user.home}");
        redacted = redacted.replace(EMAIL_MARK, "${email}");
        return redacted;
    }

    private static String replaceHome(String text) {
        String home = System.getProperty("user.home");
        if (home == null || home.isEmpty()) {
            return text;
        }
        String forward = home.replace('\\', '/');
        String backward = home.replace('/', '\\');
        String redacted = text;
        if (forward.length() >= backward.length()) {
            redacted = redacted.replace(forward, HOME_MARK);
            if (!backward.equals(forward)) {
                redacted = redacted.replace(backward, HOME_MARK);
            }
        } else {
            redacted = redacted.replace(backward, HOME_MARK);
            if (!forward.equals(backward)) {
                redacted = redacted.replace(forward, HOME_MARK);
            }
        }
        return redacted;
    }

    private static String replaceUserName(String text) {
        String name = System.getProperty("user.name");
        if (name == null || name.isEmpty()) {
            return text;
        }
        Pattern pattern = Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(name) + "(?![A-Za-z0-9_])");
        return pattern.matcher(text).replaceAll(Matcher.quoteReplacement("${user}"));
    }
}
