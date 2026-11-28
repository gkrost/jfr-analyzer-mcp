package id.mahaat.jfranalyzer.query;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Which stack frames a grouping keeps. {@code app} drops JDK and common library frames.
 * {@code all} keeps every frame. Include prefixes are kept anyway. Exclude prefixes are dropped anyway.
 */
final class FramePolicy {

    private static final String[] JDK_PREFIXES = {
            "java.",
            "javax.",
            "jdk.",
            "sun.",
            "com.sun.",
            "org.openjdk."
    };

    private static final String[] LIBRARY_PREFIXES = {
            "kotlin.",
            "kotlinx.coroutines.",
            "okhttp3.",
            "okio.",
            "io.ktor.",
            "org.sqlite."
    };

    private final boolean allFrames;

    private final List<String> include;

    private final List<String> exclude;

    private FramePolicy(boolean allFrames, List<String> include, List<String> exclude) {
        this.allFrames = allFrames;
        this.include = include;
        this.exclude = exclude;
    }

    static FramePolicy parse(String frames, String includePrefixes, String excludePrefixes) {
        String mode = frames == null || frames.isBlank() ? "app" : frames.trim().toLowerCase(Locale.ROOT);
        if (!"app".equals(mode) && !"all".equals(mode)) {
            throw new JfrQueryService.QueryException("Unknown frames: " + frames + " (expected app or all)");
        }
        return new FramePolicy("all".equals(mode), prefixes(includePrefixes), prefixes(excludePrefixes));
    }

    boolean keep(String typeName) {
        String name = simpleName(typeName);
        if (name == null) {
            return false;
        }
        if (startsWithAny(name, include)) {
            return true;
        }
        if (startsWithAny(name, exclude)) {
            return false;
        }
        if (allFrames) {
            return true;
        }
        if (startsWithAny(name, JDK_PREFIXES) || startsWithAny(name, LIBRARY_PREFIXES)) {
            return false;
        }
        return true;
    }

    private static String simpleName(String typeName) {
        if (typeName == null || typeName.isBlank()) {
            return null;
        }
        String normalized = typeName.replace('/', '.');
        int array = 0;
        while (array < normalized.length() && normalized.charAt(array) == '[') {
            array++;
        }
        if (array > 0 && array < normalized.length() && normalized.charAt(array) == 'L') {
            int end = normalized.indexOf(';', array);
            String className = end < 0 ? normalized.substring(array + 1) : normalized.substring(array + 1, end);
            return className.isBlank() ? null : className;
        }
        return normalized;
    }

    private static List<String> prefixes(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> parsed = new ArrayList<>();
        for (String part : text.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (!trimmed.endsWith(".")) {
                trimmed = trimmed + ".";
            }
            parsed.add(trimmed);
        }
        return List.copyOf(parsed);
    }

    private static boolean startsWithAny(String name, String[] prefixes) {
        for (String prefix : prefixes) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean startsWithAny(String name, List<String> prefixes) {
        for (String prefix : prefixes) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
