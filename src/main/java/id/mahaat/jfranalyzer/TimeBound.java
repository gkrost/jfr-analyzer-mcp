package id.mahaat.jfranalyzer;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Epoch milliseconds, ISO-8601 instants, or offsets from a recording.
 * {@code +30m} and {@code 30m} are added to the recording start.
 * {@code -30m} is subtracted from the recording end.
 */
public final class TimeBound {

    private static final Pattern EPOCH = Pattern.compile("[+-]?\\d+");

    private static final Pattern OFFSET = Pattern.compile("([+-]?)(\\d+)(ms|s|m|h|d)");

    private TimeBound() {
    }

    public record Window(Long fromMillis, Long toMillis) {
    }

    public static Window resolve(Long fromEpoch, String fromText, Long toEpoch, String toText, long[] span)
            throws RecordingProblem {
        return new Window(
                combine(fromEpoch, fromText, span, "from"),
                combine(toEpoch, toText, span, "to"));
    }

    public static Long combine(Long epochMillis, String text, long[] span, String label) throws RecordingProblem {
        if (text != null && !text.isBlank()) {
            if (epochMillis != null) {
                throw new RecordingProblem("pass either " + label + " or " + label + "Millis");
            }
            return parse(text.trim(), span, label);
        }
        return epochMillis;
    }

    public static Long parse(String text, long[] span, String label) throws RecordingProblem {
        if (EPOCH.matcher(text).matches()) {
            try {
                return Long.valueOf(text);
            } catch (NumberFormatException exception) {
                throw new RecordingProblem(label + " is not a valid epoch millisecond value");
            }
        }
        Matcher offset = OFFSET.matcher(text);
        if (offset.matches()) {
            if (span == null) {
                throw new RecordingProblem(label + " offset needs a recording that has a start time");
            }
            long amount;
            try {
                amount = Long.parseLong(offset.group(2));
            } catch (NumberFormatException exception) {
                throw new RecordingProblem(label + " offset is too large");
            }
            long unitMillis = unitMillis(offset.group(3));
            long delta;
            try {
                delta = Math.multiplyExact(amount, unitMillis);
            } catch (ArithmeticException exception) {
                throw new RecordingProblem(label + " offset is too large");
            }
            boolean fromEnd = "-".equals(offset.group(1));
            long anchor = fromEnd ? span[1] : span[0];
            try {
                return Long.valueOf(fromEnd ? Math.subtractExact(anchor, delta) : Math.addExact(anchor, delta));
            } catch (ArithmeticException exception) {
                throw new RecordingProblem(label + " offset is too large");
            }
        }
        try {
            return Long.valueOf(Instant.parse(text).toEpochMilli());
        } catch (DateTimeParseException ignored) {
            // try offset date-time next
        }
        try {
            return Long.valueOf(OffsetDateTime.parse(text).toInstant().toEpochMilli());
        } catch (DateTimeException exception) {
            throw new RecordingProblem(
                    label + " must be epoch millis, an ISO-8601 instant, or an offset like +30m");
        }
    }

    private static long unitMillis(String unit) throws RecordingProblem {
        return switch (unit) {
            case "ms" -> 1L;
            case "s" -> 1_000L;
            case "m" -> 60_000L;
            case "h" -> 3_600_000L;
            case "d" -> 86_400_000L;
            default -> throw new RecordingProblem("Unknown time unit: " + unit);
        };
    }
}
