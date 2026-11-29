package id.mahaat.jfranalyzer;

import io.quarkiverse.mcp.server.ToolCallException;
import org.junit.jupiter.api.Test;
import org.openjdk.jmc.common.item.IItemCollection;
import org.openjdk.jmc.common.unit.IQuantity;
import org.openjdk.jmc.common.unit.UnitLookup;
import org.openjdk.jmc.common.util.IPreferenceValueProvider;
import org.openjdk.jmc.common.util.TypedPreference;
import org.openjdk.jmc.flightrecorder.rules.IResult;
import org.openjdk.jmc.flightrecorder.rules.IResultValueProvider;
import org.openjdk.jmc.flightrecorder.rules.IRule;
import org.openjdk.jmc.flightrecorder.rules.Severity;
import org.openjdk.jmc.flightrecorder.rules.TypedCollectionResult;
import org.openjdk.jmc.flightrecorder.rules.TypedResult;
import org.openjdk.jmc.flightrecorder.rules.jdk.dataproviders.MethodProfilingDataProvider;
import org.openjdk.jmc.flightrecorder.rules.util.RulesToolkit.EventAvailability;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RunnableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JfrAnalysisServiceTest {

    private static final String RECORDING_A = "src/test/resources/hotspot-pid-70613-2025_12_25_17_28_40.jfr";
    private static final String RECORDING_B = "src/test/resources/hotspot-pid-70613-2025_12_25_17_37_20.jfr";
    private static final String COMPACT_LINE =
            "\\[(WARNING|INFO|OK|NA|IGNORE|ERROR)\\] score=\\S+ \\S+ \\|.*\\|.*";

    private static String cachedDefault;
    private static String cachedOk;

    @Test
    void loadRecording() throws Exception {
        JfrAnalysisService service = new JfrAnalysisService();
        IItemCollection result = service.loadRecording(RECORDING_A);
        Object aggregate = result.getAggregate(MethodProfilingDataProvider.TOP_FRAME_BALANCE);
        System.out.println(aggregate.getClass());
        System.out.println(aggregate);
        assertNotNull(result);
    }

    @Test
    void loadRecording_nonExistentFile() {
        JfrAnalysisService service = new JfrAnalysisService();
        String missing = "src/test/resources/nonexistent.jfr";
        RecordingProblem exception = assertThrows(RecordingProblem.class, () -> service.loadRecording(missing));
        assertEquals(missing + " does not exist", exception.getMessage());
    }

    @Test
    void loadRecording_directoryAssemblesJfrChunks() throws Exception {
        JfrAnalysisService service = new JfrAnalysisService();
        String directory = "src/test/resources";
        IItemCollection items = service.loadRecording(directory);
        assertNotNull(items);
        RecordingSource.Loaded loaded = service.openRecording(directory);
        assertTrue(loaded.warnings().isEmpty(), loaded.warnings().toString());
        assertNotNull(loaded.items());
    }

    @Test
    void assembleDropsUnfinishedLastChunk() throws Exception {
        Path directory = Files.createTempDirectory("jfr-repo");
        Path first = directory.resolve("a.jfr");
        Path last = directory.resolve("z.jfr");
        Files.writeString(first, "complete");
        Files.writeString(last, "open");
        IItemCollection expected = new JfrAnalysisService().loadRecording(RECORDING_A);
        RecordingSource.Loaded loaded = RecordingSource.assemble(List.of(first, last), chunks -> {
            if (chunks.stream().anyMatch(chunk -> chunk.getFileName().toString().equals("z.jfr"))) {
                throw new IOException("repository stream is locked");
            }
            return expected;
        });
        assertSame(expected, loaded.items());
        assertEquals(1, loaded.warnings().size());
        assertTrue(loaded.warnings().get(0).contains("z.jfr"), loaded.warnings().get(0));
        assertTrue(loaded.warnings().get(0).contains("Assembled 1 chunk"), loaded.warnings().get(0));
    }

    @Test
    void methodProfilingEvidenceNamesAnApplicationFrame() throws Exception {
        JfrAnalysisService service = new JfrAnalysisService();
        IItemCollection items = service.loadRecording(RECORDING_A);
        List<String> lines = RuleEvidence.lines(new id.mahaat.jfranalyzer.query.JfrQueryService(), items, "MethodProfiling", 3);
        assertFalse(lines.isEmpty(), lines.toString());
        assertTrue(lines.get(0).contains("jdk.ExecutionSample"), lines.toString());
        assertTrue(String.join("\n", lines).contains("."), lines.toString());
        String report = service.getFullReport(items, "OK", false, true, false);
        boolean flagged = service.snapshots(items, "OK").stream()
                .anyMatch(snapshot -> "MethodProfiling".equals(snapshot.id())
                        && ("INFO".equals(snapshot.severity()) || "WARNING".equals(snapshot.severity())));
        if (flagged) {
            assertTrue(report.contains("evidence jdk.ExecutionSample by stack:"), report);
        }
    }

    @Test
    void jsonReportStaysValidInsideTheCharacterBudget() throws Exception {
        JfrAnalysisService service = new JfrAnalysisService();
        IItemCollection items = service.loadRecording(RECORDING_A);
        String json = service.report(items, List.of("chunk note"), "INFO", false, true, false, null, null, "json",
                Integer.valueOf(2), null);
        assertTrue(json.startsWith("{"), json);
        assertTrue(json.endsWith("}"), json);
        assertTrue(json.contains("\"warnings\":[\"chunk note\"]"), json);
        assertTrue(json.contains("\"severity\":"), json);
        String tiny = service.report(items, List.of(), "INFO", false, true, false, null, null, "json", Integer.valueOf(5),
                Integer.valueOf(40));
        assertTrue(tiny.length() <= 40, tiny);
        assertTrue(tiny.contains("truncated"), tiny);
    }

    @Test
    void theReportIsRedactedBeforeTheMaxCharsCut() throws Exception {
        JfrAnalysisService service = new JfrAnalysisService();
        IItemCollection items = service.loadRecording(RECORDING_A);
        String report = service.report(items, List.of("contact ada.lovelace@example.com about the chunk"),
                "WARNING", false, true, true, null, null, null, null, Integer.valueOf(60));
        assertFalse(report.contains("ada.lovelace"), report);
        assertFalse(report.contains("@"), report);
        assertTrue(report.endsWith("\n... truncated"), report);
    }

    @Test
    void theCapCutKeepsTheSuffixWithinTheBudget() {
        String cut = JfrAnalysisService.truncate("x".repeat(1000), Integer.valueOf(100));
        assertEquals(100, cut.length());
        assertTrue(cut.endsWith("\n... truncated"), cut);
        assertEquals("x".repeat(85), cut.substring(0, 85));
        assertEquals("untouched", JfrAnalysisService.truncate("untouched", Integer.valueOf(100)));
        assertEquals("no-cap", JfrAnalysisService.truncate("no-cap", null));
    }

    @Test
    void futureWindowDropsExecutionSamples() throws Exception {
        id.mahaat.jfranalyzer.query.JfrQueryService queries = new id.mahaat.jfranalyzer.query.JfrQueryService();
        String present = queries.events(RECORDING_A, "jdk.ExecutionSample", null, null, Integer.valueOf(2), Integer.valueOf(1));
        String future = queries.events(RECORDING_A, "jdk.ExecutionSample", Long.valueOf(Long.MAX_VALUE - 5L),
                Long.valueOf(Long.MAX_VALUE), Integer.valueOf(2), Integer.valueOf(1));
        assertFalse(present.isBlank(), present);
        assertTrue(future.isBlank(), future);
    }

    @Test
    void signalsFooterKeepsANotableOkRuleWithoutLoweringTheDefault() {
        JfrAnalysisService.Evaluation exceptions = evaluation(
                "Exceptions", "Exceptions", Severity.OK, null, "135 exceptions per second", null, null);
        JfrAnalysisService.Evaluation quiet = evaluation(
                "LongGcPause", "Long GC Pause", Severity.OK, null, "No long pauses", null, null);
        List<String> info = JfrAnalysisService.signalLines(List.of(exceptions, quiet), Severity.INFO);
        assertEquals(1, info.size());
        assertTrue(info.get(0).startsWith("  "), info.get(0));
        assertTrue(info.get(0).contains("Exceptions"), info.get(0));
        assertFalse(info.get(0).contains("LongGcPause"), info.get(0));
        assertTrue(JfrAnalysisService.signalLines(List.of(exceptions), Severity.OK).isEmpty());
        JfrAnalysisService.Evaluation zero = evaluation(
                "Exceptions", "Exceptions", Severity.OK, null, "0 exceptions", null, null);
        assertTrue(JfrAnalysisService.signalLines(List.of(zero), Severity.INFO).isEmpty());
    }

    @Test
    void reportAndQueriesShareOneRecordingCache() throws Exception {
        RecordingStore store = new RecordingStore();
        JfrAnalysisService analysis = new JfrAnalysisService(store.cache());
        id.mahaat.jfranalyzer.query.JfrQueryService queries = new id.mahaat.jfranalyzer.query.JfrQueryService(store.cache());
        analysis.openRecording(RECORDING_A);
        queries.eventTypes(RECORDING_B);
        assertEquals(2, store.cache().size());
    }

    @Test
    void compareReportsRuleAndRateSections() throws Exception {
        JfrAnalysisService service = new JfrAnalysisService();
        CompareService compare = new CompareService(service, new id.mahaat.jfranalyzer.query.JfrQueryService());
        String body = compare.compare(RECORDING_A, RECORDING_B, "INFO", null, null, Boolean.FALSE);
        assertTrue(body.contains("spanMillis\t"), body);
        assertTrue(body.contains("rules:"), body);
        assertTrue(body.contains("eventsPerHour:"), body);
    }

    @Test
    void loaderFailureMessages() {
        RecordingProblem locked = JfrAnalysisService.toProblem(new IOException("repository locked"));
        assertEquals(
                "Recording is unfinished. Assemble the repository with jfr assemble, dropping the open chunk.",
                locked.getMessage());

        Exception nested = new IOException("read failed", new IllegalStateException("Chunk In Progress"));
        assertEquals(locked.getMessage(), JfrAnalysisService.toProblem(nested).getMessage());

        Exception unfinished = new Exception("outer", new Exception("recording unfinished"));
        assertEquals(locked.getMessage(), JfrAnalysisService.toProblem(unfinished).getMessage());

        String longMessage = "x".repeat(450);
        RecordingProblem other = JfrAnalysisService.toProblem(new IOException(longMessage));
        String prefix = "File is not a readable JFR recording: ";
        assertTrue(other.getMessage().startsWith(prefix));
        assertEquals(300, other.getMessage().length() - prefix.length());
        assertEquals(prefix + "x".repeat(300), other.getMessage());
    }

    @Test
    void getReport_missingFile_usesToolCallException() {
        JfrAnalyzerTool tool = new JfrAnalyzerTool(new JfrAnalysisService());
        String missing = "src/test/resources/nonexistent.jfr";
        ToolCallException exception = assertThrows(ToolCallException.class,
                () -> tool.getReport(missing, null, null, null, null, null, null, null, null, null, null, null));
        assertEquals(missing + " does not exist", exception.getMessage());
    }

    @Test
    void getReport_unknownSeverity_usesToolCallException() throws Exception {
        JfrAnalyzerTool tool = new JfrAnalyzerTool(new JfrAnalysisService());
        ToolCallException exception = assertThrows(ToolCallException.class,
                () -> tool.getReport(RECORDING_A, "CRITICAL", null, null, null, null, null, null, null, null, null, null));
        assertTrue(exception.getMessage().contains("CRITICAL"));
        assertFalse(exception.getMessage().contains("-32603"));
    }

    @Test
    void parseMinSeverity_defaultsAndRejectsUnknown() throws Exception {
        assertEquals(Severity.INFO, JfrAnalysisService.parseMinSeverity(null));
        assertEquals(Severity.INFO, JfrAnalysisService.parseMinSeverity("  "));
        assertEquals(Severity.INFO, JfrAnalysisService.parseMinSeverity("info"));
        assertEquals(Severity.WARNING, JfrAnalysisService.parseMinSeverity("warning"));
        assertEquals(Severity.OK, JfrAnalysisService.parseMinSeverity("Ok"));
        RecordingProblem rejected = assertThrows(RecordingProblem.class,
                () -> JfrAnalysisService.parseMinSeverity("NA"));
        assertTrue(rejected.getMessage().contains("NA"));
    }

    @Test
    void includeIgnoredFalseHidesNaAndIgnore() {
        assertFalse(JfrAnalysisService.includeResult(Severity.NA, Severity.OK, false));
        assertFalse(JfrAnalysisService.includeResult(Severity.IGNORE, Severity.INFO, false));
        assertFalse(JfrAnalysisService.includeResult(Severity.OK, Severity.INFO, false));
        assertTrue(JfrAnalysisService.includeResult(Severity.INFO, Severity.INFO, false));
        assertTrue(JfrAnalysisService.includeResult(Severity.WARNING, Severity.INFO, false));
        assertTrue(JfrAnalysisService.includeResult(Severity.NA, Severity.WARNING, true));
        assertTrue(JfrAnalysisService.includeResult(Severity.IGNORE, Severity.OK, true));

        List<JfrAnalysisService.Evaluation> evaluations = List.of(
                evaluation("na.rule", "NA rule", Severity.NA, 5, "not applicable", null, null),
                evaluation("ignore.rule", "Ignore rule", Severity.IGNORE, 9, "ignored", null, null),
                evaluation("ok.rule", "OK rule", Severity.OK, 1, "fine", "because", "do nothing"));
        String hidden = JfrAnalysisService.renderEvaluations(evaluations, Severity.OK, false, true, false);
        String shown = JfrAnalysisService.renderEvaluations(evaluations, Severity.OK, true, true, false);
        assertFalse(hidden.contains("na.rule"));
        assertFalse(hidden.contains("ignore.rule"));
        assertTrue(hidden.contains("[OK] score=1 ok.rule | OK rule | fine"));
        assertTrue(shown.contains("[NA] score=5 na.rule | NA rule | not applicable"));
        assertTrue(shown.contains("[IGNORE] score=9 ignore.rule | Ignore rule | ignored"));
    }

    @Test
    void rulesOrderedBySeverityThenScoreThenId() {
        List<JfrAnalysisService.Evaluation> evaluations = List.of(
                evaluation("b.info", "Info B", Severity.INFO, 10, "info", null, null),
                evaluation("c.warn", "Warn C", Severity.WARNING, 50, "high c", null, null),
                evaluation("a2.warn", "Warn A2", Severity.WARNING, 50, "high a2", null, null),
                evaluation("a.warn", "Warn A", Severity.WARNING, 1, "low", null, null),
                evaluation("z.ok", "OK Z", Severity.OK, 100, "ok", null, null),
                evaluation("n.na", "NA", Severity.NA, 100, "na", null, null),
                JfrAnalysisService.Evaluation.failed(new FakeRule("m.fail", "Failed late", false),
                        new IllegalStateException("hidden")),
                JfrAnalysisService.Evaluation.failed(new FakeRule("0.fail", "Failed early", false),
                        new IllegalStateException("hidden")));
        String report = JfrAnalysisService.renderEvaluations(evaluations, Severity.OK, false, true, false);
        List<String> lines = report.lines().toList();
        assertEquals(List.of(
                "[WARNING] score=50 a2.warn | Warn A2 | high a2",
                "[WARNING] score=50 c.warn | Warn C | high c",
                "[WARNING] score=1 a.warn | Warn A | low",
                "[INFO] score=10 b.info | Info B | info",
                "[OK] score=100 z.ok | OK Z | ok",
                "[ERROR] score=- 0.fail | Failed early | rule evaluation failed: IllegalStateException",
                "[ERROR] score=- m.fail | Failed late | rule evaluation failed: IllegalStateException"), lines);
        assertFalse(report.contains("n.na"));
        assertReportOrder(parseCompact(report));
    }

    @Test
    void compactFalseOmitsNullSolution() {
        FakeRule rule = new FakeRule("rule.nulls", "Null solution", false);
        FakeResult result = new FakeResult(rule, Severity.INFO, "summary line", "   ", "null", null);
        String block = JfrAnalysisService.formatResult(rule, result, false);
        assertEquals(String.join("\n",
                "Rule Id: rule.nulls",
                "Rule Name: Null solution",
                "Severity: INFO",
                "Score: -",
                "Summary: summary line"), block);
        assertFalse(block.contains("Solution:"));
        assertFalse(block.contains("Explanation:"));

        FakeRule lines = new FakeRule("rule.lines", "Lines", true);
        String multiline = JfrAnalysisService.formatResult(
                lines,
                new FakeResult(lines, Severity.WARNING, "one\r\ntwo", "why", "fix", 12.0),
                true);
        assertEquals("[WARNING] score=12 rule.lines | Lines | one two", multiline);

        String redacted = JfrAnalysisService.renderEvaluations(
                List.of(evaluation("home.rule", "Home", Severity.WARNING, null, System.getProperty("user.home"),
                        "see ada@example.com", "user /" + System.getProperty("user.name") + "/")),
                Severity.INFO, false, false, true);
        assertFalse(redacted.contains(System.getProperty("user.home")));
        assertTrue(redacted.contains("${user.home}"));
        assertTrue(redacted.contains("${email}"));
        assertTrue(redacted.contains("${user}"));
        assertFalse(redacted.contains("Solution: null"));
    }

    @Test
    void ruleEvaluationFailure_doesNotWriteToStandardStreams() throws Exception {
        String marker = "unique-failure-marker-9f3a2c";
        FakeRule rule = new FakeRule("rule.fail", "Failing Rule", false);
        Future<IResult> future = new Future<>() {
            @Override
            public boolean cancel(boolean mayInterruptIfRunning) {
                return false;
            }

            @Override
            public boolean isCancelled() {
                return false;
            }

            @Override
            public boolean isDone() {
                return true;
            }

            @Override
            public IResult get() throws ExecutionException {
                throw new ExecutionException(new IllegalStateException(marker));
            }

            @Override
            public IResult get(long timeout, TimeUnit unit) throws ExecutionException {
                return get();
            }
        };

        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        String line;
        try {
            System.setOut(new PrintStream(outBytes, true, StandardCharsets.UTF_8));
            System.setErr(new PrintStream(errBytes, true, StandardCharsets.UTF_8));
            line = JfrAnalysisService.renderEvaluation(rule, future, true);
            System.out.flush();
            System.err.flush();
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
        }

        assertEquals("[ERROR] score=- rule.fail | Failing Rule | rule evaluation failed: IllegalStateException", line);
        assertFalse(line.contains(marker));
        String outText = outBytes.toString(StandardCharsets.UTF_8);
        String errText = errBytes.toString(StandardCharsets.UTF_8);
        assertFalse(outText.contains(marker), outText);
        assertFalse(errText.contains(marker), errText);
        assertFalse(outText.contains("IllegalStateException"), outText);
        assertFalse(errText.contains("IllegalStateException"), errText);
    }

    @Test
    void getFullReport_withValidRecording() throws Exception {
        String report = defaultReport();
        String withOk = okReport();
        List<CompactRow> defaults = parseCompact(report);
        List<CompactRow> okRows = parseCompact(withOk);

        assertFalse(report.isBlank());
        assertTrue(defaults.stream().anyMatch(row -> "WARNING".equals(row.severity) || "INFO".equals(row.severity)),
                () -> summarize(defaults));
        for (CompactRow row : defaults) {
            assertTrue(row.line.matches(COMPACT_LINE), row.line);
            assertFalse(row.line.contains("\n"));
        }
        Set<String> okIds = okRows.stream()
                .filter(row -> "OK".equals(row.severity))
                .map(row -> row.id)
                .collect(Collectors.toSet());
        assertFalse(okIds.isEmpty(), () -> summarize(okRows));
        Set<String> defaultIds = defaults.stream().map(row -> row.id).collect(Collectors.toSet());
        for (String okId : okIds) {
            assertFalse(defaultIds.contains(okId), okId);
        }
        assertTrue(okRows.stream().noneMatch(row -> "NA".equals(row.severity) || "IGNORE".equals(row.severity)));
        assertTrue(defaults.stream().noneMatch(row -> "OK".equals(row.severity) || "NA".equals(row.severity)
                || "IGNORE".equals(row.severity)));
        assertReportOrder(defaults);
        assertReportOrder(okRows);
        assertFalse(report.contains("Rule Id :"));
    }

    @Test
    void getFullReport_outputFormatValidation() throws Exception {
        for (String line : defaultReport().lines().toList()) {
            if (line.isBlank() || line.startsWith("warning:") || line.startsWith("  ") || "signals:".equals(line)) {
                continue;
            }
            assertTrue(line.matches(COMPACT_LINE), line);
            assertFalse(line.startsWith("Rule Id"));
            assertFalse(line.startsWith("Summary"));
        }
    }

    @Test
    void getFullReport_rulesSortedById() throws Exception {
        assertReportOrder(parseCompact(okReport()));
        assertReportOrder(parseCompact(defaultReport()));
    }

    @Test
    void getFullReport_withDifferentRecording() throws Exception {
        JfrAnalysisService service = new JfrAnalysisService();
        IItemCollection items = service.loadRecording(RECORDING_B);
        String report = service.getFullReport(items);
        assertNotNull(report);
        assertFalse(report.isBlank());
        List<CompactRow> rows = parseCompact(report);
        assertTrue(rows.stream().anyMatch(row -> "WARNING".equals(row.severity) || "INFO".equals(row.severity)),
                () -> summarize(rows));
        assertTrue(rows.stream().noneMatch(row -> "OK".equals(row.severity)));
        assertReportOrder(rows);
    }

    private static synchronized String defaultReport() throws Exception {
        loadCachedReports();
        return cachedDefault;
    }

    private static synchronized String okReport() throws Exception {
        loadCachedReports();
        return cachedOk;
    }

    private static void loadCachedReports() throws Exception {
        if (cachedDefault != null) {
            return;
        }
        JfrAnalysisService service = new JfrAnalysisService();
        IItemCollection items = service.loadRecording(RECORDING_A);
        cachedDefault = service.getFullReport(items);
        cachedOk = service.getFullReport(items, "OK", false, true, true);
    }

    private static JfrAnalysisService.Evaluation evaluation(String id, String name, Severity severity, Number score,
            String summary, String explanation, String solution) {
        Double scoreValue = score == null ? null : score.doubleValue();
        FakeRule rule = new FakeRule(id, name, scoreValue != null);
        return JfrAnalysisService.Evaluation.success(rule,
                new FakeResult(rule, severity, summary, explanation, solution, scoreValue));
    }

    private static List<CompactRow> parseCompact(String report) {
        List<CompactRow> rows = new ArrayList<>();
        for (String line : report.lines().toList()) {
            if (line.isBlank() || line.startsWith("warning:") || line.startsWith("  ") || "signals:".equals(line)) {
                continue;
            }
            assertTrue(line.matches(COMPACT_LINE), line);
            int severityEnd = line.indexOf(']');
            String severity = line.substring(1, severityEnd);
            int scoreStart = line.indexOf("score=") + "score=".length();
            int scoreEnd = line.indexOf(' ', scoreStart);
            String scoreText = line.substring(scoreStart, scoreEnd);
            int idEnd = line.indexOf(" | ", scoreEnd);
            String id = line.substring(scoreEnd + 1, idEnd);
            double score = "-".equals(scoreText) ? Double.NEGATIVE_INFINITY : Double.parseDouble(scoreText);
            rows.add(new CompactRow(severity, score, id, line));
        }
        return rows;
    }

    private static void assertReportOrder(List<CompactRow> rows) {
        int firstError = rows.size();
        for (int i = 0; i < rows.size(); i++) {
            if ("ERROR".equals(rows.get(i).severity)) {
                firstError = i;
                break;
            }
        }
        for (int i = firstError; i < rows.size(); i++) {
            assertEquals("ERROR", rows.get(i).severity, rows.get(i).line);
            if (i > firstError) {
                assertTrue(rows.get(i - 1).id.compareTo(rows.get(i).id) <= 0, rows.get(i).line);
            }
        }
        for (int i = 1; i < firstError; i++) {
            CompactRow previous = rows.get(i - 1);
            CompactRow current = rows.get(i);
            double previousLimit = Severity.valueOf(previous.severity).getLimit();
            double currentLimit = Severity.valueOf(current.severity).getLimit();
            if (previousLimit != currentLimit) {
                assertTrue(previousLimit > currentLimit, previous.line + " before " + current.line);
            } else if (previous.score != current.score) {
                assertTrue(previous.score > current.score, previous.line + " before " + current.line);
            } else {
                assertTrue(previous.id.compareTo(current.id) <= 0, previous.line + " before " + current.line);
            }
        }
    }

    private static String summarize(List<CompactRow> rows) {
        return rows.stream().limit(40).map(row -> row.severity + " " + row.id).collect(Collectors.joining("\n"));
    }

    private record CompactRow(String severity, double score, String id, String line) {
    }

    private static final class FakeRule implements IRule {
        private final String id;
        private final String name;
        private final boolean scored;

        private FakeRule(String id, String name, boolean scored) {
            this.id = id;
            this.name = name;
            this.scored = scored;
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public String getTopic() {
            return "test";
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public Map<String, EventAvailability> getRequiredEvents() {
            return Map.of();
        }

        @Override
        public RunnableFuture<IResult> createEvaluation(IItemCollection items, IPreferenceValueProvider preferences,
                IResultValueProvider values) {
            return null;
        }

        @Override
        public Collection<TypedPreference<?>> getConfigurationAttributes() {
            return List.of();
        }

        @Override
        public Collection<TypedResult<?>> getResults() {
            if (!scored) {
                return List.of();
            }
            return List.<TypedResult<?>>of(TypedResult.SCORE);
        }
    }

    private static final class FakeResult implements IResult {
        private final IRule rule;
        private final Severity severity;
        private final String summary;
        private final String explanation;
        private final String solution;
        private final Double score;

        private FakeResult(IRule rule, Severity severity, String summary, String explanation, String solution,
                Double score) {
            this.rule = rule;
            this.severity = severity;
            this.summary = summary;
            this.explanation = explanation;
            this.solution = solution;
            this.score = score;
        }

        @Override
        public Severity getSeverity() {
            return severity;
        }

        @Override
        public IRule getRule() {
            return rule;
        }

        @Override
        public String getSummary() {
            return summary;
        }

        @Override
        public String getExplanation() {
            return explanation;
        }

        @Override
        public String getSolution() {
            return solution;
        }

        @Override
        public Collection<org.openjdk.jmc.flightrecorder.rules.IRecordingSetting> suggestRecordingSettings() {
            return List.of();
        }

        @Override
        public <T> Collection<T> getResult(TypedCollectionResult<T> key) {
            return List.of();
        }

        @Override
        public <T> T getPreference(TypedPreference<T> preference) {
            return null;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T getResult(TypedResult<T> key) {
            if (score == null || key == null || !"score".equals(key.getIdentifier())) {
                return null;
            }
            IQuantity quantity = UnitLookup.NUMBER_UNITY.quantity(score);
            return (T) quantity;
        }
    }
}
