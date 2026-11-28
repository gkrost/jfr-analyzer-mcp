package id.mahaat.jfranalyzer;

import jakarta.inject.Singleton;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;

@Singleton
public class JfrAnalyzerTool {
    private final JfrAnalysisService analysisService;

    public JfrAnalyzerTool(JfrAnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    @Tool(description = "Get an analysis report for a JFR file. Defaults to compact lines at INFO or above, hides NA and IGNORE, and redacts home, user name, emails, and configured terms. A short signals footer lists notable OK rules.")
    String getReport(
            @ToolArg(description = "Absolute path of the JFR file") String jfrFilePath,
            @ToolArg(name = "minSeverity", description = "Minimum severity to include: WARNING, INFO, or OK. Defaults to INFO.", required = false, defaultValue = "INFO")
            String minSeverity,
            @ToolArg(name = "includeIgnored", description = "Include NA and IGNORE results. Defaults to false.", required = false, defaultValue = "false")
            Boolean includeIgnored,
            @ToolArg(name = "compact", description = "One compact line per rule. Defaults to true. False prints a block per rule.", required = false, defaultValue = "true")
            Boolean compact,
            @ToolArg(name = "redact", description = "Redact user home, user name, and email addresses. Defaults to true.", required = false, defaultValue = "true")
            Boolean redact,
            @ToolArg(name = "fromMillis", description = "Inclusive start in epoch milliseconds. Omit when using from.", required = false)
            Long fromMillis,
            @ToolArg(name = "toMillis", description = "Inclusive end in epoch milliseconds. Omit when using to.", required = false)
            Long toMillis,
            @ToolArg(name = "format", description = "text (default) or json", required = false, defaultValue = "text")
            String format,
            @ToolArg(name = "evidenceTop", description = "Stacks or sites for exception, allocation, hot-method, and I/O rules. Default 5. 0 disables evidence.", required = false, defaultValue = "5")
            Integer evidenceTop,
            @ToolArg(name = "maxChars", description = "Maximum characters in the report. Omit for no limit.", required = false)
            Integer maxChars,
            @ToolArg(name = "from", description = "Inclusive start: epoch millis, an ISO-8601 instant, or an offset such as +30m from the recording start. A leading minus counts back from the end.", required = false)
            String from,
            @ToolArg(name = "to", description = "Inclusive end: epoch millis, an ISO-8601 instant, or an offset such as +30m. A leading minus counts back from the end.", required = false)
            String to) {
        try {
            RecordingSource.Loaded loaded = analysisService.openRecording(jfrFilePath);
            return analysisService.report(loaded.items(), loaded.warnings(), minSeverity, includeIgnored, compact,
                    redact, fromMillis, toMillis, format, evidenceTop, maxChars, from, to);
        } catch (RecordingProblem problem) {
            throw new ToolCallException(problem.getMessage(), problem);
        }
    }
}
