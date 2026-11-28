package id.mahaat.jfranalyzer.query;

import java.util.function.Supplier;

import jakarta.inject.Singleton;

import id.mahaat.jfranalyzer.Redactor;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;

@Singleton
public class JfrQueryTool {

    private static final int MAX_EVENT_LINE = 500;

    private final JfrQueryService queryService;

    public JfrQueryTool(JfrQueryService queryService) {
        this.queryService = queryService;
    }

    @Tool(description = "List every event type in a JFR recording with counts, highest count first")
    public String eventTypes(
            @ToolArg(description = "Absolute or working-directory-relative path of the JFR file") String jfrFilePath) {
        return invoke(() -> queryService.eventTypes(jfrFilePath));
    }

    @Tool(description = "List events of one JFR type. Optional epoch-millis window, limit (default 20, max 200), and stack depth (default 8, max 64)")
    public String events(
            @ToolArg(description = "Absolute or working-directory-relative path of the JFR file") String jfrFilePath,
            @ToolArg(description = "JFR event type id, for example jdk.ExecutionSample") String type,
            @ToolArg(description = "Inclusive start time in epoch milliseconds; omit for no lower bound", required = false) Long fromMillis,
            @ToolArg(description = "Inclusive end time in epoch milliseconds; omit for no upper bound", required = false) Long toMillis,
            @ToolArg(description = "Maximum events to return (default 20, max 200)", required = false) Integer limit,
            @ToolArg(description = "Maximum stack frames when a stack trace is present (default 8, max 64)", required = false) Integer depth) {
        String text = invoke(() -> queryService.events(jfrFilePath, type, fromMillis, toMillis, limit, depth));
        return capLines(text, MAX_EVENT_LINE);
    }

    @Tool(description = "Group events by stack, thread, or field. Optional numeric weight adds sum, max, and nearest-rank p50/p90/p99")
    public String aggregate(
            @ToolArg(description = "Absolute or working-directory-relative path of the JFR file") String jfrFilePath,
            @ToolArg(description = "JFR event type id, for example jdk.ExecutionSample") String type,
            @ToolArg(description = "Grouping: stack, thread, or field") String groupBy,
            @ToolArg(description = "Field name to group by. Required when groupBy is field, rejected otherwise", required = false) String field,
            @ToolArg(description = "Optional numeric field to summarize with sum, max, p50, p90, and p99", required = false) String weightField,
            @ToolArg(description = "Application frames kept for stack grouping (default 8, max 64)", required = false) Integer depth,
            @ToolArg(description = "Maximum groups to return (default 10, max 100)", required = false) Integer top,
            @ToolArg(description = "Inclusive start time in epoch milliseconds; omit for no lower bound", required = false) Long fromMillis,
            @ToolArg(description = "Inclusive end time in epoch milliseconds; omit for no upper bound", required = false) Long toMillis) {
        return invoke(() -> queryService.aggregate(
                jfrFilePath, type, groupBy, field, weightField, depth, top, fromMillis, toMillis));
    }

    @Tool(description = "Bucket events by start time. Optional numeric field adds a per-bucket sum. Empty buckets are omitted")
    public String timeseries(
            @ToolArg(description = "Absolute or working-directory-relative path of the JFR file") String jfrFilePath,
            @ToolArg(description = "JFR event type id, for example jdk.ExecutionSample") String type,
            @ToolArg(description = "Bucket width in seconds (default 60, max 86400)", required = false) Integer bucketSeconds,
            @ToolArg(description = "Optional numeric field to sum in each bucket", required = false) String field,
            @ToolArg(description = "Inclusive start time in epoch milliseconds; omit for no lower bound", required = false) Long fromMillis,
            @ToolArg(description = "Inclusive end time in epoch milliseconds; omit for no upper bound", required = false) Long toMillis) {
        return invoke(() -> queryService.timeseries(jfrFilePath, type, bucketSeconds, field, fromMillis, toMillis));
    }

    private static String invoke(Supplier<String> action) {
        try {
            return Redactor.redact(action.get());
        } catch (ToolCallException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new ToolCallException(messageOf(exception), exception);
        }
    }

    private static String messageOf(Throwable exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            return exception.getClass().getSimpleName();
        }
        return message;
    }

    private static String capLines(String text, int maxChars) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String[] lines = text.split("\\R", -1);
        StringBuilder builder = new StringBuilder(text.length());
        for (int index = 0; index < lines.length; index++) {
            if (index > 0) {
                builder.append('\n');
            }
            builder.append(cap(lines[index], maxChars));
        }
        return builder.toString();
    }

    private static String cap(String line, int maxChars) {
        if (line.length() <= maxChars) {
            return line;
        }
        if (maxChars <= 3) {
            return line.substring(0, maxChars);
        }
        return line.substring(0, maxChars - 3) + "...";
    }
}
