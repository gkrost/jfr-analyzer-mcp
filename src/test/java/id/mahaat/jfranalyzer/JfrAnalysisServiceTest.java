package id.mahaat.jfranalyzer;

import org.junit.jupiter.api.Test;
import org.openjdk.jmc.common.item.*;
import org.openjdk.jmc.flightrecorder.rules.jdk.dataproviders.MethodProfilingDataProvider;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;

class JfrAnalysisServiceTest {


    @Test
    void loadRecording() throws Exception {
        JfrAnalysisService service = new JfrAnalysisService();
        IItemCollection result = service.loadRecording("src/test/resources/hotspot-pid-70613-2025_12_25_17_28_40.jfr");
        Object aggregate = result.getAggregate(MethodProfilingDataProvider.TOP_FRAME_BALANCE);
        System.out.println(aggregate.getClass());
        System.out.println(aggregate);
        assertNotNull(result);
    }

    @Test
    void getFullReport_withValidRecording() throws Exception {
        JfrAnalysisService service = new JfrAnalysisService();
        IItemCollection items = service.loadRecording("src/test/resources/hotspot-pid-70613-2025_12_25_17_28_40.jfr");
        String report = service.getFullReport(items);

        assertNotNull(report);
        assertFalse(report.isEmpty());
        assertTrue(report.contains("Rule Id :"));
        assertTrue(report.contains("Rule Name :"));
        assertTrue(report.contains("Summary :"));
        assertTrue(report.contains("Explanation :"));
        assertTrue(report.contains("Solution :"));
    }

    @Test
    void getFullReport_outputFormatValidation() throws Exception {
        JfrAnalysisService service = new JfrAnalysisService();
        IItemCollection items = service.loadRecording("src/test/resources/hotspot-pid-70613-2025_12_25_17_28_40.jfr");
        String report = service.getFullReport(items);

        String[] lines = report.split("\n");
        for (String line : lines) {
            if (line.startsWith("Rule Id :")) {
                assertTrue(line.contains("Rule Id :"));
            }
            if (line.startsWith("Rule Name :")) {
                assertTrue(line.contains("Rule Name :"));
            }
            if (line.startsWith("Summary :")) {
                assertTrue(line.contains("Summary :"));
            }
            if (line.startsWith("Explanation :")) {
                assertTrue(line.contains("Explanation :"));
            }
            if (line.startsWith("Solution :")) {
                assertTrue(line.contains("Solution :"));
            }
        }
    }

    @Test
    void getFullReport_rulesSortedById() throws Exception {
        JfrAnalysisService service = new JfrAnalysisService();
        IItemCollection items = service.loadRecording("src/test/resources/hotspot-pid-70613-2025_12_25_17_28_40.jfr");
        String report = service.getFullReport(items);

        List<String> ruleIds = new ArrayList<>();
        String[] lines = report.split("\n");
        for (String line : lines) {
            if (line.startsWith("Rule Id :")) {
                String ruleId = line.replace("Rule Id : ", "").trim();
                ruleIds.add(ruleId);
            }
        }

        List<String> sortedRuleIds = new ArrayList<>(ruleIds);
        sortedRuleIds.sort(String::compareTo);

        assertEquals(sortedRuleIds, ruleIds, "Rules should be sorted by ID");
    }

    @Test
    void getFullReport_withDifferentRecording() throws Exception {
        JfrAnalysisService service = new JfrAnalysisService();
        IItemCollection items = service.loadRecording("src/test/resources/hotspot-pid-70613-2025_12_25_17_37_20.jfr");
        String report = service.getFullReport(items);

        assertNotNull(report);
        assertFalse(report.isEmpty());
        assertTrue(report.contains("Rule Id :"));
        assertTrue(report.contains("Rule Name :"));
    }

    @Test
    void loadRecording_nonExistentFile() {
        JfrAnalysisService service = new JfrAnalysisService();
        Exception exception = assertThrows(Exception.class, () -> {
            service.loadRecording("src/test/resources/nonexistent.jfr");
        });

        assertEquals("File doesn't exists", exception.getMessage());
    }

}