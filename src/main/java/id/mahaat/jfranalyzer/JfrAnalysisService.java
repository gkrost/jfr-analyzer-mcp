package id.mahaat.jfranalyzer;

import jakarta.inject.Singleton;
import org.jboss.logging.Logger;
import org.openjdk.jmc.common.item.IItemCollection;
import org.openjdk.jmc.common.unit.IQuantity;
import org.openjdk.jmc.flightrecorder.JfrLoaderToolkit;
import org.openjdk.jmc.flightrecorder.rules.IResult;
import org.openjdk.jmc.flightrecorder.rules.IRule;
import org.openjdk.jmc.flightrecorder.rules.ResultToolkit;
import org.openjdk.jmc.flightrecorder.rules.RuleRegistry;
import org.openjdk.jmc.flightrecorder.rules.Severity;
import org.openjdk.jmc.flightrecorder.rules.TypedResult;
import org.openjdk.jmc.flightrecorder.rules.util.RulesToolkit;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

@Singleton
public class JfrAnalysisService {

    private static final Logger LOG = Logger.getLogger(JfrAnalysisService.class);

    private static final int LOADER_MESSAGE_LIMIT = 300;

    // JMC 9.1.1 Severity.getLimit(): WARNING=75, INFO=25, OK=0, NA=-1, IGNORE=-3.
    // Enum ordinal is NA, OK, INFO, WARNING, IGNORE and is not used; IGNORE would sort as most severe.
    private static final Comparator<Kept> KEPT_ORDER = Comparator
            .comparingDouble(Kept::severityLimit).reversed()
            .thenComparing(Comparator.comparingDouble(Kept::scoreSort).reversed())
            .thenComparing(Kept::ruleId);

    public IItemCollection loadRecording(String filePath) throws RecordingProblem {
        if (filePath == null || filePath.isBlank()) {
            throw new RecordingProblem("JFR file path does not exist");
        }
        final Path path;
        try {
            path = Path.of(filePath);
        } catch (InvalidPathException e) {
            throw new RecordingProblem(filePath + " does not exist", e);
        }
        if (!Files.exists(path)) {
            throw new RecordingProblem(filePath + " does not exist");
        }
        if (Files.isDirectory(path)) {
            throw new RecordingProblem(filePath + " is a JFR repository directory and the server cannot assemble it yet");
        }
        if (!Files.isReadable(path)) {
            throw new RecordingProblem(filePath + " exists but is not readable");
        }
        try {
            return JfrLoaderToolkit.loadEvents(path.toFile());
        } catch (Exception e) {
            throw toProblem(e);
        }
    }

    public String getFullReport(IItemCollection items) {
        return renderEvaluations(captureAll(items), Severity.INFO, false, true, true);
    }

    public String getFullReport(IItemCollection items, String minSeverity, Boolean includeIgnored, Boolean compact,
            Boolean redact) throws RecordingProblem {
        Severity minimum = parseMinSeverity(minSeverity);
        boolean includeIgnoredResults = Boolean.TRUE.equals(includeIgnored);
        boolean compactReport = compact == null || compact;
        boolean redactReport = redact == null || redact;
        return renderEvaluations(captureAll(items), minimum, includeIgnoredResults, compactReport, redactReport);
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
        if (isUnfinished(failure)) {
            return new RecordingProblem(
                    "Recording is unfinished. Assemble the repository with jfr assemble, dropping the open chunk.",
                    failure);
        }
        String loaderMessage = failure == null ? null : failure.getMessage();
        if (loaderMessage == null || loaderMessage.isBlank()) {
            loaderMessage = failure == null ? "unknown error" : simpleName(failure);
        }
        if (loaderMessage.length() > LOADER_MESSAGE_LIMIT) {
            loaderMessage = loaderMessage.substring(0, LOADER_MESSAGE_LIMIT);
        }
        return new RecordingProblem("File is not a readable JFR recording: " + loaderMessage, failure);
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

    private static boolean isUnfinished(Throwable failure) {
        Throwable current = failure;
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        while (current != null && seen.add(current)) {
            String message = current.getMessage();
            if (message != null) {
                String lower = message.toLowerCase(Locale.ROOT);
                if (lower.contains("locked") || lower.contains("unfinished") || lower.contains("chunk in progress")) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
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
}
