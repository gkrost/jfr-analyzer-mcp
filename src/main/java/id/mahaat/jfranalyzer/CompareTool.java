package id.mahaat.jfranalyzer;

import jakarta.inject.Singleton;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;

@Singleton
public class CompareTool {

    private final CompareService compareService;

    public CompareTool(CompareService compareService) {
        this.compareService = compareService;
    }

    @Tool(description = "Compare two JFR recordings. Shows rule severity and score deltas, and the largest per-hour event-rate deltas.")
    String compare(
            @ToolArg(description = "Absolute or working-directory-relative path of the first JFR file or repository") String firstPath,
            @ToolArg(description = "Absolute or working-directory-relative path of the second JFR file or repository") String secondPath,
            @ToolArg(name = "minSeverity", description = "Minimum severity to include: WARNING, INFO, or OK. Defaults to INFO.", required = false, defaultValue = "INFO")
            String minSeverity,
            @ToolArg(name = "fromMillis", description = "Inclusive start time in epoch milliseconds, applied to both recordings", required = false)
            Long fromMillis,
            @ToolArg(name = "toMillis", description = "Inclusive end time in epoch milliseconds, applied to both recordings", required = false)
            Long toMillis,
            @ToolArg(name = "redact", description = "Redact user home, user name, and email addresses. Defaults to true.", required = false, defaultValue = "true")
            Boolean redact) {
        try {
            return compareService.compare(firstPath, secondPath, minSeverity, fromMillis, toMillis, redact);
        } catch (RecordingProblem problem) {
            throw new ToolCallException(problem.getMessage(), problem);
        }
    }
}
