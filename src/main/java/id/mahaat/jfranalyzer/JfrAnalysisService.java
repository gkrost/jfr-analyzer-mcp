package id.mahaat.jfranalyzer;


import jakarta.inject.Singleton;
import org.openjdk.jmc.common.item.*;
import org.openjdk.jmc.flightrecorder.JfrLoaderToolkit;
import org.openjdk.jmc.flightrecorder.rules.*;
import org.openjdk.jmc.flightrecorder.rules.util.RulesToolkit;


import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

@Singleton
public class JfrAnalysisService {


    public IItemCollection loadRecording(String filePath) throws Exception {
        File file = new File(filePath);
        if (!file.exists()) {
            throw new Exception("File doesn't exists");
        }

        return JfrLoaderToolkit.loadEvents(file);
    }

    public String getFullReport(IItemCollection items) {
        Map<IRule, Future<IResult>> resultFutures = RulesToolkit.evaluateParallel(RuleRegistry.getRules(), items,
                null, 0);
        List<Map.Entry<IRule, Future<IResult>>> resultFutureList = new ArrayList<>(resultFutures.entrySet());
        resultFutureList.sort(Comparator.comparing((Map.Entry<IRule, ?> o) -> o.getKey().getId()));

        StringBuilder sb = new StringBuilder();
        for (Map.Entry<IRule, Future<IResult>> resultEntry : resultFutureList) {
            IResult result = null;
            try {
                result = resultEntry.getValue().get();
            } catch (Throwable t) {
                System.out.println(t.toString());
                continue;
            }

            if( result != null) {
                // Add rule name
                sb.append("Rule Id : ").append(resultEntry.getKey().getId()).append("\n");
                sb.append("Rule Name : ").append(resultEntry.getKey().getName()).append("\n");
                sb.append("Summary : ").append(ResultToolkit.populateMessage(result, result.getSummary(), false)).append("\n");
                sb.append("Explanation : ").append(ResultToolkit.populateMessage(result, result.getExplanation(), false)).append("\n");
                sb.append("Solution : ").append(ResultToolkit.populateMessage(result, result.getSolution(), false)).append("\n \n");
            }
        }

        return sb.toString();
    }


}
