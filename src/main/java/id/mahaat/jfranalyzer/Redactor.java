package id.mahaat.jfranalyzer;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Replaces the current user home, user name, and email addresses in report text.
 * Home is replaced before the user name so a home path is not partially masked.
 */
public final class Redactor {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    private static final boolean CASE_INSENSITIVE_PATHS = File.separatorChar == '\\';

    private Redactor() {
    }

    public static String redact(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String redacted = text;
        String home = System.getProperty("user.home");
        if (home != null && !home.isEmpty()) {
            String forward = home.replace('\\', '/');
            String backward = home.replace('/', '\\');
            redacted = replaceLiteral(redacted, home, "${user.home}", CASE_INSENSITIVE_PATHS);
            if (!forward.equals(home)) {
                redacted = replaceLiteral(redacted, forward, "${user.home}", CASE_INSENSITIVE_PATHS);
            }
            if (!backward.equals(home) && !backward.equals(forward)) {
                redacted = replaceLiteral(redacted, backward, "${user.home}", CASE_INSENSITIVE_PATHS);
            }
        }
        redacted = EMAIL.matcher(redacted).replaceAll(Matcher.quoteReplacement("${email}"));
        String user = System.getProperty("user.name");
        if (user != null && !user.isEmpty()) {
            int flags = CASE_INSENSITIVE_PATHS ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
            Pattern userToken = Pattern.compile(
                    "(?<![A-Za-z0-9_])(?<!\\$\\{)" + Pattern.quote(user) + "(?![A-Za-z0-9_])", flags);
            redacted = userToken.matcher(redacted).replaceAll(Matcher.quoteReplacement("${user}"));
        }
        return redacted;
    }

    private static String replaceLiteral(String text, String literal, String replacement, boolean ignoreCase) {
        if (literal == null || literal.isEmpty()) {
            return text;
        }
        int flags = ignoreCase ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
        return Pattern.compile(Pattern.quote(literal), flags)
                .matcher(text)
                .replaceAll(Matcher.quoteReplacement(replacement));
    }
}
