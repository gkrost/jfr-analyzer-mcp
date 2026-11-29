package id.mahaat.jfranalyzer;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.jboss.logging.Logger;
import org.openjdk.jmc.common.item.IItemCollection;
import org.openjdk.jmc.common.unit.IQuantity;
import org.openjdk.jmc.flightrecorder.rules.IResult;
import org.openjdk.jmc.flightrecorder.rules.IRule;
import org.openjdk.jmc.flightrecorder.rules.ResultToolkit;
import org.openjdk.jmc.flightrecorder.rules.RuleRegistry;
import org.openjdk.jmc.flightrecorder.rules.Severity;
import org.openjdk.jmc.flightrecorder.rules.TypedResult;
import org.openjdk.jmc.flightrecorder.rules.util.RulesToolkit;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import id.mahaat.jfranalyzer.query.JfrQueryService;
import id.mahaat.jfranalyzer.query.RecordingCache;

@Singleton
public class JfrAnalysisService {

    private static final Logger LOG = Logger.getLogger(JfrAnalysisService.class);

    private static final int DEFAULT_EVIDENCE_TOP = 5;

    private static final Set<String> SIGNAL_RULES = Set.of(
            "Exceptions",
            "Allocations.class",
            "Allocations.thread",
            "LongGcPause");

    private static final Pattern SIGNAL_NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");

    private final RecordingCache<RecordingSource.Loaded> recordings;

    private final JfrQueryService queries;

    public JfrAnalysisService() {
        this(new RecordingCache<>());
    }

    @Inject
    public JfrAnalysisService(RecordingStore store) {
        this(store.cache());
    }

    JfrAnalysisService(RecordingCache<RecordingSource.Loaded> recordings) {
        this.recordings = recordings;
        this.queries = new JfrQueryService(recordings);
    }

    // JMC 9.1.1 Severity.getLimit(): WARNING=75, INFO=25, OK=0, NA=-1, IGNORE=-3.
    // Enum ordinal is NA, OK, INFO, WARNING, IGNORE and is not used; IGNORE would sort as most severe.
    private static final Comparator<Kept> KEPT_ORDER = Comparator
            .comparingDouble(Kept::severityLimit).reversed()
            .thenComparing(Comparator.comparingDouble(Kept::scoreSort).reversed())
            .thenComparing(Kept::ruleId);

    public IItemCollection loadRecording(String filePath) throws RecordingProblem {
        return openRecording(filePath).items();
    }

    public RecordingSource.Loaded openRecording(String filePath) throws RecordingProblem {
        if (filePath == null) {
            return RecordingSource.load(filePath);
        }
        final RecordingCache.Key key;
        try {
            key = RecordingSource.cacheKey(Path.of(filePath));
        } catch (RecordingProblem | InvalidPathException exception) {
            return RecordingSource.load(filePath);
        }
        try {
            return recordings.load(key, () -> {
                try {
                    return RecordingSource.load(filePath);
                } catch (RecordingProblem problem) {
                    throw new CachedLoadFailed(problem);
                }
            });
        } catch (CachedLoadFailed failed) {
            throw failed.problem();
        }
    }

    public String getFullReport(IItemCollection items) throws RecordingProblem {
        return report(items, List.of(), null, null, null, null, null, null, null, null, null);
    }

    public String getFullReport(IItemCollection items, String minSeverity, Boolean includeIgnored, Boolean compact,
            Boolean redact) throws RecordingProblem {
        return report(items, List.of(), minSeverity, includeIgnored, compact, redact, null, null, null, null, null);
    }

    public String report(IItemCollection items, List<String> warnings, String minSeverity, Boolean includeIgnored,
            Boolean compact, Boolean redact, Long fromMillis, Long toMillis, String format, Integer evidenceTop,
            Integer maxChars) throws RecordingProblem {
        return report(items, warnings, minSeverity, includeIgnored, compact, redact, fromMillis, toMillis, format,
                evidenceTop, maxChars, null, null);
    }

    public String report(IItemCollection items, List<String> warnings, String minSeverity, Boolean includeIgnored,
            Boolean compact, Boolean redact, Long fromMillis, Long toMillis, String format, Integer evidenceTop,
            Integer maxChars, String from, String to) throws RecordingProblem {
        Severity minimum = parseMinSeverity(minSeverity);
        boolean includeIgnoredResults = Boolean.TRUE.equals(includeIgnored);
        boolean compactReport = compact == null || compact;
        boolean redactReport = redact == null || redact;
        int resolvedEvidence = evidenceTop == null ? DEFAULT_EVIDENCE_TOP : evidenceTop.intValue();
        if (resolvedEvidence < 0 || resolvedEvidence > 100) {
            throw new RecordingProblem("evidenceTop must be between 0 and 100");
        }
        if (maxChars != null && maxChars.intValue() < 1) {
            throw new RecordingProblem("maxChars must be at least 1");
        }
        String resolvedFormat = format == null || format.isBlank() ? "text" : format.trim().toLowerCase(Locale.ROOT);
        if (!"text".equals(resolvedFormat) && !"json".equals(resolvedFormat)) {
            throw new RecordingProblem("Unknown format '" + format + "'. Expected text or json.");
        }
        TimeBound.Window bounds = TimeBound.resolve(fromMillis, from, toMillis, to, queries.spanMillis(items));
        IItemCollection windowed = RecordingWindow.apply(items, bounds.fromMillis(), bounds.toMillis());
        List<Evaluation> evaluations = captureAll(windowed);
        List<ReportRow> rows = select(evaluations, minimum, includeIgnoredResults, compactReport, windowed,
                resolvedEvidence);
        List<String> safeWarnings = warnings == null ? List.of() : warnings;
        boolean jsonFormat = "json".equals(resolvedFormat);
        // redact first, then cut: a line cut inside an address or a home path is half-visible and no rule recognises it
        String rendered = jsonFormat
                ? ReportJson.render(safeWarnings, rows, maxChars)
                : renderText(safeWarnings, rows, signalLines(evaluations, minimum), compactReport,
                        redactReport ? null : maxChars);
        if (redactReport) {
            rendered = Redactor.redact(rendered, RecordingIdentity.from(windowed));
            if (!jsonFormat) {
                rendered = truncate(rendered, maxChars);
            }
        }
        return rendered;
    }

    public List<RuleSnapshot> snapshots(IItemCollection items, String minSeverity) throws RecordingProblem {
        IItemCollection windowed = items;
        List<ReportRow> rows = select(captureAll(windowed), parseMinSeverity(minSeverity), false, true, null, 0);
        List<RuleSnapshot> snapshots = new ArrayList<>(rows.size());
        for (ReportRow row : rows) {
            if ("ERROR".equals(row.severity)) {
                continue;
            }
            snapshots.add(new RuleSnapshot(row.id, row.severity, row.score, row.summary));
        }
        return snapshots;
    }

    static Severity parseMinSeverity(String minSeverity) throws RecordingProblem {
        if (minSeverity == null || minSeverity.isBlank()) {
            return Severity.INFO;
        }
        String normalized = minSeverity.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "WARNING" -> Severity.WARNING;
            case "INFO" -> Severity.INFO;
            case "OK" -> Severity.OK;
            default -> throw new RecordingProblem(
                    "Unknown minSeverity '" + minSeverity + "'. Expected WARNING, INFO, or OK.");
        };
    }

    /**
     * NA and IGNORE sit below OK on {@link Severity#getLimit()}, so a WARNING/INFO/OK threshold never keeps them.
     * {@code includeIgnored} is what shows them.
     */
    static boolean includeResult(Severity severity, Severity minimum, boolean includeIgnored) {
        if (severity == null || minimum == null) {
            return false;
        }
        if (severity == Severity.NA || severity == Severity.IGNORE) {
            return includeIgnored;
        }
        return severity.getLimit() >= minimum.getLimit();
    }

    static RecordingProblem toProblem(Throwable failure) {
        return RecordingSource.toProblem(failure);
    }

    static String renderEvaluation(IRule rule, Future<IResult> future, boolean compact) {
        Evaluation evaluation = capture(rule, future);
        if (evaluation.failure != null) {
            return formatFailureLine(evaluation.rule, evaluation.failure);
        }
        if (evaluation.result == null) {
            return "";
        }
        return formatResult(evaluation.rule, evaluation.result, compact);
    }

    static String formatResult(IRule rule, IResult result, boolean compact) {
        Severity severity = result.getSeverity();
        String severityName = severity == null ? "NA" : severity.name();
        String score = formatScore(readScore(rule, result));
        String id = ruleId(rule);
        String name = ruleName(rule);
        String summary = cleanText(ResultToolkit.populateMessage(result, result.getSummary(), false));
        if (compact) {
            return "[" + severityName + "] score=" + score + " " + id + " | " + name + " | " + oneLine(summary);
        }
        StringBuilder block = new StringBuilder();
        block.append("Rule Id: ").append(id).append('\n');
        block.append("Rule Name: ").append(name).append('\n');
        block.append("Severity: ").append(severityName).append('\n');
        block.append("Score: ").append(score);
        appendField(block, "Summary", summary);
        appendField(block, "Explanation", cleanText(ResultToolkit.populateMessage(result, result.getExplanation(), false)));
        appendField(block, "Solution", cleanText(ResultToolkit.populateMessage(result, result.getSolution(), false)));
        return block.toString();
    }

    static String renderEvaluations(List<Evaluation> evaluations, Severity minimum, boolean includeIgnored,
            boolean compact, boolean redact) {
        List<Kept> kept = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        if (evaluations != null) {
            for (Evaluation evaluation : evaluations) {
                if (evaluation == null) {
                    continue;
                }
                if (evaluation.failure != null) {
                    failures.add(formatFailureLine(evaluation.rule, evaluation.failure));
                    continue;
                }
                IResult result = evaluation.result;
                if (result == null || !includeResult(result.getSeverity(), minimum, includeIgnored)) {
                    continue;
                }
                Double score = readScore(evaluation.rule, result);
                kept.add(new Kept(
                        severityLimit(result.getSeverity()),
                        score == null ? Double.NEGATIVE_INFINITY : score,
                        ruleId(evaluation.rule),
                        formatResult(evaluation.rule, result, compact)));
            }
        }
        kept.sort(KEPT_ORDER);
        failures.sort(String::compareTo);
        List<String> blocks = new ArrayList<>(kept.size() + failures.size());
        for (Kept keptResult : kept) {
            blocks.add(keptResult.text);
        }
        blocks.addAll(failures);
        String separator = compact ? "\n" : "\n\n";
        String report = String.join(separator, blocks);
        if (redact) {
            report = Redactor.redact(report);
        }
        return report;
    }

    private List<Evaluation> captureAll(IItemCollection items) {
        Map<IRule, Future<IResult>> resultFutures = RulesToolkit.evaluateParallel(RuleRegistry.getRules(), items, null, 0);
        List<Evaluation> evaluations = new ArrayList<>(resultFutures.size());
        for (Map.Entry<IRule, Future<IResult>> entry : resultFutures.entrySet()) {
            evaluations.add(capture(entry.getKey(), entry.getValue()));
        }
        return evaluations;
    }

    static Evaluation capture(IRule rule, Future<IResult> future) {
        try {
            return Evaluation.success(rule, future.get());
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            LOG.error("Rule evaluation failed: " + ruleId(rule), e);
            return Evaluation.failed(rule, e);
        }
    }

    private List<ReportRow> select(List<Evaluation> evaluations, Severity minimum, boolean includeIgnored,
            boolean compact, IItemCollection items, int evidenceTop) {
        List<ReportRow> rows = new ArrayList<>();
        if (evaluations == null) {
            return rows;
        }
        List<ReportRow> failures = new ArrayList<>();
        for (Evaluation evaluation : evaluations) {
            if (evaluation == null) {
                continue;
            }
            if (evaluation.failure != null) {
                failures.add(new ReportRow("ERROR", null, ruleId(evaluation.rule), ruleName(evaluation.rule),
                        "rule evaluation failed: " + simpleName(unwrap(evaluation.failure)),
                        formatFailureLine(evaluation.rule, evaluation.failure), List.of()));
                continue;
            }
            IResult result = evaluation.result;
            if (result == null || !includeResult(result.getSeverity(), minimum, includeIgnored)) {
                continue;
            }
            Severity severity = result.getSeverity();
            Double score = readScore(evaluation.rule, result);
            String summary = cleanText(ResultToolkit.populateMessage(result, result.getSummary(), false));
            List<String> evidence = List.of();
            if (evidenceTop > 0 && severity != null && severity.getLimit() >= Severity.INFO.getLimit()) {
                evidence = RuleEvidence.lines(queries, items, ruleId(evaluation.rule), evidenceTop);
            }
            String text = formatResult(evaluation.rule, result, compact);
            if (!evidence.isEmpty()) {
                text = text + "\n" + String.join("\n", evidence);
            }
            rows.add(new ReportRow(severity == null ? "NA" : severity.name(), score, ruleId(evaluation.rule),
                    ruleName(evaluation.rule), oneLine(summary), text, evidence));
        }
        rows.sort(Comparator
                .comparingDouble((ReportRow row) -> row.severityLimit()).reversed()
                .thenComparing(Comparator.comparingDouble((ReportRow row) -> row.scoreSort()).reversed())
                .thenComparing(row -> row.id));
        failures.sort(Comparator.comparing(row -> row.id));
        rows.addAll(failures);
        return rows;
    }

    static List<String> signalLines(List<Evaluation> evaluations, Severity minimum) {
        if (evaluations == null || minimum == null || minimum.getLimit() <= Severity.OK.getLimit()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        for (Evaluation evaluation : evaluations) {
            if (evaluation == null || evaluation.failure != null || evaluation.result == null) {
                continue;
            }
            if (evaluation.result.getSeverity() != Severity.OK) {
                continue;
            }
            String id = ruleId(evaluation.rule);
            if (!SIGNAL_RULES.contains(id)) {
                continue;
            }
            String summary = cleanText(ResultToolkit.populateMessage(evaluation.result, evaluation.result.getSummary(),
                    false));
            if (!notable(summary)) {
                continue;
            }
            lines.add("  " + formatResult(evaluation.rule, evaluation.result, true));
        }
        lines.sort(String::compareTo);
        return lines;
    }

    private static boolean notable(String summary) {
        Matcher matcher = SIGNAL_NUMBER.matcher(summary);
        while (matcher.find()) {
            try {
                if (Double.parseDouble(matcher.group()) > 0.0d) {
                    return true;
                }
            } catch (NumberFormatException ignored) {
                // skip a token that is not a measured value
            }
        }
        return false;
    }

    private static String renderText(List<String> warnings, List<ReportRow> rows, List<String> signals, boolean compact,
            Integer maxChars) {
        List<String> blocks = new ArrayList<>();
        for (String warning : warnings) {
            if (warning != null && !warning.isBlank()) {
                blocks.add("warning: " + warning);
            }
        }
        for (ReportRow row : rows) {
            blocks.add(row.text);
        }
        if (signals != null && !signals.isEmpty()) {
            blocks.add("signals:");
            blocks.addAll(signals);
        }
        String separator = compact ? "\n" : "\n\n";
        return truncate(String.join(separator, blocks), maxChars);
    }

    /** Cuts the report to maxChars with a marker; runs after redaction so a cut cannot split a real value. */
    static String truncate(String report, Integer maxChars) {
        if (maxChars == null || report.length() <= maxChars.intValue()) {
            return report;
        }
        int budget = Math.max(0, maxChars.intValue() - "\n... truncated".length());
        return report.substring(0, Math.min(budget, report.length())) + "\n... truncated";
    }

    private static Throwable unwrap(Throwable failure) {
        if (failure instanceof ExecutionException && failure.getCause() != null) {
            return failure.getCause();
        }
        return failure;
    }

    private static void appendField(StringBuilder block, String label, String value) {
        if (value.isEmpty()) {
            return;
        }
        block.append('\n').append(label).append(": ").append(value);
    }

    private static String cleanText(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || "null".equals(trimmed)) {
            return "";
        }
        return trimmed;
    }

    private static String oneLine(String text) {
        return text.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ');
    }

    static Double readScore(IRule rule, IResult result) {
        if (result == null) {
            return null;
        }
        IRule source = result.getRule() != null ? result.getRule() : rule;
        if (source == null || source.getResults() == null) {
            return null;
        }
        boolean supportsScore = false;
        for (TypedResult<?> typed : source.getResults()) {
            if (typed != null && TypedResult.SCORE.getIdentifier().equals(typed.getIdentifier())) {
                supportsScore = true;
                break;
            }
        }
        if (!supportsScore) {
            return null;
        }
        try {
            Object value = result.getResult(TypedResult.SCORE);
            if (value instanceof IQuantity quantity) {
                double number = quantity.doubleValue();
                return Double.isNaN(number) ? null : number;
            }
            if (value instanceof Number number) {
                double primitive = number.doubleValue();
                return Double.isNaN(primitive) ? null : primitive;
            }
        } catch (RuntimeException e) {
            return null;
        }
        return null;
    }

    private static String formatScore(Double score) {
        if (score == null || score.isNaN() || score.isInfinite()) {
            return "-";
        }
        double value = score;
        if (value == Math.rint(value) && Math.abs(value) < 1.0e15d) {
            return Long.toString(Math.round(value));
        }
        return Double.toString(value);
    }

    private static String formatFailureLine(IRule rule, Throwable failure) {
        Throwable reported = failure;
        if (reported instanceof ExecutionException && reported.getCause() != null) {
            reported = reported.getCause();
        }
        return "[ERROR] score=- " + ruleId(rule) + " | " + ruleName(rule) + " | rule evaluation failed: "
                + simpleName(reported);
    }

    private static String simpleName(Throwable failure) {
        if (failure == null) {
            return "Exception";
        }
        String name = failure.getClass().getSimpleName();
        return name == null || name.isEmpty() ? failure.getClass().getName() : name;
    }

    private static double severityLimit(Severity severity) {
        return severity == null ? Double.NEGATIVE_INFINITY : severity.getLimit();
    }

    private static String ruleId(IRule rule) {
        if (rule == null || rule.getId() == null) {
            return "";
        }
        return rule.getId();
    }

    private static String ruleName(IRule rule) {
        if (rule == null || rule.getName() == null) {
            return "";
        }
        return rule.getName();
    }

    static final class Evaluation {
        final IRule rule;
        final IResult result;
        final Throwable failure;

        private Evaluation(IRule rule, IResult result, Throwable failure) {
            this.rule = rule;
            this.result = result;
            this.failure = failure;
        }

        static Evaluation success(IRule rule, IResult result) {
            return new Evaluation(rule, result, null);
        }

        static Evaluation failed(IRule rule, Throwable failure) {
            return new Evaluation(rule, null, failure);
        }
    }

    private record Kept(double severityLimit, double scoreSort, String ruleId, String text) {
    }

    record ReportRow(String severity, Double score, String id, String name, String summary, String text,
            List<String> evidence) {

        private double severityLimit() {
            if (severity == null || "ERROR".equals(severity)) {
                return Double.NEGATIVE_INFINITY;
            }
            try {
                return Severity.valueOf(severity).getLimit();
            } catch (IllegalArgumentException exception) {
                return Double.NEGATIVE_INFINITY;
            }
        }

        private double scoreSort() {
            return score == null ? Double.NEGATIVE_INFINITY : score.doubleValue();
        }
    }

    public record RuleSnapshot(String id, String severity, Double score, String summary) {
    }

    private static final class CachedLoadFailed extends RuntimeException {
        private CachedLoadFailed(RecordingProblem problem) {
            super(problem.getMessage(), problem);
        }

        private RecordingProblem problem() {
            return (RecordingProblem) getCause();
        }
    }
}
