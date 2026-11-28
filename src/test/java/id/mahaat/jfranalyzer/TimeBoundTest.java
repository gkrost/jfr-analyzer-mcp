package id.mahaat.jfranalyzer;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimeBoundTest {

    private static final long[] SPAN = { 1_700_000_000_000L, 1_700_003_600_000L };

    @Test
    void parsesEpochIsoAndOffsets() throws Exception {
        assertEquals(Long.valueOf(42L), TimeBound.parse("42", SPAN, "from"));
        assertEquals(Long.valueOf(SPAN[0] + 30L * 60_000L), TimeBound.parse("+30m", SPAN, "from"));
        assertEquals(Long.valueOf(SPAN[0] + 30L * 60_000L), TimeBound.parse("30m", SPAN, "from"));
        assertEquals(Long.valueOf(SPAN[1] - 15_000L), TimeBound.parse("-15s", SPAN, "to"));
        assertEquals(Long.valueOf(SPAN[0] + 250L), TimeBound.parse("+250ms", SPAN, "from"));
        long expected = Instant.parse("2026-01-02T03:04:05Z").toEpochMilli();
        assertEquals(Long.valueOf(expected), TimeBound.parse("2026-01-02T03:04:05Z", null, "from"));
        assertEquals(Long.valueOf(expected), TimeBound.parse("2026-01-02T04:04:05+01:00", SPAN, "to"));
    }

    @Test
    void rejectsBothFormsUnknownTextAndOffsetsWithoutASpan() throws Exception {
        RecordingProblem both = assertThrows(RecordingProblem.class,
                () -> TimeBound.combine(Long.valueOf(1L), "+30m", SPAN, "from"));
        assertTrue(both.getMessage().contains("fromMillis"), both.getMessage());
        assertNull(TimeBound.combine(null, "  ", SPAN, "from"));
        assertEquals(Long.valueOf(9L), TimeBound.combine(Long.valueOf(9L), null, SPAN, "to"));
        RecordingProblem missing = assertThrows(RecordingProblem.class,
                () -> TimeBound.parse("+30m", null, "from"));
        assertTrue(missing.getMessage().contains("start time"), missing.getMessage());
        RecordingProblem unknown = assertThrows(RecordingProblem.class,
                () -> TimeBound.parse("tomorrow", SPAN, "to"));
        assertTrue(unknown.getMessage().contains("ISO-8601"), unknown.getMessage());
    }
}
