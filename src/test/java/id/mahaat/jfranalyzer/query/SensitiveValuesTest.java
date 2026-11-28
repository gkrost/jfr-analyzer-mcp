package id.mahaat.jfranalyzer.query;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SensitiveValuesTest {

    private static final String SECRET = "synthetic-secret-value";
    private static final String WITHHELD = "<withheld>";

    @Test
    void valueAndCommandLineAreWithheld() {
        assertWithheld("jdk.InitialEnvironmentVariable", "value", null);
        assertWithheld("jdk.InitialEnvironmentVariable", "value", Boolean.FALSE);
        assertWithheld("jdk.InitialSystemProperty", "value", Boolean.FALSE);
        assertWithheld("jdk.SystemProcess", "commandLine", Boolean.FALSE);
        assertWithheld("jdk.JVMInformation", "jvmArguments", Boolean.FALSE);
        assertWithheld("jdk.JVMInformation", "javaArguments", Boolean.FALSE);
        assertWithheld("jdk.JVMInformation", "jvmArgs", Boolean.FALSE);
        assertEquals(WITHHELD, SensitiveValues.render("jdk.SystemProcess", "commandLine", null, Boolean.FALSE));
        assertEquals(
                SensitiveValues.render("jdk.SystemProcess", "commandLine", null, Boolean.FALSE),
                SensitiveValues.render("jdk.SystemProcess", "commandLine", SECRET, Boolean.FALSE));
    }

    @Test
    void keyIsUnchanged() {
        String key = "synthetic-key";
        assertEquals(key, SensitiveValues.render("jdk.InitialEnvironmentVariable", "key", key, Boolean.FALSE));
        assertEquals(key, SensitiveValues.render("jdk.InitialSystemProperty", "key", key, null));
    }

    @Test
    void includeSensitiveKeepsTheSecret() {
        assertEquals(SECRET, SensitiveValues.render("jdk.InitialEnvironmentVariable", "value", SECRET, Boolean.TRUE));
        assertEquals(SECRET, SensitiveValues.render("jdk.InitialSystemProperty", "value", SECRET, Boolean.TRUE));
        assertEquals(SECRET, SensitiveValues.render("jdk.SystemProcess", "commandLine", SECRET, Boolean.TRUE));
        assertEquals(SECRET, SensitiveValues.render("jdk.JVMInformation", "jvmArguments", SECRET, Boolean.TRUE));
        assertEquals(SECRET, SensitiveValues.render("jdk.JVMInformation", "javaArguments", SECRET, Boolean.TRUE));
        assertEquals(SECRET, SensitiveValues.render("jdk.JVMInformation", "jvmArgs", SECRET, Boolean.TRUE));
    }

    @Test
    void ordinaryExecutionSampleFieldIsUnchanged() {
        assertEquals(SECRET, SensitiveValues.render("jdk.ExecutionSample", "state", SECRET, Boolean.FALSE));
        assertEquals(SECRET, SensitiveValues.render("jdk.ExecutionSample", "state", SECRET, null));
        assertFalse(SensitiveValues.isSensitive("jdk.ExecutionSample", "state"));
        assertEquals(SECRET, SensitiveValues.render("jdk.JVMInformation", "jvmFlags", SECRET, Boolean.FALSE));
    }

    @Test
    void timeseriesRejectsSensitiveFieldsWithoutARecording() {
        String[] fields = { "jvmArguments", "javaArguments", "jvmArgs" };
        for (String field : fields) {
            JfrQueryService.QueryException exception = assertThrows(JfrQueryService.QueryException.class,
                    () -> SensitiveValues.rejectTimeseries("jdk.JVMInformation", field, Boolean.FALSE));
            assertTrue(exception.getMessage().contains("sensitive"), exception.getMessage());
            assertTrue(exception.getMessage().contains("includeSensitive"), exception.getMessage());
            assertFalse(exception.getMessage().contains(SECRET), exception.getMessage());
        }
        JfrQueryService.QueryException value = assertThrows(JfrQueryService.QueryException.class,
                () -> SensitiveValues.rejectTimeseries("jdk.InitialEnvironmentVariable", "value", null));
        assertTrue(value.getMessage().contains("sensitive"), value.getMessage());
        assertTrue(value.getMessage().contains("includeSensitive"), value.getMessage());
        assertFalse(value.getMessage().contains(SECRET), value.getMessage());
        JfrQueryService.QueryException command = assertThrows(JfrQueryService.QueryException.class,
                () -> SensitiveValues.rejectTimeseries("jdk.SystemProcess", "commandLine", Boolean.FALSE));
        assertTrue(command.getMessage().contains("sensitive"), command.getMessage());
        assertTrue(command.getMessage().contains("includeSensitive"), command.getMessage());
        assertFalse(command.getMessage().contains(SECRET), command.getMessage());

        assertDoesNotThrow(() -> SensitiveValues.rejectTimeseries("jdk.SystemProcess", "commandLine", Boolean.TRUE));
        assertDoesNotThrow(() -> SensitiveValues.rejectTimeseries("jdk.ExecutionSample", "state", Boolean.FALSE));
        assertDoesNotThrow(() -> SensitiveValues.rejectTimeseries("jdk.ExecutionSample", "state", null));
        assertDoesNotThrow(
                () -> SensitiveValues.rejectTimeseries("jdk.InitialEnvironmentVariable", "key", Boolean.FALSE));
    }

    private static void assertWithheld(String typeId, String fieldName, Boolean includeSensitive) {
        String rendered = SensitiveValues.render(typeId, fieldName, SECRET, includeSensitive);
        assertEquals(WITHHELD, rendered);
        assertFalse(rendered.contains(SECRET), rendered);
    }
}
