package id.mahaat.jfranalyzer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import jakarta.inject.Singleton;

import id.mahaat.jfranalyzer.query.JfrQueryService;

/**
 * Rule and per-hour event-rate deltas between two recordings.
 */
@Singleton
public class CompareService {

    private static final int MAX_RATE_ROWS = 15;

    private static final long MIN_SPAN_MILLIS = 1000L;

    private final JfrAnalysisService analysisService;
    private final JfrQueryService queryService;

    public CompareService(JfrAnalysisService analysisService, JfrQueryService queryService) {
        this.analysisService = analysisService;
        this.queryService = queryService;
    }

    public String compare(String firstPath, String secondPath, String minSeverity, Long fromMillis, Long toMillis,
            Boolean redact) throws RecordingProblem {
        return compare(firstPath, secondPath, minSeverity, fromMillis, toMillis, redact, null, null);
    }

    public String compare(String firstPath, String secondPath, String minSeverity, Long fromMillis, Long toMillis,
            Boolean redact, String from, String to) throws RecordingProblem {
        RecordingSource.Loaded first = analysisService.openRecording(firstPath);
        RecordingSource.Loaded second = analysisService.openRecording(secondPath);
        IItemWindow left = window(first, fromMillis, toMillis, from, to);
        IItemWindow right = window(second, fromMillis, toMillis, from, to);
        List<JfrAnalysisService.RuleSnapshot> leftRules = analysisService.snapshots(left.items, minSeverity);
        List<JfrAnalysisService.RuleSnapshot> rightRules = analysisService.snapshots(right.items, minSeverity);
        StringBuilder builder = new StringBuilder();
        appendWarnings(builder, "first", first.warnings());
        appendWarnings(builder, "second", second.warnings());
        builder.append("spanMillis\t").append(spanText(left.span)).append('\t').append(spanText(right.span)).append('\n');
        builder.append("rules:\n");
        List<String> ruleLines = ruleDeltas(leftRules, rightRules);
        if (ruleLines.isEmpty()) {
            builder.append("none\n");
        } else {
            for (String line : ruleLines) {
                builder.append(line).append('\n');
            }
        }
        builder.append("eventsPerHour:\n");
        List<String> rateLines = rateDeltas(queryService.formatEventTypes(left.items), queryService.formatEventTypes(right.items),
                left.span, right.span);
        if (rateLines.isEmpty()) {
            builder.append("none\n");
        } else {
            for (String line : rateLines) {
                builder.append(line).append('\n');
            }
        }
        String text = builder.toString();
        if (redact == null || redact.booleanValue()) {
            text = Redactor.redact(text, RecordingIdentity.from(first.items()), RecordingIdentity.from(second.items()));
        }
        return text;
    }

    private IItemWindow window(RecordingSource.Loaded loaded, Long fromMillis, Long toMillis, String from, String to)
            throws RecordingProblem {
        TimeBound.Window bounds = TimeBound.resolve(fromMillis, from, toMillis, to, queryService.spanMillis(loaded.items()));
        org.openjdk.jmc.common.item.IItemCollection items = RecordingWindow.apply(loaded.items(), bounds.fromMillis(),
                bounds.toMillis());
        return new IItemWindow(items, queryService.spanMillis(items));
    }

    private static void appendWarnings(StringBuilder builder, String label, List<String> warnings) {
        for (String warning : warnings) {
            builder.append("warning: ").append(label).append(": ").append(warning).append('\n');
        }
    }

    private static List<String> ruleDeltas(List<JfrAnalysisService.RuleSnapshot> left,
            List<JfrAnalysisService.RuleSnapshot> right) {
        Map<String, JfrAnalysisService.RuleSnapshot> rightById = new HashMap<>();
        for (JfrAnalysisService.RuleSnapshot snapshot : right) {
            rightById.put(snapshot.id(), snapshot);
        }
        List<String> lines = new ArrayList<>();
        Map<String, Boolean> seen = new HashMap<>();
        for (JfrAnalysisService.RuleSnapshot snapshot : left) {
            seen.put(snapshot.id(), Boolean.TRUE);
            JfrAnalysisService.RuleSnapshot other = rightById.get(snapshot.id());
            if (other == null) {
                lines.add(snapshot.id() + "\t" + snapshot.severity() + "\t" + score(snapshot.score()) + "\t-\t-");
                continue;
            }
            if (!snapshot.severity().equals(other.severity()) || !sameScore(snapshot.score(), other.score())) {
                lines.add(snapshot.id() + "\t" + snapshot.severity() + "\t" + score(snapshot.score()) + "\t"
                        + other.severity() + "\t" + score(other.score()));
            }
        }
        for (JfrAnalysisService.RuleSnapshot snapshot : right) {
            if (seen.containsKey(snapshot.id())) {
                continue;
            }
            lines.add(snapshot.id() + "\t-\t-\t" + snapshot.severity() + "\t" + score(snapshot.score()));
        }
        lines.sort(Comparator.naturalOrder());
        return lines;
    }

    private static List<String> rateDeltas(String leftTypes, String rightTypes, long[] leftSpan, long[] rightSpan) {
        Map<String, Long> left = counts(leftTypes);
        Map<String, Long> right = counts(rightTypes);
        double leftHours = hours(leftSpan);
        double rightHours = hours(rightSpan);
        List<Rate> rates = new ArrayList<>();
        for (String type : union(left, right)) {
            double leftRate = perHour(left.getOrDefault(type, Long.valueOf(0L)).longValue(), leftHours);
            double rightRate = perHour(right.getOrDefault(type, Long.valueOf(0L)).longValue(), rightHours);
            double delta = rightRate - leftRate;
            if (delta == 0.0d) {
                continue;
            }
            rates.add(new Rate(type, leftRate, rightRate, delta));
        }
        rates.sort(Comparator.comparingDouble((Rate rate) -> Math.abs(rate.delta)).reversed().thenComparing(rate -> rate.type));
        List<String> lines = new ArrayList<>();
        int limit = Math.min(MAX_RATE_ROWS, rates.size());
        for (int index = 0; index < limit; index++) {
            Rate rate = rates.get(index);
            lines.add(rate.type + "\t" + formatRate(rate.left) + "\t" + formatRate(rate.right) + "\t"
                    + formatRate(rate.delta));
        }
        return lines;
    }

    private static double hours(long[] span) {
        if (span == null) {
            return MIN_SPAN_MILLIS / 3_600_000.0d;
        }
        long width = Math.max(MIN_SPAN_MILLIS, span[1] - span[0]);
        return width / 3_600_000.0d;
    }

    private static double perHour(long count, double hours) {
        if (hours <= 0.0d) {
            return 0.0d;
        }
        return count / hours;
    }

    private static Map<String, Long> counts(String eventTypes) {
        Map<String, Long> counts = new HashMap<>();
        for (String line : eventTypes.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            String[] parts = line.split("\t", 2);
            if (parts.length == 2 && isCount(parts[0])) {
                counts.put(parts[1], Long.valueOf(parts[0]));
            }
        }
        return counts;
    }

    private static boolean isCount(String text) {
        if (text.isEmpty()) {
            return false;
        }
        for (int index = 0; index < text.length(); index++) {
            if (!Character.isDigit(text.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    private static List<String> union(Map<String, Long> left, Map<String, Long> right) {
        Map<String, Boolean> names = new HashMap<>();
        for (String name : left.keySet()) {
            names.put(name, Boolean.TRUE);
        }
        for (String name : right.keySet()) {
            names.put(name, Boolean.TRUE);
        }
        return new ArrayList<>(names.keySet());
    }

    private static boolean sameScore(Double left, Double right) {
        if (left == null || right == null) {
            return left == null && right == null;
        }
        return Double.compare(left.doubleValue(), right.doubleValue()) == 0;
    }

    private static String score(Double value) {
        if (value == null) {
            return "-";
        }
        double number = value.doubleValue();
        if (number == Math.rint(number) && Math.abs(number) < 1.0e15d) {
            return Long.toString(Math.round(number));
        }
        return Double.toString(number);
    }

    private static String spanText(long[] span) {
        if (span == null) {
            return "unknown";
        }
        return Long.toString(Math.max(0L, span[1] - span[0]));
    }

    private static String formatRate(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return "0";
        }
        double rounded = Math.rint(value);
        if (Double.compare(rounded, value) == 0 && Math.abs(rounded) < 1.0e15d) {
            return Long.toString((long) rounded);
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private record IItemWindow(org.openjdk.jmc.common.item.IItemCollection items, long[] span) {
    }

    private record Rate(String type, double left, double right, double delta) {
    }
}
