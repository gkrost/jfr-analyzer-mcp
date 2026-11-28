package id.mahaat.jfranalyzer;

import java.util.ArrayList;
import java.util.List;

import id.mahaat.jfranalyzer.query.JfrQueryService;

import org.openjdk.jmc.common.item.IItemCollection;

/**
 * Top stacks or sites for the exception, allocation, hot-method, and I/O rules.
 * Other rules have no evidence block.
 */
public final class RuleEvidence {

    private RuleEvidence() {
    }

    public static List<String> lines(JfrQueryService queries, IItemCollection items, String ruleId, int top) {
        if (queries == null || items == null || ruleId == null || top < 1) {
            return List.of();
        }
        List<Plan> plans = plans(ruleId);
        if (plans.isEmpty()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        for (Plan plan : plans) {
            String body = tryAggregate(queries, items, plan, top);
            if (body == null) {
                continue;
            }
            List<String> rows = dataRows(body);
            if (rows.isEmpty()) {
                continue;
            }
            lines.add("  evidence " + plan.type + " by " + plan.label + ":");
            for (String row : rows) {
                lines.add("  " + row);
            }
        }
        return lines;
    }

    private static String tryAggregate(JfrQueryService queries, IItemCollection items, Plan plan, int top) {
        try {
            return queries.aggregateItems(items, plan.type, plan.groupBy, plan.field, plan.weightField, Integer.valueOf(8),
                    Integer.valueOf(top), null, null);
        } catch (JfrQueryService.QueryException exception) {
            if (plan.weightField == null) {
                return null;
            }
            try {
                return queries.aggregateItems(items, plan.type, plan.groupBy, plan.field, null, Integer.valueOf(8),
                        Integer.valueOf(top), null, null);
            } catch (JfrQueryService.QueryException ignored) {
                return null;
            }
        }
    }

    private static List<String> dataRows(String body) {
        List<String> rows = new ArrayList<>();
        boolean header = true;
        for (String line : body.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            if (header) {
                header = false;
                continue;
            }
            rows.add(line);
        }
        return rows;
    }

    private static List<Plan> plans(String ruleId) {
        return switch (ruleId) {
            case "Exceptions" -> List.of(new Plan("jdk.JavaExceptionThrow", "stack", null, null, "stack"));
            case "Errors" -> List.of(new Plan("jdk.JavaErrorThrow", "stack", null, null, "stack"));
            case "MethodProfiling" -> List.of(new Plan("jdk.ExecutionSample", "stack", null, null, "stack"));
            case "Allocations.class" -> List.of(
                    new Plan("jdk.ObjectAllocationSample", "field", "objectClass", "weight", "class"),
                    new Plan("jdk.ObjectAllocationInNewTLAB", "field", "objectClass", "allocationSize", "class"),
                    new Plan("jdk.ObjectAllocationOutsideTLAB", "field", "objectClass", "allocationSize", "class"));
            case "Allocations.thread" -> List.of(
                    new Plan("jdk.ObjectAllocationSample", "thread", null, "weight", "thread"),
                    new Plan("jdk.ObjectAllocationInNewTLAB", "thread", null, "allocationSize", "thread"),
                    new Plan("jdk.ObjectAllocationOutsideTLAB", "thread", null, "allocationSize", "thread"));
            case "FileRead" -> List.of(new Plan("jdk.FileRead", "field", "path", "bytesRead", "path"));
            case "FileWrite" -> List.of(new Plan("jdk.FileWrite", "field", "path", "bytesWritten", "path"));
            case "FileForce" -> List.of(new Plan("jdk.FileForce", "field", "path", null, "path"));
            case "SocketRead" -> List.of(new Plan("jdk.SocketRead", "field", "host", "bytesRead", "host"));
            case "SocketWrite" -> List.of(new Plan("jdk.SocketWrite", "field", "host", "bytesWritten", "host"));
            default -> List.of();
        };
    }

    private record Plan(String type, String groupBy, String field, String weightField, String label) {
    }
}
