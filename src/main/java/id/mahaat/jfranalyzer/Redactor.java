package id.mahaat.jfranalyzer;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Replaces user homes, user names, email addresses (also spelled as slugs, %40 or _at_) and credentials in report text.
 * Homes are replaced before user names so a home path is not partially masked.
 * Recorded homes are replaced before generic user-directory patterns.
 */
public final class Redactor {

    // An address, spelled with @ or percent-encoded (%40), as it appears in paths, URLs and thread names.
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9._%+-]+(?:@|%40)[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    private static final Pattern WINDOWS_USERS_BACKSLASH = Pattern.compile(
            "[A-Za-z]:\\\\Users\\\\[^\\\\]+", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern WINDOWS_USERS_SLASH = Pattern.compile(
            "[A-Za-z]:/Users/[^/]+", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern POSIX_HOME = Pattern.compile("/home/[^/\\s]+");

    private static final Pattern POSIX_USERS = Pattern.compile("/Users/[^/\\s]+");

    private static final boolean CASE_INSENSITIVE_PATHS = File.separatorChar == '\\';

    private static final String HOME_TOKEN = "${user.home}";

    private static final String USER_TOKEN = "${user}";

    private static final String EMAIL_TOKEN = "${email}";

    // Top-level domains accepted as the last label of an address spelled as a name. Only a list, never "any word": a
    // slug such as a-b-c-d must not be taken for an address because d could be a domain.
    private static final String SLUG_TLDS = "com|net|org|edu|gov|mil|int|io|me|co|info|biz|de|at|ch|li|lu|fr|be|nl|uk|ie|it"
            + "|es|pt|pl|cz|se|no|dk|fi|eu|us|ca|au|jp|xyz|ru|cn|br|mx|kr|tr|ua|il|za|nz|sg|hk|tw|tv|cc|club|email|asia|online";

    // An address spelled as a name: a@b.com becomes a-b-com (and often a-b-com-2) in profile, folder and thread names.
    // Matched only with a known top-level domain as the last label, so ordinary hyphenated words stay.
    private static final Pattern EMAIL_SLUG = Pattern.compile(
            "(?<![A-Za-z0-9])[A-Za-z0-9][A-Za-z0-9._%+]*-(?:[A-Za-z0-9]+-){1,3}(?:" + SLUG_TLDS + ")"
                    + "(?:-[0-9]+)?(?![A-Za-z0-9])", Pattern.CASE_INSENSITIVE);

    // An address spelled with _at_ instead of @: name_at_example.com
    private static final Pattern EMAIL_AT_WORD = Pattern.compile(
            "(?<![A-Za-z0-9])[A-Za-z0-9][A-Za-z0-9.+-]*_at_[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.(?:" + SLUG_TLDS + ")"
                    + "(?![A-Za-z0-9])", Pattern.CASE_INSENSITIVE);

    private static final String SECRET_TOKEN = "${secret}";

    private static final String SECRET_WORDS = "api[_-]?key|apikey|access[_-]?key|secret[_-]?key|client[_-]?secret|secret"
            + "|(?:access|refresh|id|auth)?[_-]?token|authorization|auth|password|passwd|pwd";

    // key=value, key: value, "key": "value" (the key is kept, the value masked). A value that is already a placeholder or
    // the word Bearer is left for the other rules.
    private static final Pattern SECRET_PAIR = Pattern.compile(
            "((?i:(?<![A-Za-z])(?:" + SECRET_WORDS + "))|(?<=[a-z])(?:Password|Passwd|Token|Secret|ApiKey))"
                    + "(\"?\\s*[=:]\\s*\"?)(?!\\$\\{)(?!Bearer\\b)[^\\s&;,\"')\\]}]+");

    // Authorization: Bearer <token>
    private static final Pattern SECRET_BEARER = Pattern.compile(
            "(?i)\\bBearer\\s+(?!\\$\\{)[A-Za-z0-9._~+/=-]{8,}");

    // token.<value with a digit> and the like, where the marker word is glued to the value by . - or _ (a name such as
    // JsonToken.START_OBJECT has no digit and is kept).
    private static final Pattern SECRET_GLUED = Pattern.compile(
            "((?i:(?<![A-Za-z])(?:token|secret|password|passwd|api[_-]?key)))([._-])(?!\\$\\{)(?=[A-Za-z0-9_~+/=-]*[0-9])"
                    + "[A-Za-z0-9_~+/=-]{8,}");

    // user:password@host in a URL
    private static final Pattern URL_USERINFO = Pattern.compile("(?<=://)[^/\\s@]+(?::[^/\\s@]*)?@");

    // Credentials with a recognisable shape of their own.
    private static final Pattern SECRET_SHAPES = Pattern.compile(
            "\\b(?:AKIA|ASIA)[0-9A-Z]{16}\\b"
                    + "|\\bgh[pousr]_[A-Za-z0-9]{36,}\\b"
                    + "|\\bxox[baprs]-[A-Za-z0-9-]{10,}"
                    + "|\\beyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}"
                    + "|\\bsk-[A-Za-z0-9_-]{20,}");

    private static final Pattern PRIVATE_KEY = Pattern.compile(
            "-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----");

    private static final String TERMS_PROPERTY = "jfr.mcp.redact.terms";

    private static final String TERMS_ENV = "JFR_MCP_REDACT_TERMS";

    private Redactor() {
    }

    public static String redact(String text) {
        return redactAll(text, List.of());
    }

    public static String redact(String text, RecordingIdentity identity) {
        if (identity == null) {
            return redact(text);
        }
        return redactAll(text, List.of(identity));
    }

    static String redact(String text, RecordingIdentity first, RecordingIdentity second) {
        List<RecordingIdentity> identities = new ArrayList<>(2);
        if (first != null) {
            identities.add(first);
        }
        if (second != null) {
            identities.add(second);
        }
        return redactAll(text, identities);
    }

    private static String redactAll(String text, List<RecordingIdentity> identities) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        List<String> homes = new ArrayList<>();
        List<String> names = new ArrayList<>();
        add(homes, System.getProperty("user.home"));
        add(names, System.getProperty("user.name"));
        if (identities != null) {
            for (RecordingIdentity identity : identities) {
                if (identity == null) {
                    continue;
                }
                add(homes, identity.home());
                add(names, identity.name());
            }
        }
        List<String> emails = new ArrayList<>();
        if (identities != null) {
            for (RecordingIdentity identity : identities) {
                if (identity == null) {
                    continue;
                }
                for (String email : identity.emails()) {
                    add(emails, email);
                }
            }
        }
        homes.sort(Comparator.comparingInt(String::length).reversed());
        String redacted = text;
        for (String home : homes) {
            redacted = replaceHome(redacted, home);
        }
        redacted = replaceGenericHomes(redacted);
        redacted = maskSecrets(redacted);
        if (redacted.indexOf('@') >= 0 || redacted.contains("%40")) {
            redacted = EMAIL.matcher(redacted).replaceAll(Matcher.quoteReplacement(EMAIL_TOKEN));
        }
        if (redacted.contains("_at_")) {
            redacted = EMAIL_AT_WORD.matcher(redacted).replaceAll(Matcher.quoteReplacement(EMAIL_TOKEN));
        }
        redacted = replaceSlugs(redacted, emails, EMAIL_TOKEN);
        redacted = EMAIL_SLUG.matcher(redacted).replaceAll(Matcher.quoteReplacement(EMAIL_TOKEN));
        names.sort(Comparator.comparingInt(String::length).reversed());
        redacted = replaceSlugs(redacted, names, USER_TOKEN);
        for (String name : names) {
            redacted = replaceUser(redacted, name);
        }
        redacted = replaceConfiguredTerms(redacted);
        return redacted;
    }

    /** Masks credentials: key=value pairs, bearer tokens, URL user info, private keys and well-known token shapes. */
    static String maskSecrets(String text) {
        // most texts hold none of the trigger words: one lower-cased copy and a few indexOf calls spare the regexes
        String lower = text.toLowerCase(Locale.ROOT);
        String masked = text;
        if (lower.contains("private key")) {
            masked = PRIVATE_KEY.matcher(masked).replaceAll(Matcher.quoteReplacement(SECRET_TOKEN));
        }
        if (lower.contains("://") && lower.indexOf('@') >= 0) {
            masked = URL_USERINFO.matcher(masked).replaceAll(Matcher.quoteReplacement(SECRET_TOKEN + "@"));
        }
        if (lower.contains("bearer")) {
            masked = SECRET_BEARER.matcher(masked).replaceAll(Matcher.quoteReplacement("Bearer " + SECRET_TOKEN));
        }
        if (containsAny(lower, "akia", "asia", "ghp_", "gho_", "ghu_", "ghs_", "ghr_", "xox", "eyj", "sk-")) {
            masked = SECRET_SHAPES.matcher(masked).replaceAll(Matcher.quoteReplacement(SECRET_TOKEN));
        }
        if (containsAny(lower, "key", "token", "secret", "auth", "pass", "pwd")) {
            masked = SECRET_PAIR.matcher(masked)
                    .replaceAll(match -> Matcher.quoteReplacement(match.group(1) + match.group(2) + SECRET_TOKEN));
            masked = SECRET_GLUED.matcher(masked)
                    .replaceAll(match -> Matcher.quoteReplacement(match.group(1) + match.group(2) + SECRET_TOKEN));
        }
        return masked;
    }

    private static boolean containsAny(String text, String... needles) {
        for (String needle : needles) {
            if (text.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    static List<String> emailsIn(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        Matcher matcher = EMAIL.matcher(text);
        List<String> found = new ArrayList<>();
        while (matcher.find()) {
            found.add(matcher.group());
            if (found.size() >= 8) {
                break;
            }
        }
        return found;
    }

    private static void add(List<String> values, String value) {
        if (value == null || value.isEmpty() || values.contains(value)) {
            return;
        }
        values.add(value);
    }

    private static String replaceHome(String text, String home) {
        String redacted = replaceLiteral(text, home, HOME_TOKEN, CASE_INSENSITIVE_PATHS);
        String forward = home.replace('\\', '/');
        String backward = home.replace('/', '\\');
        if (!forward.equals(home)) {
            redacted = replaceLiteral(redacted, forward, HOME_TOKEN, CASE_INSENSITIVE_PATHS);
        }
        if (!backward.equals(home) && !backward.equals(forward)) {
            redacted = replaceLiteral(redacted, backward, HOME_TOKEN, CASE_INSENSITIVE_PATHS);
        }
        return redacted;
    }

    private static String replaceGenericHomes(String text) {
        String redacted = WINDOWS_USERS_BACKSLASH.matcher(text).replaceAll(Matcher.quoteReplacement(HOME_TOKEN));
        redacted = WINDOWS_USERS_SLASH.matcher(redacted).replaceAll(Matcher.quoteReplacement(HOME_TOKEN));
        redacted = POSIX_HOME.matcher(redacted).replaceAll(Matcher.quoteReplacement(HOME_TOKEN));
        redacted = POSIX_USERS.matcher(redacted).replaceAll(Matcher.quoteReplacement(HOME_TOKEN));
        return redacted;
    }

    private static String replaceSlugs(String text, List<String> tokens, String replacement) {
        List<String> slugs = new ArrayList<>();
        for (String token : tokens) {
            add(slugs, slug(token));
        }
        slugs.sort(Comparator.comparingInt(String::length).reversed());
        String redacted = text;
        for (String slug : slugs) {
            redacted = replaceToken(redacted, slug, replacement, true);
        }
        return redacted;
    }

    private static String replaceConfiguredTerms(String text) {
        List<String> terms = configuredTerms();
        terms.sort(Comparator.comparingInt(String::length).reversed());
        String redacted = text;
        for (String term : terms) {
            String replacement = term.indexOf('@') >= 0 ? EMAIL_TOKEN : USER_TOKEN;
            redacted = replaceToken(redacted, term, replacement, true);
            String slug = slug(term);
            if (slug != null) {
                redacted = replaceToken(redacted, slug, replacement, true);
            }
        }
        return redacted;
    }

    private static List<String> configuredTerms() {
        Set<String> terms = new LinkedHashSet<>();
        addTerms(terms, System.getProperty(TERMS_PROPERTY));
        try {
            addTerms(terms, System.getenv(TERMS_ENV));
        } catch (SecurityException ignored) {
            // a locked-down process still redacts homes and recording identity
        }
        return new ArrayList<>(terms);
    }

    private static void addTerms(Set<String> terms, String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (trimmed.length() < 4 || trimmed.indexOf('$') >= 0) {
                continue;
            }
            terms.add(trimmed);
        }
    }

    private static String slug(String token) {
        if (token == null) {
            return null;
        }
        if (token.indexOf('@') < 0 && token.indexOf('.') < 0 && token.indexOf('_') < 0) {
            return null;
        }
        String slugged = token.replace('@', '-').replace('.', '-').replace('_', '-');
        if (slugged.equals(token) || slugged.length() < 8 || slugged.indexOf('-') < 0) {
            return null;
        }
        return slugged;
    }

    private static String replaceUser(String text, String user) {
        return replaceToken(text, user, USER_TOKEN, CASE_INSENSITIVE_PATHS);
    }

    private static String replaceToken(String text, String token, String replacement, boolean ignoreCase) {
        if (token == null || token.isEmpty()) {
            return text;
        }
        int flags = ignoreCase ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
        Pattern pattern = Pattern.compile(
                "(?<![A-Za-z0-9_])(?<!\\$\\{)" + Pattern.quote(token) + "(?![A-Za-z0-9_])", flags);
        Matcher matcher = pattern.matcher(text);
        StringBuilder out = new StringBuilder();
        int cursor = 0;
        while (matcher.find()) {
            if (insidePlaceholder(text, matcher.start())) {
                continue;
            }
            out.append(text, cursor, matcher.start());
            out.append(replacement);
            cursor = matcher.end();
        }
        if (cursor == 0) {
            return text;
        }
        out.append(text, cursor, text.length());
        return out.toString();
    }

    // A second pass must not rewrite ${user.home} when the account name is "home" or "user".
    private static boolean insidePlaceholder(String text, int index) {
        int open = text.lastIndexOf("${", index);
        if (open < 0) {
            return false;
        }
        int close = text.indexOf('}', open + 2);
        return close >= index;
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
