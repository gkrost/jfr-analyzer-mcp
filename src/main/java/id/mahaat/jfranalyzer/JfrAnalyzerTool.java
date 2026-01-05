package id.mahaat.jfranalyzer;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import org.openjdk.jmc.common.item.IItemCollection;


public class JfrAnalyzerTool {
    private final JfrAnalysisService analysisService;

    public JfrAnalyzerTool(JfrAnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    @Tool(description = "Get full report of jfr file")
    String getReport(
            @ToolArg(description = "Absolute path of the jfr file") String jfrFilePath) throws Exception {
        IItemCollection recording = analysisService.loadRecording(jfrFilePath);
        return analysisService.getFullReport(recording);
    }
}
