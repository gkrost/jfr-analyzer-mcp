# JFR Hot Methods Analysis Documentation

This documentation explains how to analyze Java Flight Recorder (JFR) files to identify hot methods in your application using the OpenJDK Mission Control (JMC) libraries.

## Overview

Hot methods analysis is a performance profiling technique that identifies which methods in your Java application consume the most CPU time. By analyzing JFR recordings, you can pinpoint performance bottlenecks and optimize your code accordingly.

## Key Components

### 1. JfrLoaderToolkit

The `JfrLoaderToolkit` is the primary class for loading JFR files:

```java
import org.openjdk.jmc.flightrecorder.JfrLoaderToolkit;
import org.openjdk.jmc.common.item.IItemCollection;

// Load a JFR file
IItemCollection items = JfrLoaderToolkit.loadEvents(new File("path/to/recording.jfr"));
```

### 2. Execution Sample Filtering

Execution samples contain the profiling data needed for hot methods analysis:

```java
import org.openjdk.jmc.flightrecorder.jdk.JdkFilters;

// Filter for execution samples only
private static final IItemFilter EXECUTION_SAMPLE_FILTER = JdkFilters.EXECUTION_SAMPLE;
ItemCollection executionSamples = items.apply(EXECUTION_SAMPLE_FILTER);
```

### 3. Method Attributes

Several attributes are available for accessing method information:

- `JdkAttributes.STACK_TRACE_TOP_METHOD` - The method at the top of the stack trace
- `JdkAttributes.STACK_TRACE_TOP_CLASS_STRING` - The fully qualified class name of the top method
- `JdkAttributes.STACK_TRACE_TOP_PACKAGE` - The package of the top method

## Hot Methods Analysis Process

### Basic Analysis

1. **Load the JFR file** using `JfrLoaderToolkit.loadEvents()`
2. **Filter for execution samples** using `JdkFilters.EXECUTION_SAMPLE`
3. **Group by top method** using `JdkAttributes.STACK_TRACE_TOP_METHOD`
4. **Aggregate results** using `JdkAggregators.EXECUTION_SAMPLE_COUNT`

### Advanced Filtering

You can focus your analysis on specific packages or classes:

```java
// Filter by package
List<String> targetPackages = Arrays.asList("com.example.service");
IItemFilter packageFilter = createPackageFilter(targetPackages);

// Filter by class
List<String> targetClasses = Arrays.asList("com.example.utils.PerformanceUtils");
IItemFilter classFilter = createClassFilter(targetClasses);

// Combine filters
IItemFilter combinedFilter = ItemFilters.or(packageFilter, classFilter);
```

## Code Implementation

### Complete Example

```java
import org.openjdk.jmc.flightrecorder.JfrLoaderToolkit;
import org.openjdk.jmc.common.item.IItemCollection;
import org.openjdk.jmc.common.item.IItemFilter;
import org.openjdk.jmc.common.item.ItemFilters;
import org.openjdk.jmc.flightrecorder.jdk.JdkFilters;
import org.openjdk.jmc.flightrecorder.jdk.JdkAttributes;
import org.openjdk.jmc.flightrecorder.jdk.JdkAggregators;
import org.openjdk.jmc.common.item.ItemHistogram;
import org.openjdk.jmc.common.item.ItemHistogram.ItemHistogramBuilder;
import java.io.File;
import java.util.Arrays;
import java.util.List;

public class JfrHotMethodAnalyzer {
    
    private static final IItemFilter EXECUTION_SAMPLE_FILTER = JdkFilters.EXECUTION_SAMPLE;
    private static final ItemHistogramBuilder HOT_METHODS_HISTOGRAM = new ItemHistogramBuilder();
    
    static {
        HOT_METHODS_HISTOGRAM.addCountColumn();
        HOT_METHODS_HISTOGRAM.addPercentageColumn("HotMethods.Percentage", 
            JdkAggregators.EXECUTION_SAMPLE_COUNT, "Percentage", "Sample percentage over total");
    }
    
    public static IItemCollection loadJfrFile(String filePath) throws Exception {
        return JfrLoaderToolkit.loadEvents(new File(filePath));
    }
    
    public static ItemHistogram findHotMethods(IItemCollection items, 
                                              List<String> packageNames, 
                                              List<String> classNames) {
        // Filter items to only include execution samples
        IItemCollection executionSamples = items.apply(EXECUTION_SAMPLE_FILTER);
        
        // Apply package/class filters
        IItemFilter combinedFilter = createCombinedFilter(packageNames, classNames);
        IItemCollection filteredSamples = executionSamples.apply(combinedFilter);
        
        // Build histogram grouped by top method in stack trace
        return HOT_METHODS_HISTOGRAM.build(filteredSamples, JdkAttributes.STACK_TRACE_TOP_METHOD);
    }
    
    public static void main(String[] args) {
        try {
            // Load the JFR file
            IItemCollection items = loadJfrFile("path/to/your/recording.jfr");
            
            // Define packages and classes to focus on
            List<String> targetPackages = Arrays.asList(
                "com.example.service",
                "com.example.controller"
            );
            
            List<String> targetClasses = Arrays.asList(
                "com.example.utils.PerformanceUtils"
            );
            
            // Find hot methods in specific packages/classes
            ItemHistogram hotMethods = findHotMethods(items, targetPackages, targetClasses);
            
            // Print results
            hotMethods.forEach(entry -> {
                Object method = entry.getKey();
                long count = entry.getCount();
                double percentage = entry.getPercentage();
                System.out.printf("%s: %d samples (%.2f%%)%n", method, count, percentage);
            });
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
```

## Filtering Mechanisms

### Package Filtering

Package filtering allows you to focus on specific packages in your analysis:

```java
public static IItemFilter createPackageFilter(List<String> packageNames) {
    IItemFilter[] filters = packageNames.stream()
        .map(pkg -> (IItemFilter) ItemFilters.where(JdkAttributes.STACK_TRACE_TOP_PACKAGE, 
                   pkg::equals))
        .toArray(IItemFilter[]::new);
    return ItemFilters.or(filters);
}
```

### Class Filtering

Class filtering allows you to focus on specific classes:

```java
public static IItemFilter createClassFilter(List<String> classNames) {
    IItemFilter[] filters = classNames.stream()
        .map(className -> (IItemFilter) ItemFilters.where(JdkAttributes.STACK_TRACE_TOP_CLASS_STRING, 
                     className::equals))
        .toArray(IItemFilter[]::new);
    return ItemFilters.or(filters);
}
```

## Aggregation and Grouping

### Histogram Building

The `ItemHistogramBuilder` is used to group and aggregate execution samples:

```java
private static final ItemHistogramBuilder HOT_METHODS_HISTOGRAM = new ItemHistogramBuilder();

static {
    // Add count column to show number of samples per method
    HOT_METHODS_HISTOGRAM.addCountColumn();
    // Add percentage column to show percentage of total samples
    HOT_METHODS_HISTOGRAM.addPercentageColumn("HotMethods.Percentage", 
        JdkAggregators.EXECUTION_SAMPLE_COUNT, "Percentage", "Sample percentage over total");
}
```

### Aggregators

Key aggregators for hot methods analysis:

- `JdkAggregators.EXECUTION_SAMPLE_COUNT` - Counts the number of execution samples
- Custom aggregators can be created for more complex analysis

## Best Practices

1. **Focus Your Analysis**: Use package and class filtering to concentrate on relevant parts of your application
2. **Consider Sample Frequency**: Higher frequency sampling provides more accurate results but larger files
3. **Compare Results**: Analyze multiple recordings to identify consistent performance patterns
4. **Combine with Other Metrics**: Use hot methods analysis alongside memory and I/O profiling for comprehensive performance optimization

## Troubleshooting

### Common Issues

1. **File Not Found**: Ensure the JFR file path is correct
2. **Corrupted Files**: Verify the JFR file is not corrupted
3. **Filtering Issues**: Check that package and class names match exactly

### Error Handling

Always wrap JFR operations in try-catch blocks:

```java
try {
    IItemCollection items = JfrLoaderToolkit.loadEvents(new File(filePath));
    // Analysis code here
} catch (IOException | CouldNotLoadRecordingException e) {
    System.err.println("Error loading JFR file: " + e.getMessage());
    e.printStackTrace();
}
```

## Conclusion

This documentation provides a comprehensive guide to analyzing hot methods in JFR files using the OpenJDK Mission Control libraries. By following these practices, you can effectively identify and optimize performance bottlenecks in your Java applications.