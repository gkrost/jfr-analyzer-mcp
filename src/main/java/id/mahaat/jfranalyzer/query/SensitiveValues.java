package id.mahaat.jfranalyzer.query;

/**
 * Exact JFR type id and field name pairs whose values are withheld unless the caller opts in.
 * A null includeSensitive flag withholds.
 */
public final class SensitiveValues {

    public static final String WITHHELD = "<withheld>";

    private SensitiveValues() {
    }

    public static boolean isSensitive(String typeId, String fieldName) {
        if (typeId == null || fieldName == null) {
            return false;
        }
        return switch (typeId) {
            case "jdk.InitialEnvironmentVariable", "jdk.InitialSystemProperty" -> "value".equals(fieldName);
            case "jdk.SystemProcess" -> "commandLine".equals(fieldName);
            case "jdk.JVMInformation" -> "jvmArguments".equals(fieldName)
                    || "javaArguments".equals(fieldName)
                    || "jvmArgs".equals(fieldName);
            default -> false;
        };
    }

    public static boolean withhold(String typeId, String fieldName, Boolean includeSensitive) {
        return !Boolean.TRUE.equals(includeSensitive) && isSensitive(typeId, fieldName);
    }

    public static String render(String typeId, String fieldName, String rendered, Boolean includeSensitive) {
        if (withhold(typeId, fieldName, includeSensitive)) {
            return WITHHELD;
        }
        return rendered;
    }

    public static void rejectTimeseries(String typeId, String fieldName, Boolean includeSensitive) {
        if (withhold(typeId, fieldName, includeSensitive)) {
            throw new JfrQueryService.QueryException(
                    "Field is sensitive; pass includeSensitive=true to include it");
        }
    }
}
