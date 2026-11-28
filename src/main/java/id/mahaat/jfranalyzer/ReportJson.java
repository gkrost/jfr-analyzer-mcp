package id.mahaat.jfranalyzer;

import java.util.List;

/**
 * Compact JSON for one rule report. Drops evidence, then summaries, to stay inside maxChars.
 */
final class ReportJson {

    private ReportJson() {
    }

    static String render(List<String> warnings, List<JfrAnalysisService.ReportRow> rows, Integer maxChars) {
        String full = document(warnings, rows, true, true, false);
        if (maxChars == null || full.length() <= maxChars.intValue()) {
            return full;
        }
        String withoutEvidence = document(warnings, rows, false, true, false);
        if (withoutEvidence.length() <= maxChars.intValue()) {
            return withoutEvidence;
        }
        String withoutSummaries = document(warnings, rows, false, false, false);
        if (withoutSummaries.length() <= maxChars.intValue()) {
            return withoutSummaries;
        }
        String truncated = document(warnings, List.of(), false, false, true);
        if (truncated.length() <= maxChars.intValue()) {
            return truncated;
        }
        return "{\"truncated\":true}";
    }

    private static String document(List<String> warnings, List<JfrAnalysisService.ReportRow> rows, boolean evidence,
            boolean summaries, boolean truncated) {
        StringBuilder builder = new StringBuilder();
        builder.append('{');
        if (truncated) {
            builder.append("\"truncated\":true,");
        }
        builder.append("\"warnings\":[");
        for (int index = 0; index < warnings.size(); index++) {
            if (index > 0) {
                builder.append(',');
            }
            builder.append(quote(warnings.get(index)));
        }
        builder.append("],\"rules\":[");
        for (int index = 0; index < rows.size(); index++) {
            if (index > 0) {
                builder.append(',');
            }
            appendRule(builder, rows.get(index), evidence, summaries);
        }
        builder.append("]}");
        return builder.toString();
    }

    private static void appendRule(StringBuilder builder, JfrAnalysisService.ReportRow row, boolean evidence,
            boolean summaries) {
        builder.append("{\"id\":").append(quote(row.id()));
        builder.append(",\"name\":").append(quote(row.name()));
        builder.append(",\"severity\":").append(quote(row.severity()));
        builder.append(",\"score\":");
        if (row.score() == null) {
            builder.append("null");
        } else {
            builder.append(formatScore(row.score().doubleValue()));
        }
        builder.append(",\"summary\":").append(quote(summaries ? row.summary() : ""));
        builder.append(",\"evidence\":[");
        List<String> lines = evidence ? row.evidence() : List.of();
        for (int index = 0; index < lines.size(); index++) {
            if (index > 0) {
                builder.append(',');
            }
            builder.append(quote(lines.get(index)));
        }
        builder.append("]}");
    }

    private static String formatScore(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return "null";
        }
        if (value == Math.rint(value) && Math.abs(value) < 1.0e15d) {
            return Long.toString(Math.round(value));
        }
        return Double.toString(value);
    }

    static String quote(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder builder = new StringBuilder(value.length() + 2);
        builder.append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"' -> builder.append("\\\"");
                case '\\' -> builder.append("\\\\");
                case '\n' -> builder.append("\\n");
                case '\r' -> builder.append("\\r");
                case '\t' -> builder.append("\\t");
                default -> {
                    if (character < 0x20) {
                        builder.append(String.format("\\u%04x", Integer.valueOf(character)));
                    } else {
                        builder.append(character);
                    }
                }
            }
        }
        builder.append('"');
        return builder.toString();
    }
}
