# jfr-analyzer-mcp

A Model Context Protocol (MCP) server for analyzing Java Flight Recorder (JFR) files. This server provides tools to analyze JFR recordings and generate comprehensive performance reports using Java Mission Control's rule-based analysis.

## Features

- **JFR File Analysis**: Load and analyze Java Flight Recorder files
- **Rule-Based Reports**: Generate reports using JMC's built-in analysis rules
- **MCP Integration**: Exposes analysis capabilities as MCP tools for AI assistants
- **Performance Insights**: Provides summaries, explanations, and solutions for performance issues

## Usage

This MCP server exposes these tools:

- **getReport**: Analysis report for a JFR file
  - `jfrFilePath` (required): absolute path to the JFR file
  - `minSeverity` (optional, default `INFO`): `WARNING`, `INFO`, or `OK`. Keeps results at least this severe.
  - `includeIgnored` (optional, default `false`): when `true`, also include `NA` and `IGNORE` results
  - `compact` (optional, default `true`): one line per rule. `false` prints a block per rule and omits empty explanation or solution lines.
  - `redact` (optional, default `true`): redact the user home path, user name, and email addresses
  - `fromMillis` / `toMillis` (optional): inclusive epoch-millis window applied before the rules run
  - `format` (optional, default `text`): `text` or `json` (`id`, `severity`, `score`, `summary`, `evidence`)
  - `evidenceTop` (optional, default `5`): stacks or sites for the exception, allocation, hot-method, and I/O rules. `0` omits them.
  - `maxChars` (optional): cap the report size. JSON drops evidence and then summaries so the document stays valid.
  - Returns, by default, one line per kept rule: `[SEVERITY] score=<n or -> <ruleId> | <rule name> | <summary>`
- **eventTypes**: Every event type and its count, highest count first
- **events**: Events of one type, with an optional epoch-millis window, limit, and stack depth
- **aggregate**: Group one event type by `stack`, `thread`, or `field`, with optional numeric weight stats
- **timeseries**: Counts (and an optional numeric sum) in time buckets
- **compare**: Rule severity and score deltas, plus the largest per-hour event-rate deltas, between two recordings

A path may be one `.jfr` file or a repository directory of chunks. A missing or unreadable recording comes back as a tool error. An unfinished last chunk is skipped and named in a warning. If that chunk is the only file, the tool tells you to assemble the repository with `jfr assemble` after dropping the open chunk.

## Running the MCP Server

### Development Mode
Run the server in dev mode with live coding:

```shell script
./mvnw quarkus:dev
```

> **_NOTE:_**  Quarkus ships with a Dev UI, available in dev mode at <http://localhost:8080/q/dev/>.

### As MCP Server
To use this MCP server with an MCP client (like Claude Desktop), configure it in your MCP client settings:

```json
{
  "mcpServers": {
    "jfr-analyzer": {
      "command": "java",
      "args": [
        "-jar",
        "/path/to/jfr-analyzer-mcp-1.0.0-SNAPSHOT-runner.jar"
      ]
    }
  }
}
```

For development, you can also run:
```shell script
./mvnw quarkus:dev
```

Then configure your MCP client to connect to stdio.

## Packaging and Running

Build the application:

```shell script
./mvnw package
```

This produces the `quarkus-run.jar` file in `target/quarkus-app/`.

To build an _über-jar_ (recommended for MCP server deployment):

```shell script
./mvnw package -Dquarkus.package.jar.type=uber-jar
```

The _über-jar_ can be run with:
```shell script
java -jar target/*-runner.jar
```

### Using with Claude Desktop

1. Build the über-jar
2. Update Claude Desktop's `claude_desktop_config.json`:
```json
{
  "mcpServers": {
    "jfr-analyzer": {
      "command": "java",
      "args": [
        "-jar",
        "/Users/adit/development/projects/jfr-analyzer-mcp/target/jfr-analyzer-mcp-1.0.0-SNAPSHOT-runner.jar"
      ]
    }
  }
}
```
3. Restart Claude Desktop

## Native Executable

Create a native executable for faster startup and lower memory footprint:

```shell script
./mvnw package -Dnative
```

Or build in a container:
```shell script
./mvnw package -Dnative -Dquarkus.native.container-build=true
```

Run the native executable:
```shell script
./target/jfr-analyzer-mcp-1.0.0-SNAPSHOT-runner
```

Learn more: <https://quarkus.io/guides/maven-tooling>

## Testing

Run all tests:
```shell script
./mvnw test
```

Run specific test class:
```shell script
./mvnw test -Dtest=JfrAnalysisServiceTest
```

Run specific test method:
```shell script
./mvnw test -Dtest=JfrAnalysisServiceTest#loadRecording
```

## Technical Details

- **Java Version**: 21
- **Framework**: Quarkus 3.26.3
- **JMC Version**: 9.1.1
- **MCP Protocol**: stdio transport via quarkus-mcp-server-stdio

### Key Dependencies
- `quarkus-mcp-server-stdio`: MCP server integration
- `org.openjdk.jmc.*`: JMC libraries for JFR analysis
- `quarkus-cache`: Caching support
- `quarkus-arc`: CDI container

## Related Guides

- [Quarkus MCP Server](https://docs.quarkiverse.io/quarkus-mcp-server/dev/index.html): MCP server stdio integration
- [Quarkus Cache](https://quarkus.io/guides/cache): Application data caching
- [Java Flight Recorder](https://docs.oracle.com/javacomponents/jmc-5-4/jfr-runtime-guide/about.htm): JFR documentation
