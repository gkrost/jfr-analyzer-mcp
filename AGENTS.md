# Agent Guidelines for jfr-analyzer-mcp

## Build, Test, and Development Commands

### Build
```bash
./mvnw clean package
./mvnw package -Dquarkus.package.jar.type=uber-jar
```

### Testing
```bash
# Run all tests
./mvnw test

# Run single test class
./mvnw test -Dtest=JfrAnalysisServiceTest

# Run single test method
./mvnw test -Dtest=JfrAnalysisServiceTest#loadRecording
```

### Development
```bash
# Run in dev mode with live coding
./mvnw quarkus:dev

# Run specific tests in dev mode
./mvnw test -Dtest=ClassName -Dquarkus.profile=dev
```

### Native Compilation
```bash
./mvnw package -Dnative
./mvnw package -Dnative -Dquarkus.native.container-build=true
```

## Code Style Guidelines

### Naming Conventions
- **Classes:** PascalCase (e.g., JfrAnalysisService, JfrAnalyzerTool)
- **Methods:** camelCase (e.g., loadRecording, findHotMethods, methodSampler)
- **Variables:** camelCase (e.g., filePath, items, iResult)
- **Constants:** UPPER_SNAKE_CASE (e.g., INTERESTING_METHODS, MOST_INTERESTING_METHOD)
- **Packages:** lowercase reverse domain notation (e.g., id.mahaat.jfranalyzer)

### Imports
- Prefer specific imports over wildcard imports
- Group imports: standard java, third-party libraries, then static imports at bottom
- Example ordering: java.* → jakarta.* → org.openjdk.jmc.* → io.quarkus.* → static imports

### Formatting
- **Indentation:** 4 spaces (no tabs)
- **Line length:** Default to ~120 characters
- **Blank lines:** One blank line between methods, two between class members if needed
- **Braces:** Opening brace on same line, closing brace on new line

### Type System
- **Java version:** 21
- **Explicit types:** Use explicit types for method returns and parameters
- **Generics:** Use diamond operator when possible (e.g., new ArrayList<>())
- **Interfaces:** Use interfaces for return types (IItemCollection, IResult, RunnableFuture)

### Annotations
- `@Singleton`: For CDI beans (service classes)
- `@Tool`: For MCP server tool methods
- `@ToolArg`: For tool parameters
- `@Test`: For JUnit test methods
- `@Inject`: For dependency injection (if using field injection, though constructor injection preferred)

### Error Handling
- Declare specific exceptions in throws clause (Exception, ExecutionException, InterruptedException)
- Throw exceptions directly without wrapping unless adding context
- Validate input parameters and throw exceptions with descriptive messages
- Example: `if (!file.exists()) { throw new Exception("File doesn't exists"); }`

### Dependency Injection
- Use constructor injection for dependencies
- Mark injectable classes with `@Singleton`
- Example:
```java
@Singleton
public class JfrAnalyzerTool {
    private final JfrAnalysisService analysisService;
    public JfrAnalyzerTool(JfrAnalysisService analysisService) {
        this.analysisService = analysisService;
    }
}
```

### Testing
- Use JUnit 5 (`org.junit.jupiter.api.Test`)
- Test class naming: `ClassNameTest` (e.g., JfrAnalysisServiceTest)
- Direct instantiation for simple tests: `service = new JfrAnalysisService()`
- Use assertions from `org.junit.jupiter.api.Assertions` (assertEquals, assertNotNull, etc.)
- Print statements acceptable for debugging test output
- Test resources go in `src/test/resources/`

### Quarkus Specifics
- Quarkus 3.26.3
- Use `@ApplicationScoped` or `@Singleton` for CDI beans
- Configuration in `src/main/resources/application.properties`
- MCP Server via `quarkus-mcp-server-stdio`
- Use CDI for dependency injection, avoid manual instantiation in production code

### JMC (Java Mission Control) Integration
- Version: 9.1.1
- Main packages: org.openjdk.jmc.common.*, org.openjdk.jmc.flightrecorder.*
- Key interfaces: IItemCollection, IResult, IPreferenceValueProvider
- Load recordings using: `JfrLoaderToolkit.loadEvents(file)`
- Rule-based analysis: Use `RunnableFuture<IResult>` with JMC rules

### File Structure
- Main code: `src/main/java/id/mahaat/jfranalyzer/`
- Test code: `src/test/java/id/mahaat/jfranalyzer/`
- Resources: `src/main/resources/` and `src/test/resources/`
- Build output: `target/` directory

### Common Patterns
- Service classes handle business logic
- Tool classes expose MCP server endpoints
- Use IItemCollection for JFR event data manipulation
- Apply JMC rules with RunnableFuture pattern: createEvaluation → run → get
