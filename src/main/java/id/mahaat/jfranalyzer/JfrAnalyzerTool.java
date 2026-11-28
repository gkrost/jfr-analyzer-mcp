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

    @Tool(description = "Get an analysis report for a JFR file. Defaults to compact lines at INFO or above, hides NA and IGNORE, and redacts home, user name, and emails.")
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
            @ToolArg(name = "fromMillis", description = "Inclusive start time in epoch milliseconds", required = false)
            Long fromMillis,
            @ToolArg(name = "toMillis", description = "Inclusive end time in epoch milliseconds", required = false)
            Long toMillis,
            @ToolArg(name = "format", description = "text (default) or json", required = false, defaultValue = "text")
            String format,
            @ToolArg(name = "evidenceTop", description = "Stacks or sites for exception, allocation, hot-method, and I/O rules. Default 5. 0 disables evidence.", required = false, defaultValue = "5")
            Integer evidenceTop,
            @ToolArg(name = "maxChars", description = "Maximum characters in the report. Omit for no limit.", required = false)
            Integer maxChars) {
        try {
            RecordingSource.Loaded loaded = analysisService.openRecording(jfrFilePath);
            return analysisService.report(loaded.items(), loaded.warnings(), minSeverity, includeIgnored, compact,
                    redact, fromMillis, toMillis, format, evidenceTop, maxChars);
        } catch (RecordingProblem problem) {
            throw new ToolCallException(problem.getMessage(), problem);
        }
    }
}
