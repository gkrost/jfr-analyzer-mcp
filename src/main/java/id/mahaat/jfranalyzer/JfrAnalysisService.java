package id.mahaat.jfranalyzer;


import jakarta.inject.Singleton;
import org.openjdk.jmc.common.item.*;
import org.openjdk.jmc.common.util.IPreferenceValueProvider;
import org.openjdk.jmc.flightrecorder.JfrLoaderToolkit;
import org.openjdk.jmc.flightrecorder.rules.IResult;
import org.openjdk.jmc.flightrecorder.rules.ResultProvider;
import org.openjdk.jmc.flightrecorder.rules.ResultToolkit;
import org.openjdk.jmc.flightrecorder.rules.jdk.latency.MethodProfilingRule;


import java.io.File;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RunnableFuture;

@Singleton
public class JfrAnalysisService {


    public IItemCollection loadRecording(String filePath) throws Exception {
        File file = new File(filePath);
        if (!file.exists()) {
            throw new Exception("File doesn't exists");
        }

        return JfrLoaderToolkit.loadEvents(file);
    }

    public String findHotMethods(IItemCollection items) throws ExecutionException, InterruptedException {
        MethodProfilingRule rule = new MethodProfilingRule();
        RunnableFuture<IResult> future = rule.createEvaluation(
                items,
                IPreferenceValueProvider.DEFAULT_VALUES,
                new ResultProvider()
        );
        System.out.println("Start perform analysis");
        future.run();
        IResult iResult = future.get();

        return ResultToolkit.populateMessage(iResult, iResult.getSummary(), false);
    }


}
