package id.mahaat.jfranalyzer;

import org.junit.jupiter.api.Test;
import org.openjdk.jmc.common.item.*;
import org.openjdk.jmc.common.util.IPreferenceValueProvider;
import org.openjdk.jmc.flightrecorder.jdk.JdkAggregators;
import org.openjdk.jmc.flightrecorder.jdk.JdkAttributes;
import org.openjdk.jmc.flightrecorder.rules.IResult;
import org.openjdk.jmc.flightrecorder.rules.ResultProvider;
import org.openjdk.jmc.flightrecorder.rules.ResultToolkit;
import org.openjdk.jmc.flightrecorder.rules.jdk.dataproviders.MethodProfilingDataProvider;
import org.openjdk.jmc.flightrecorder.rules.jdk.latency.MethodProfilingRule;

import java.util.concurrent.RunnableFuture;
import java.util.jar.Attributes;

import static org.junit.jupiter.api.Assertions.*;
import static org.openjdk.jmc.flightrecorder.rules.jdk.latency.MethodProfilingRule.INTERESTING_METHODS;
import static org.openjdk.jmc.flightrecorder.rules.jdk.latency.MethodProfilingRule.MOST_INTERESTING_METHOD;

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
    void loadRecording2() throws Exception {
        JfrAnalysisService service = new JfrAnalysisService();
        IItemCollection events = service.loadRecording("src/test/resources/hotspot-pid-70613-2025_12_25_17_28_40.jfr");
        MethodProfilingRule rule = new MethodProfilingRule();
        RunnableFuture<IResult> future = rule.createEvaluation(
                events,
                IPreferenceValueProvider.DEFAULT_VALUES,
                new ResultProvider()
        );
        System.out.println("Start future get");
        future.run();
        IResult iResult = future.get();
        iResult.getResult(INTERESTING_METHODS).forEach(methodProfilingWindowResult -> {
            System.out.println(methodProfilingWindowResult.getMethod().getType().getFullName());
            System.out.println(methodProfilingWindowResult.getRatioOfActualSamples().longValue());
        });
        System.out.println(iResult.getResult(MOST_INTERESTING_METHOD).getMethodName());
        System.out.println(iResult.getResult(MOST_INTERESTING_METHOD).getFormalDescriptor());
        System.out.println(iResult.getResult(MOST_INTERESTING_METHOD).getType().getFullName());
        System.out.println(iResult.getSolution());
        System.out.println(iResult.getSummary());
        System.out.println(ResultToolkit.populateMessage(iResult, iResult.getSummary(), false ));
        assertNotNull(iResult);
    }

}