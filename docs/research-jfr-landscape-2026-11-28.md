> Research by an agent session (web search and primary sources), 2026-11-28. Every non-obvious claim cites its source; unchecked items are marked **[unverified]** and listed in §4.
> Checked by hand before adding it here (GitHub API, 2026-11-28):
> - `btraceio/jafar` is Apache-2.0, was last pushed 2026-11-28 and has 71 stars; its `jfr-mcp` module exists.
> - `moditect/jfr-analytics` was last pushed 2023-06-08.
> - Cryostat's `pom.xml` pins `jfr-analytics` (JitPack SHA) and Calcite 1.34.0.
> - `mahaat/jfr-analyzer-mcp` (the upstream of this fork) has no licence.
> Companion documents: [field-evaluation-2026-11-28.md](field-evaluation-2026-11-28.md) and [benchmarks/](benchmarks/README.md).

# Non-ordinary JFR uses and the open-source tool landscape (research report, 2026-11-28)

Scope: Java Flight Recorder (JFR) on JDK 25/27, aimed at a long-running, Windows-first Kotlin/JVM desktop daemon that records with always-on JFR, plus an MCP server (`jfr-analyzer-mcp`, Quarkus + JMC 9.1.1 rules) that lets an LLM analyse recordings.
Method: web search and fetches of primary sources (JEPs through secondary mirrors where openjdk.org returned HTTP 403, OpenJDK mailing lists, JDK source on GitHub, official docs, repository pages, the GitHub REST API, and Maven Central directory listings).
Claims I could not verify are marked **[unverified]**. Dates are the ones I saw on 2026-11-28.

---

## Executive summary

1. **Someone has already built the MCP server we are trying to grow into.** JAFAR's `jfr-mcp` (Apache-2.0, Java 25+, pushed 2026-11-28) has 38 tools. They include JfrPath queries, flamegraph and callgraph aggregation, hot methods, USE and thread-state analysis, a `jfr_compare` baseline-vs-candidate diff, and heap-dump, pprof and OTLP readers. Its companion `jfr-shell` has an LLM `ask` mode that redacts result data by default and can run on local Ollama. We should evaluate it before building more of our own. ([README](https://github.com/btraceio/jafar/blob/main/jfr-mcp/README.md), [blog](https://jbachorik.github.io/posts/jfr-mcp-serve))
2. **SQL over JFR is production-proven.** Cryostat 4.2 (June 2026) ships SQL analytics on archived recordings ([Red Hat](https://developers.redhat.com/articles/2026/06/02/red-hat-build-cryostat-42-enhanced-java-monitoring-openshift)). Its `pom.xml` depends on `moditect/jfr-analytics` (pinned to a JitPack commit SHA) and Calcite 1.34.0 ([pom](https://raw.githubusercontent.com/cryostatio/cryostat/main/pom.xml)). jfr-analytics itself has had no commit since 2023-06-08, so we would have to vendor it.
3. **Rule reports give symptoms. Pre-aggregated evidence gives causes.** Agents burn tokens because they parse `jfr print` text themselves. The fix is server-side aggregation tools, each accepting a time window, a thread filter, a stack-depth limit and an output budget. The JDK's own `jfr view` (70 predefined views in JDK 21, query-language based) is a cheap first step ([Gahlin](https://egahlin.github.io/2023/05/30/views.html)).
4. **On Windows, built-in JFR is effectively the only in-process option among the tools examined.** async-profiler supports Linux and macOS only ([repo](https://github.com/async-profiler/async-profiler)). JEP 509 CPU-time sampling is Linux-only ([JEP 509 via search](https://openjdk.org/jeps/509)). Datadog and Pyroscope both fall back to JFR on Windows ([Datadog](https://docs.datadoghq.com/profiler/profiler_troubleshooting/java/), [Pyroscope](https://grafana.com/docs/pyroscope/latest/configure-client/language-sdks/java/)).
5. **JDK 25 changed what custom events can do.** `@Throttle` rate-limits events, `@Contextual` attaches application context (such as a sync-operation id) to JDK events on the same thread, `report-on-exit` prints a view at JVM exit, and JEP 520 adds exact method timing and tracing that can be switched on through `jcmd` ([Gahlin JDK 25](https://egahlin.github.io/2025/05/31/whats-new-in-jdk-25.html), [JDK-8356699](https://bugs.openjdk.org/browse/JDK-8356699)).
6. **Privacy is moving into the JVM.** JDK 27's JEP 536 redacts sensitive command-line arguments, environment variables and system properties by default. Custom filters go in `-XX:FlightRecorderOptions` (`redact-key`, `redact-arguments`, `+` to keep the defaults, `none` to disable, `@file`). Custom events and file paths are still our responsibility. ([inside.java JDK 27](https://inside.java/2026/09/12/jdk-27-runtime-updates/), [Gahlin 26/27](https://egahlin.github.io/2026/05/26/whats-new-in-jdk-26-27.html))
7. **Recordings survive crashes only if we place the repository ourselves.** The default repository is the system temporary directory (`%TEMP%` on Windows). Set the repository and `preserve-repository=true` (JDK 21) where the JDK takes them: at startup with `-XX:FlightRecorderOptions:repository=<dir>,preserve-repository=true`, or on a running JVM with `jcmd <pid> JFR.configure repositorypath=<dir> preserve-repository=true` before `JFR.start`. `JFR.start` has no such options: it reads `repository=` and `preserve-repository=` as unknown event settings, ignores the first silently and only warns for the second (checked on Zulu 27, 2026-11-29). Then use `jfr assemble` and `jfr disassemble` for recovery ([java man page](https://docs.oracle.com/en/java/javase/25/docs/specs/man/java.html), [jfr man page](https://man.archlinux.org/man/jfr-openjdk27.1.en.txt)). Current JDK source names in-progress chunks `.jfr`, not `.part` ([ChunkFilename.java](https://raw.githubusercontent.com/openjdk/jdk/master/src/jdk.jfr/share/classes/jdk/jfr/internal/management/ChunkFilename.java)).
8. **JfrUnit has stalled, but its idea holds.** The last release was 1.0.0.Alpha2 (2021-12-23) and the last commit 2023-01-01 ([Maven Central](https://search.maven.org/solrsearch/select?q=g:org.moditect.jfrunit&core=gav&rows=6&wt=json), [commits](https://github.com/moditect/jfrunit/commits/main)). The idea of asserting allocation, I/O bytes and event counts instead of wall-clock time ([Morling](https://www.morling.dev/blog/towards-continuous-performance-regression-testing/)) is easy to rebuild on the JDK API.
9. **We are on JMC 9.1.1.** The JMC core libraries are at 9.1.2 on Maven Central (2026-01-16), a maintenance release with updated third-party libraries ([Maven Central](https://repo1.maven.org/maven2/org/openjdk/jmc/flightrecorder.rules.jdk/), [Azul notes](https://docs.azul.com/azul-mission-control/releases/9.1.2)). JMC 10 is in development ([wiki](https://wiki.openjdk.org/x/VwAMBQ)).
10. **JFR-plus-LLM is now a crowded field,** mostly small and young: jafar, Jeffrey "Microscope MCP", cryostat-mcp, jfr-performance-mcp, javaperf, and others. The recurring design lesson is the same everywhere: give the model measured facts, separated from interpretation ([jfr-performance-mcp](https://github.com/rvsoni/jfr-performance-mcp), [yCrash webinar](https://blog.ycrash.io/jfr-ai-java-performance-troubleshooting-webinar/)).

---

## 1. Non-ordinary and smart JFR uses

### 1.1 Event streaming: in-process, sidecar, remote

- **In-process (`RecordingStream`, JEP 349, JDK 14).**
  - JEP 349 added `EventStream` and `RecordingStream`. `EventStream.openRepository()` streams the current JVM's own repository, and `openRepository(Path)` streams another JVM's repository directory ([JEP 349](https://openjdk.org/jeps/349), [Oracle guide](https://docs.oracle.com/en/java/javase/23/jfapi/create-event-stream-process-passive.html)).
  - Smart uses:
    - turning JFR events into metrics, as OpenTelemetry's `runtime-telemetry` does on Java 17+ (experimental, off by default) ([OTel explorer](https://explorer.opentelemetry.io/java-agent/instrumentation/runtime-telemetry));
    - health checks inside the daemon;
    - anomaly-triggered snapshots.
- **Sidecar on the same machine.**
  - Another process can tail the daemon's disk repository with `EventStream.openRepository(path)` ([Oracle: external process](https://docs.oracle.com/en/java/javase/23/jfapi/create-event-stream-external-process.html)).
  - This would suit a tray client that watches the daemon without JMX.
- **Remote over JMX (`RemoteRecordingStream`, JDK 16).**
  - It mirrors the remote repository to local disk through `FlightRecorderMXBean.readStream`, about once per second.
  - `setMaxAge` and `setMaxSize` keep the local copy, so data survives a crash of the monitored JVM.
  - `onMetadata` exposes event types ([Gahlin 2021](https://egahlin.github.io/2021/05/17/remote-recording-stream.html), [javadoc](https://cr.openjdk.org/~alanb/sc-jdk26/api/jdk.management.jfr/jdk/management/jfr/RemoteRecordingStream.html)).
- **Interactive tools built on streaming.**
  - Gahlin's "Method Tracer" Swing app uses JMX, Event Streaming and Remote Recording Streaming together with the JDK 25 MethodTiming and MethodTrace events ([JDK 25 post](https://egahlin.github.io/2025/05/31/whats-new-in-jdk-25.html), [repo](https://github.com/flight-recorder/method-tracer)).

### 1.2 Continuous production profiling built on JFR

| Vendor / project | How JFR is used | Source |
|---|---|---|
| Datadog | The native profiler is Linux-only. JFR covers Windows and macOS and is the Linux fallback. The Datadog profiler uses the JDK 25 `jdk.CPUTimeSample` event when it is available. | [troubleshooting](https://docs.datadoghq.com/profiler/profiler_troubleshooting/java/), [Datadog blog 2026-07-22](https://www.datadoghq.com/blog/engineering/jfr-cpu-time-profiling/) |
| Grafana Pyroscope | The Java agent uses async-profiler with JFR as its output format. The docs mention a "JFR profiler used on Windows" that does not support OTLP export. | [docs](https://grafana.com/docs/pyroscope/latest/configure-client/language-sdks/java/), [repo](https://github.com/grafana/pyroscope-java) |
| Microsoft Azure | The Application Insights Java Profiler records JFR on demand or on CPU, memory or request-SLA triggers. OpenJ9 is not supported. | [Microsoft Learn](https://learn.microsoft.com/en-us/azure/azure-monitor/app/java-standalone-profiler), [2023 preview](https://techcommunity.microsoft.com/t5/azure-observability-blog/application-insights-java-profiler-april-2023-public-preview/ba-p/3801416) |
| Microsoft jfr-streaming → OTel | A low-level library to control JFR over an MBean server without depending on `jdk.jfr`. It was contributed to OTel contrib as `jfr-connection`; the original repo was archived on 2026-06-11. | [repo](https://github.com/microsoft/jfr-streaming), [OTel contrib CHANGELOG](https://github.com/open-telemetry/opentelemetry-java-contrib/blob/main/CHANGELOG.md) |
| Red Hat Cryostat | Manages JFR for Kubernetes and OpenShift: smart triggers (MBean conditions, now also a ConfigMap label), an agent "harvester" that pushes JFR periodically and on JVM exit, and SQL analytics. | [Cryostat 4.2](https://developers.redhat.com/articles/2026/06/02/red-hat-build-cryostat-42-enhanced-java-monitoring-openshift), [4.0 news](https://groups.google.com/g/cryostat-development/c/dqjZi_DCA8A) |
| Elastic | APM "inferred spans" use async-profiler wall-clock JFR files. Elastic calls the feature experimental, and it does not work past Java 23 on the old async-profiler. EDOT carries the OTel inferred-spans extension instead. | [Elastic docs](https://www.elastic.co/docs/reference/apm/agents/java/config-profiling), [forum](https://discuss.elastic.co/t/elastic-apm-java-agent-on-java-25-with-inferred-spans/383042) |
| OpenTelemetry | No official Collector "JFR receiver" found. Profiles enter through OTLP, a signal still alpha/development. async-profiler 4.5+ and a community Java-agent extension emit OTLP profiles. | [oneuptime (secondary)](https://oneuptime.com/blog/post/2026-02-06-instrument-java-continuous-profiling-otel-profiling-signal/view), [otel-jfr-extension](https://github.com/sfc-gh-pnguyen/otel-jfr-extension), [async-profiler releases](https://github.com/async-profiler/async-profiler/releases) |
| Amazon CodeGuru Profiler | **[unverified]** I found no evidence that it uses JFR. Its docs describe an agent that periodically samples thread stacks. | [AWS docs](https://docs.aws.amazon.com/codeguru/latest/profiler-ug/integrating-with-java.html) |

**Pattern worth copying from Azure and Cryostat: trigger-based dumps.**
- Keep a bounded ring recording (`maxage` / `maxsize`).
- Dump it when an application-level condition fires, for example a sync stall, a CPU or RSS threshold, or a request over its SLA.

### 1.3 Custom application events as structured telemetry

- **Business and request events.**
  - Morling's REST-monitoring example uses custom events per request. A companion repo streams them into metrics ([post, 2020-01-29](https://morling.dev/blog/rest-api-monitoring-with-custom-jdk-flight-recorder-events), [repo](https://www.github.com/gunnarmorling/jfr-custom-events)).
  - Quarkus records JFR events that carry the OpenTelemetry trace id and span id ([Quarkus JFR guide](https://quarkus.io/version/3.33.4-emergency/guides/jfr/)).
- **`@Contextual` (JDK 25).** Fields of a custom "span" event are attached to JDK events that fire on the same thread while the span is open, for example lock contention, I/O or exceptions, and `jfr print` shows them ([JDK-8356699](https://bugs.openjdk.org/browse/JDK-8356699), [JDK 25 post](https://egahlin.github.io/2025/05/31/whats-new-in-jdk-25.html)). For us, this ties a slow `jdk.FileWrite` to a specific sync operation.
- **`@Throttle("300/s")` (JDK 25).**
  - Rate-limits high-volume custom events.
  - Call `shouldCommit()` before populating the event; throttled event objects cannot be reused.
  - It can be turned off with `#throttle=off` ([JDK 25 post](https://egahlin.github.io/2025/05/31/whats-new-in-jdk-25.html)).
- **Configuring events without code changes.**
  - `jfr configure +my.Event#threshold=1ms` adds a setting for a custom event.
  - `settings=none,+jdk.SocketRead#enabled=true` starts from an empty configuration ([Gahlin ergonomics](https://egahlin.github.io/2022/05/31/improved-ergonomics.html)).
- **Instrumentation-free events.**
  - JEP 520 method timing and tracing (section 1.9).
  - The JMC Agent injects events through bytecode; Morling used it for SQL tracing ([Morling](https://www.morling.dev/blog/towards-continuous-performance-regression-testing/), [JMC repo agent/](https://github.com/openjdk/jmc)).

### 1.4 JFR as a test oracle and in CI regression testing

- **JfrUnit.**
  - A JUnit 5 extension: `@JfrEventTest`, `@EnableEvent`, matchers such as `withTime` and `containStackFrame`, a Spock DSL, and a Quarkus integration ([repo](https://github.com/moditect/jfrunit)).
  - The project is dormant (section 2).
- **Morling's method (2020).**
  - Assert proxies that do not depend on wall-clock time: allocated bytes per request from the TLAB events, and database socket read/write event counts and bytes on the DB port.
  - Two regressions it caught: a REST call that pulled in a Jackson mapper, and an eagerly loaded `@Lob` column.
  - His caveats: it detects change, not absolute problems; it misses contention; timer-based events vary by machine ([post](https://www.morling.dev/blog/towards-continuous-performance-regression-testing/)).
- **QuickPerf.** JFR-based test annotations; `@ExpectNoJvmIssue` evaluates JMC rules. The wiki was last edited 2021-09 **[current status unverified]** ([wiki](https://github.com/quick-perf/doc/wiki/JVM-annotations)).
- **JMH `-prof jfr`.** Writes a `.jfr` per trial for analysis in JMC ([jmh-dev](https://mail.openjdk.org/pipermail/jmh-dev/2020-September/002991.html)).

### 1.5 Containers and Kubernetes

- **Container events.** `jdk.ContainerCPUUsage`, `jdk.ContainerMemoryUsage` and `jdk.ContainerConfiguration` come from JDK-8203359 (2021, probably JDK 17 **[unverified]**) ([review](https://mail.openjdk.org/pipermail/core-libs-dev/2021-May/077728.html)). JDK 27 adds a `hostMemoryUsage` field to `jdk.ContainerMemoryUsage` ([Gahlin 26/27](https://egahlin.github.io/2026/05/26/whats-new-in-jdk-26-27.html)).
- **Cryostat.**
  - Operator or Helm install; the agent can run as an init container.
  - Agent instances are nested under Pod, Deployment and Namespace.
  - Supports async-profiler sessions (beta) and SQL analytics ([4.2](https://developers.redhat.com/articles/2026/06/02/red-hat-build-cryostat-42-enhanced-java-monitoring-openshift), [4.0](https://groups.google.com/g/cryostat-development/c/dqjZi_DCA8A)).
- **Oracle JMS.** Inside.java covers JVM diagnostics for Kubernetes with Java Management Service ([2026-03-13](https://inside.java/2026/03/13/jms-secure-scalable-jvm/)). This is a lead only; I did not read it.

### 1.6 Android, GraalVM Native Image, OpenJ9

- **Android / ART.** I found no evidence of JFR support. The Android-side alternatives are Perfetto (ART heap dumps, Java heap sampling) and simpleperf ([Perfetto](https://perfetto.dev/docs/quickstart/android-tracing)).
- **GraalVM Native Image (GraalVM 25 docs).** ([GraalVM JFR](https://www.graalvm.org/jdk25/reference-manual/native-image/debugging-and-diagnostics/JFR/))
  - Must be enabled at build time with `--enable-monitoring=jfr`.
  - Custom events and streaming work, but streamed events have no stack traces.
  - `OldObjectSample` is partial, without GC-root paths.
  - Events implemented by bytecode instrumentation on HotSpot, such as file I/O and exceptions, are missing.
  - Several events require Serial GC.
  - **Not available on Windows.**
- **Eclipse OpenJ9.** ([OpenJ9 docs](https://eclipse.dev/openj9/docs/xxflightrecorder/), [IBM cookbook](https://publib.boulder.ibm.com/httpserv/cookbook/Major_Tools-OpenJDK_Mission_Control.html))
  - JFR is a technology preview: Linux x64 and AArch64 in 0.49, all platforms in 0.51.
  - Control is through `jcmd` only.
  - The event set is restricted; there is no `-XX:StartFlightRecording`, no JFR API, no JMX control and no streaming.

### 1.7 Security and forensics

- **Event catalogue.** ([dev.java](https://dev.java/learn/security/monitor/), [FOSDEM 2025 slides](https://fosdem.org/2025/events/attachments/fosdem-2025-5261-monitoring-security-operations-with-jdk-flight-recorder-events/slides/236845/JFR_FOSDE_uzSlfX3.pdf))
  - Off by default: `jdk.SecurityPropertyModification`, `jdk.TLSHandshake`, `jdk.X509Validation`, `jdk.X509Certificate`.
  - On by default: `jdk.InitialSecurityProperty` (JDK 20).
  - Also `jdk.SecurityProviderService`; its default differs between JDK builds.
  - `jdk.Deserialization` (JDK 17) records object deserialization ([SAP catalog 17](https://sap.github.io/jfrevents/17.html)).
  - `jdk.ProcessStart` (JDK-8222000) records pid, directory and command ([test](https://cr.openjdk.java.net/~egahlin/8222000/test/jdk/jdk/jfr/event/os/TestProcessStart.java.html)).
- **JDK 26 auditing.** `jdk.ClassDefine` gains a `source` field giving the location a class was loaded from, for example the JAR ([Gahlin 26/27](https://egahlin.github.io/2026/05/26/whats-new-in-jdk-26-27.html)).
- **JDK 22.** `jdk.DeprecatedInvocation` (on by default) records only calls that actually execute. Its view is `deprecated-methods-for-removal` ([Gahlin](https://egahlin.github.io/2024/05/31/deprecated-event.html)).
- **The flip side.** Recordings are themselves sensitive artifacts (section 1.11).

### 1.8 JFR combined with LLMs and AI

- **MCP servers.** See the table in section 2; the design patterns that matter are below.
- **jafar `jfr-shell ask`.** It runs JfrPath queries step by step and saves a re-runnable `.jfrs` transcript. Result data is redacted by default, `--dry-run` shows what would be sent, and an Ollama backend keeps everything local ([README](https://raw.githubusercontent.com/btraceio/jafar/main/README.md)).
- **jfr-performance-mcp.** Read-only by design. It separates measured facts from interpretation and recommendations, and words its confidence carefully ([repo](https://github.com/rvsoni/jfr-performance-mcp)).
- **yCrash ("Deterministic AI").** Deterministic analysis runs first, then a generative model. Their stated reason is that raw JFR overwhelms LLMs. These are commercial webinars ([2026-07](https://blog.ycrash.io/jfr-ai-java-performance-troubleshooting-webinar/), [2026-08](https://blog.ycrash.io/jfr-analysis-using-ai-webinar/)).
- **JavaOne 2026 session.** Covers streaming live JFR data into an AI model; the example is simulated and no repository is given ([inside.java](https://inside.java/2026/06/02/jfr-ai-monitor/)).
- **Commercial.** JProfiler ships an MCP server that requires a licence ([JProfiler help](https://www.ej-technologies.com/resources/jprofiler/help/doc/main/mcp.html)).

### 1.9 JDK tooling we underuse

- **`jfr view` and `jcmd <pid> JFR.view` (JDK 21).** ([Gahlin](https://egahlin.github.io/2023/05/30/views.html), [man page](https://man.archlinux.org/man/jfr-openjdk27.1.en.txt))
  - 70 predefined views, for example `hot-methods`, `allocation-by-site`, `gc-pauses`, `contention-by-*` and `system-processes`.
  - `--verbose` shows the query behind a view; `--width`, `--truncate` and `--cell-height` control formatting.
  - On a live JVM, a view covers by default the last 32 MB of data but no more than 10 minutes back (`maxage` / `maxsize`).
  - User-defined views are not supported. A `jfr query` command exists only in debug builds since JDK 25 ([JDK-8365815](https://bugs.openjdk.org/browse/JDK-8365815)).
- **`jfr scrub` (JDK 19, JDK-8271585).**
  - Filters are `--include/--exclude-events`, `--include/--exclude-categories` and `--include/--exclude-threads` (glob), applied in order ([JDK-8271585](https://bugs.openjdk.org/browse/JDK-8271585), [Sip of Java](https://inside.java/2022/10/03/sip068/)).
  - Since JDK 25 it prints how many events it removed.
  - It removes whole events, not individual fields.
  - Gahlin's 2026 post says "since JDK 21"; the CSR targets 19.
- **`jfr configure` (JDK 17).**
  - `--interactive` wizard, `option=value` and `event#setting=value`, merging with `--input a.jfc,b.jfc`.
  - The same options can be given to `-XX:StartFlightRecording` and `JFR.start` ([Gahlin](https://egahlin.github.io/2022/05/31/improved-ergonomics.html), [JDK-8265272](https://bugs.openjdk.org/browse/JDK-8265272)).
- **`jfr assemble` and `jfr disassemble`.**
  - `assemble` builds a recording from repository chunks after a crash.
  - `disassemble` splits a broken or oversized file so a bad chunk can be dropped (`--max-chunks`, `--max-size`).
  - Other useful subcommands: `jfr summary`, `jfr metadata`, `jfr print --json/--xml/--exact` ([man page](https://man.archlinux.org/man/jfr-openjdk27.1.en.txt)).
- **JDK 25 additions.** ([JDK 25 post](https://egahlin.github.io/2025/05/31/whats-new-in-jdk-25.html))
  - `report-on-exit=<view>` prints a view to the console at JVM exit.
  - `-XX:StartFlightRecording:help` (JDK 24) lists the options.
- **JEP 520 Method Timing & Tracing (JDK 25).**
  - New events `jdk.MethodTiming` and `jdk.MethodTrace`, plus `method-timing=` and `method-trace=` options.
  - Example: `-XX:StartFlightRecording:method-timing=::<clinit>,filename=clinit.jfr`, then `jfr view method-timing clinit.jfr`.
  - Runtime: `jcmd <pid> JFR.start method-timing=@jakarta.ws.rs.GET`.
  - Staying under JFR's 1% overhead target was explicitly not a goal ([InfoQ](https://www.infoq.com/news/2025/09/java25-released), [JDK-8356994](https://bugs.openjdk.org/browse/JDK-8356994), [search summary of the JEP](https://openjdk.org/jeps/520)).
  - **[Final annotation-filter syntax unverified; the `@annotation` examples come from the draft and the implementation issue.]**
- **JEP 509 CPU-time profiling (JDK 25, experimental, Linux only).**
  - New event `jdk.CPUTimeSample`, driven by SIGPROF; it also samples native and FFM frames.
  - Throttle defaults: 500/s in default settings, 10 ms in `profile.jfc`.
  - `jdk.CPUTimeSamplesLost` counts dropped samples.
  - Its view is `cpu-time-hot-methods`.
  - **Not available on Windows** ([JEP 509 via search](https://openjdk.org/jeps/509), [JDK 25 post](https://egahlin.github.io/2025/05/31/whats-new-in-jdk-25.html)).
  - **[Whether JDK 26/27 lifted the experimental or Linux-only status: unverified.]**
- **JEP 518 Cooperative Sampling (JDK 25).**
  - Stacks are walked at safepoints without the usual safepoint bias, which is safer with ZGC and scales better.
  - New event `jdk.SafepointLatency` ([JDK 25 post](https://egahlin.github.io/2025/05/31/whats-new-in-jdk-25.html)).

### 1.10 What is new in JDK 26 and 27

- **JDK 26: no JFR JEPs, mostly maintenance** ([Gahlin](https://egahlin.github.io/2026/05/26/whats-new-in-jdk-26-27.html)).
  - New `jdk.ClassDefine.source` field.
  - New `jdk.FinalFieldMutation` event, related to JEP 500.
  - New `jdk.StringDeduplication` event.
- **JDK 27 (GA 2026-09-15** ([InfoQ](https://www.infoq.com/news/2026/08/java-27-so-far/))**).**
  - **JEP 536, In-Process Data Redaction.** Enabled by default for JVM arguments, environment variables and system properties. Filters are case-insensitive globs.
    - Option spelling: inside.java writes `redact-arguments`, Gahlin writes `redact-argument`. Check the exact name with `-XX:FlightRecorderOptions:help` ([inside.java](https://inside.java/2026/09/12/jdk-27-runtime-updates/), [Gahlin](https://egahlin.github.io/2026/05/26/whats-new-in-jdk-26-27.html)).
  - New `-XX:FlightRecorderOptions:help` option.
  - `jdk.ContainerMemoryUsage.hostMemoryUsage` field.
  - `jdk.OldObjectSample` is **disabled under generational ZGC** (JDK-8382740) ([inside.java](https://inside.java/2026/09/12/jdk-27-runtime-updates/)).
  - `jdk.SystemProcess` reportedly no longer emits command-line arguments (JDK-8384164). **[Reported only in a search snippet of Oracle's consolidated JDK 27 release notes; the page returned 403, so unverified.]**
  - Value-event support was postponed.
- **JDK 28.** No JFR JEP targeted as of August 2026 ([InfoQ](https://www.infoq.com/news/2026/08/java-27-so-far/)).

### 1.11 Leak hunting and native memory

- **Old-object sampling.**
  - Use `path-to-gc-roots=true` on `-XX:StartFlightRecording` or on `JFR.dump`, then `jfr print --events OldObjectSample` ([JDK-8215771](https://bugs.openjdk.org/browse/JDK-8215771), [Oracle troubleshooting](https://docs.oracle.com/en/java/javase/11/troubleshoot/troubleshooting-memory-leaks.html)).
  - The GC-root search is costly and has had slowness and stack-overflow fixes ([JDK-8373096 thread](https://mail.openjdk.org/archives/list/hotspot-jfr-dev@openjdk.org/thread/ZD4Q5TVBOO5D7DS2AVHUCC7DFXOZI4EN)).
  - `old-object-queue-size` defaults to 256 ([java man page](https://docs.oracle.com/en/java/javase/25/docs/specs/man/java.html)).
- **Thread leaks via SQL.** A `LEFT JOIN` of `jdk.ThreadStart` to `jdk.ThreadEnd`, grouped by truncated stack trace ([Morling 2023-02-28](https://morling.dev/blog/finding-java-thread-leaks-with-jdk-flight-recorder-and-bit-of-sql)).
- **Native memory events.** ([JDK-8157023](https://mail.openjdk.org/pipermail/hotspot-dev/2022-December/067737.html), [Morling 2023-12-17](https://morling.dev/blog/tracking-java-native-memory-with-jdk-flight-recorder))
  - `jdk.NativeMemoryUsage` and `jdk.NativeMemoryUsageTotal` (JDK 20) need `-XX:NativeMemoryTracking`; per Morling, per-type data needs `detail`.
  - The NMT overhead cited is 5-10%, so not for always-on use.
  - JDK 21 adds a Resident Set Size event, which is cheap to keep on.

### 1.12 Privacy

**Events that carry personal or host data:**
- `jdk.JVMInformation`: JVM and Java arguments, recorded at the start of every chunk ([SAP catalog 25](https://sap.github.io/jfrevents/25.html)).
- `jdk.InitialSystemProperty`: home and user paths, plus any `-D` secrets.
- `jdk.InitialEnvironmentVariable`.
- `jdk.SystemProcess`: the process list with command lines ([Gahlin views](https://egahlin.github.io/2023/05/30/views.html)).
- File and socket events (`jdk.FileRead`, `jdk.FileWrite`, `jdk.FileForce`, `jdk.SocketRead`, `jdk.SocketWrite`): paths and addresses.
- `jdk.ProcessStart`: command lines.
- `jdk.ClassDefine.source` (JDK 26).
- Thread names, and any custom-event fields.

**Removal and redaction tools:**
- `jfr scrub` removes whole events.
- JEP 536 redacts values at capture time for three event types (JDK 27).
- jafar's `io.jafar.tools.Scrubber` redacts **individual fields**, keyed by event type and a predicate, writing a scrubbed copy of the file ([README](https://raw.githubusercontent.com/btraceio/jafar/main/README.md)).

**OTLP profiles carry similar risks** ([systemshardening](https://www.systemshardening.com/articles/observability/otel-profiles-signal-security/), secondary).

---

## 2. Open-source tool landscape

Columns: activity is the latest push, release or commit I saw; stars come from the GitHub API where shown.

### 2.1 Core, parsers, converters and viewers

| Project | URL | License | Activity seen | Stars | Purpose | Relevance to us |
|---|---|---|---|---|---|---|
| JDK Mission Control + core libs | https://github.com/openjdk/jmc | UPL 1.0 per README (API: null) | push 2026-11-04; core 9.1.2 on Central 2026-01-16 ([Central](https://repo1.maven.org/maven2/org/openjdk/jmc/flightrecorder.rules.jdk/)) | 994 | GUI; `flightrecorder` parser, rules, writer, serializers; `JfrLoaderToolkit`; HTML rule report; flame graph view | Already used. Bump to 9.1.2. Use its item filters and aggregators for server-side aggregation. JMC 10 is in development ([wiki](https://wiki.openjdk.org/x/VwAMBQ)). |
| async-profiler (+ `jfrconv` / `jfr-converter.jar`) | https://github.com/async-profiler/async-profiler | Apache-2.0 | 4.6 on Central 2026-10-20; push 2026-11-24 | 9.2k | Sampling profiler. The converter produces HTML flame graphs, collapsed stacks, pprof, OTLP and heatmaps, with `--from/--to`, `--threads`, `--state` and `--diff` ([converter docs](https://github.com/async-profiler/async-profiler/blob/master/docs/ConverterUsage.md)) | No Windows profiling. The converter could give the MCP flamegraphs and diffs, **[unverified that it reads JDK-produced `jdk.ExecutionSample` files]**. |
| ap-loader | https://github.com/jvm-profiling-tools/ap-loader | Apache-2.0 | 4.6-14 on Central 2026-10-26 | 161 | async-profiler plus a `one.converter` API in one jar (Linux and macOS) | Easiest way to embed the converter in a JVM MCP server. |
| jafar (parser, jfr-shell, jfr-mcp) | https://github.com/btraceio/jafar | Apache-2.0 | 0.29.0 on Central 2026-10-03 ([Central](https://repo1.maven.org/maven2/io/btrace/jafar-parser/)); push 2026-11-28 | 71 | Fast typed and untyped JFR parser; JfrPath query language; field scrubber; 38-tool MCP server; heap dumps, pprof, OTLP | **Highest relevance.** Requires Java 25+ (matches ours). Still 0.x, API may change. |
| JFR Analytics | https://github.com/moditect/jfr-analytics | Apache-2.0 | last commit 2023-06-08; no releases | 146 | SQL over JFR via Apache Calcite and JDBC; `TRUNCATE_STACKTRACE`, `HAS_MATCHING_FRAME`, `CLASS_NAME` | Cryostat depends on it through JitPack. Best basis for a SQL tool, but needs vendoring. |
| duckdb-jfr-extension | https://github.com/ocadaruma/duckdb-jfr-extension | Apache-2.0 | push 2024-10-15 | 6 | DuckDB reads JFR, one table per event type; JDBC wrapper; WebAssembly demo | Alternative SQL engine. Dormant. |
| jfrs (Rust) | https://github.com/ocadaruma/jfrs | Apache-2.0 | 0.2.5, 2023-10-18 ([crates.io](https://crates.io/api/v1/crates/jfrs)) | n/a | Rust JFR reader; the author says serde deserialization is slow | Low. |
| grafana/jfr-parser (Go) | https://github.com/grafana/jfr-parser | Apache-2.0 | push 2026-11-11 | 49 | Go parser used by Pyroscope; only part of the types supported | Low. |
| Python JFR parser | n/a | n/a | **none found** | n/a | n/a | n/a |
| jfr-flame-graph | https://github.com/chrishantha/jfr-flame-graph | Apache-2.0 | push 2023-10-25 | 273 | JFR to FlameGraph input; **Oracle JDK 8 only** | Skip. |
| jfrtofp | https://github.com/parttimenerd/jfrtofp | MIT per README (API: "Other") | push 2026-10-28 | 22 | JFR to Firefox Profiler; alpha, struggles with large files | Optional viewer for humans. |
| speedscope | https://github.com/jlfwong/speedscope | MIT | push 2026-05-15 | 6.8k | Opens `.jfr` directly in the browser or the CLI ([wiki](https://github.com/jlfwong/speedscope/wiki/Importing-from-Java-Flight-Recorder)) | Zero-install viewer for humans. |
| Jeffrey | https://github.com/petrbouda/jeffrey | Apache-2.0 | push 2026-11-24 | 82 | Self-hosted JFR and heap-dump analyst: flamegraphs, sub-second timelines, differential flamegraphs ([DZone](https://dzone.com/articles/jeffrey-java-flame-graphs)), "Microscope MCP", custom-event library | Strong reference for a human UI and for an MCP design. |
| SapMachine JFR event catalogue | https://sap.github.io/jfrevents/ | not checked | per-JDK pages up to 27 | n/a | Lists event types, fields and defaults per JDK version | Lookup table so the MCP knows which events exist per JDK. |
| Firefox Profiler | n/a | n/a | n/a | n/a | No native JFR import found; use jfrtofp ([FOSDEM 2023](https://archive.fosdem.org/2023/schedule/event/mozilla_firefox_profiler_beyond_the_web/)) | Low. |
| IntelliJ IDEA profiler | not OSS | proprietary | 2026.x docs | n/a | Runs JFR and async-profiler in parallel; works out of the box on Windows ([JetBrains](https://www.jetbrains.com/help/idea/custom-profiler-configurations.html)) | Developer-side viewing only. |

### 2.2 Platforms, agents and testing

| Project | URL | License | Activity seen | Stars | Purpose | Relevance to us |
|---|---|---|---|---|---|---|
| Cryostat | https://github.com/cryostatio/cryostat | Apache-2.0 per repo page (API: NOASSERTION) | 4.2 GA 2026-06-02; push 2026-11-26 | 58 | Kubernetes JFR capture, storage and analysis; SQL; smart triggers; async-profiler sessions | Design reference: SQL, triggers, harvester on exit. Not for a desktop app. |
| cryostat-mcp | https://github.com/cryostatio/cryostat-mcp | Apache-2.0 per page (API: NOASSERTION) | created 2026-03-04; push 2026-11-25 | 0 | MCP for Cryostat (stdio, plus a Kubernetes multiplexer); Quarkus | Shows the Quarkus MCP pattern. |
| jfr-datasource | https://github.com/cryostatio/jfr-datasource | Apache-2.0 per page (API: NOASSERTION) | push 2026-11-27 | 52 | Grafana JSON data source over a JFR file | Low. |
| JfrUnit | https://github.com/moditect/jfrunit | Apache-2.0 | 1.0.0.Alpha2, 2021-12-23; last commit 2023-01-01 | 326 | JUnit 5 and Spock assertions on JFR events | Take the idea, not the dependency. |
| Pyroscope Java agent | https://github.com/grafana/pyroscope-java | Apache-2.0 | 2.9.2 on Central 2026-09-09 | 124 | Continuous profiling (async-profiler; JFR on Windows) | Reference for always-on profiling on Windows. |
| Datadog java-profiler | https://github.com/DataDog/java-profiler | Apache-2.0 | push 2026-11-28 | 33 | Derived from async-profiler; output is JFR | Reference for JEP 509 adoption. Linux and macOS only. |
| OTel contrib `jfr-connection` / `jfr-events` | https://github.com/open-telemetry/opentelemetry-java-contrib | Apache-2.0 | 1.59.0-alpha listed ([Central](https://central.sonatype.com/artifact/io.opentelemetry.contrib/opentelemetry-jfr-connection)) | n/a | Control JFR without `jdk.jfr`; convert JFR events to metrics | Pattern for a JFR-to-metrics bridge. |
| microsoft/jfr-streaming | https://github.com/microsoft/jfr-streaming | MIT | **archived 2026-06-11** | 97 | Predecessor of `jfr-connection` | Do not adopt. |
| method-tracer | https://github.com/flight-recorder/method-tracer | none listed | push 2026-03-27 | 0 | Swing demo of the JDK 25 MethodTiming and MethodTrace events over JMX and streaming | API example for JEP 520. |

### 2.3 MCP servers and AI tools for JFR / JVM diagnostics

| Project | URL | License | Activity seen | Stars | What it does | Relevance |
|---|---|---|---|---|---|---|
| jafar `jfr-mcp` | https://github.com/btraceio/jafar/tree/main/jfr-mcp | Apache-2.0 | push 2026-11-28 | 71 (repo) | 38 tools: open, query (JfrPath), summary, diagnose, compare, flamegraph, callgraph, stackprofile, hot methods, exceptions, USE, thread states, plus hdump, pprof and otlp. Installs with `jbang jfr-mcp@btraceio`. | Evaluate it side by side with ours. |
| mahaat/jfr-analyzer-mcp | https://github.com/mahaat/jfr-analyzer-mcp | **no licence** | push 2026-01-08 | 3 | Quarkus 3.26.3 + JMC 9.1.1; one tool, `getReport` (JMC rule results) | Same name and stack as ours. If ours derives from it, the missing licence matters before publishing. |
| Jeffrey Microscope MCP | https://github.com/petrbouda/jeffrey | Apache-2.0 | push 2026-11-24 | 82 | Coding agents query profiles and export flamegraphs and traces | Reference. |
| jfr-performance-mcp | https://github.com/rvsoni/jfr-performance-mcp | Apache-2.0 per README (API: NOASSERTION) | 1 commit, 2026-10-11 | 0 | 11 tools on `RecordingFile` (cpu, gc, allocation, threads, locks, exceptions, io, latency); facts kept apart from interpretation | Design reference only. |
| javaperf (mcp-jperf) | https://github.com/thesharque/mcp-jperf | none listed | push 2026-11-24 | 10 | TypeScript; wraps jps, jcmd and jfr in 28 tools | Low. |
| mcp-jvm-diagnostics | https://github.com/dmitriusan/mcp-jvm-diagnostics | MIT | push 2026-08-11 | 2 | Pasted thread dumps, GC logs, JFR summary | Low. |
| jvm-mcp-server | https://github.com/xzq-xu/jvm-mcp-server | MIT | push 2026-03-30 | 91 | Python; jcmd passthrough, Arthas-related | Low. |
| heap-seance | https://github.com/SegfaultSorcerer/heap-seance | Apache-2.0 | push 2026-03-15 | 4 | Leak "verdicts" MCP, includes JFR start and summary tools | Low. |
| Arthas MCP | https://arthas.aliyun.com/en/doc/mcp-server.html | Apache-2.0 | push 2026-11-24 | 37.6k | Experimental, 29 tools; no JFR tools (profiler goes through async-profiler) | Low. |
| JProfiler MCP | https://www.ej-technologies.com/resources/jprofiler/help/doc/main/mcp.html | commercial | n/a | n/a | MCP server that also reads JFR | Not OSS. |

---

## 3. What we should adopt

### 3.1 MCP server roadmap (`jfr-analyzer-mcp`)

**MUST**
1. **Stop letting the LLM parse.**
   - Add aggregation tools that return small, bounded tables:
     - `summary`: event counts, duration, GC, CPU sample density (like `jfr summary` and jafar `jfr_summary`);
     - `hot_methods`: self and total time;
     - `stack_profile` / `folded_stacks`: event type, thread filter, depth cap, minimum-percent pruning, top-down or bottom-up;
     - `events`: type, filter, projection, `limit`.
   - Implement on JMC `IItemCollection` filters and aggregators (already a dependency), or reuse the jafar parser.
   - Every tool takes `maxRows` and `maxChars` and reports when it truncated.
2. **Time windows everywhere.** Absolute or relative `from` / `to` on every tool, as in jfrconv's model ([converter docs](https://github.com/async-profiler/async-profiler/blob/master/docs/ConverterUsage.md)).
3. **An "explain window" tool.** For one time window, join:
   - thread states and blocking (monitor enter, park, file and socket I/O above a threshold) with their top stacks;
   - GC pauses that overlap the window;
   - our own custom events.

   This turns a JMC rule hit (the symptom) into stacks and correlated events (the cause). Each rule result should come back with this evidence attached.
4. **`compare` between recordings and builds.**
   - Duration-normalised rates and per-frame self-time deltas, with a minimum-sample guard.
   - Model: jafar `jfr_compare`, which needs ≥30 samples per side ([README](https://github.com/btraceio/jafar/blob/main/jfr-mcp/README.md)); async-profiler `--diff`; Jeffrey's differential flamegraph.
5. **Privacy on ingest, deny by default.**
   - Before any tool runs, scrub to a working copy, e.g. `jfr scrub --exclude-events jdk.SystemProcess,jdk.InitialEnvironmentVariable,jdk.InitialSystemProperty,jdk.ProcessStart` ([JDK-8271585](https://bugs.openjdk.org/browse/JDK-8271585)).
   - Redact path fields (file events, `jdk.ClassDefine.source`, `jdk.JVMInformation` arguments) at field level, following jafar's `Scrubber`.
   - Never return raw event dumps unless explicitly asked.
6. **Chunk recovery tool.**
   - Assemble a repository directory with `jfr assemble`.
   - Isolate bad chunks with `jfr disassemble`, then report which chunks and time ranges were lost ([man page](https://man.archlinux.org/man/jfr-openjdk27.1.en.txt)).
7. **Expose the JDK's own views.** A `view` tool that runs `jfr view <name> --width N` (70+ maintained views, compact text) is a cheap win ([Gahlin](https://egahlin.github.io/2023/05/30/views.html)).

**SHOULD**
1. **Custom-event awareness.**
   - List our own event types with their field metadata (`jfr metadata`).
   - Group-by on any field, for example provider, operation kind or outcome.
2. **SQL tool.** Vendor jfr-analytics (Calcite), as Cryostat does through a pinned SHA ([pom](https://raw.githubusercontent.com/cryostatio/cryostat/main/pom.xml)), and expose `sql(query, limit)` as an escape hatch that still caps output size.
3. **Flamegraph output in two forms.** Folded text, depth-capped, for the LLM; HTML for humans, via ap-loader's converter API or the JMC flame view.
4. **Upgrade the JMC core libraries to 9.1.2.**
5. **Caching.** Cache parsed recordings per session (a `jfr_open`-style session id) so tools stop re-parsing the file.
6. **Investigation prompts as MCP prompts/resources.** For example "sync stall", "CPU spike" and "memory growth", each a fixed sequence of tool calls. The aim is to cut the reported 40-50 minutes and ~400k tokens per analysis.

**COULD**
1. **Run jafar `jfr-mcp` next to ours** (one `claude mcp add` line) on the same recordings to benchmark tokens and time. Or reuse its parser and JfrPath in-process (Apache-2.0).
2. **Live tool.** Attach to the running daemon through `EventStream.openRepository(dir)` (local, no JMX). Avoid exposing JMX for `RemoteRecordingStream` on a desktop.
3. **Heap dumps and OTLP/pprof inputs**, following jafar's model.
4. **Local-LLM mode for sensitive recordings**, following jfr-shell's Ollama backend and `--dry-run`.

### 3.2 Always-on recording setup (Windows first, JDK 25/27)

**MUST**
1. **Own the repository.**
   - Set `-XX:FlightRecorderOptions:repository=<app-owned dir>,preserve-repository=true` instead of the default system temporary directory.
   - Bound retention with `maxage` / `maxsize` on the recording.
   - Add `dumponexit=true,filename=<dir>` (supports `%p` and `%t`) ([java man page](https://docs.oracle.com/en/java/javase/25/docs/specs/man/java.html)).
   - A hard kill skips the dump at exit, so test recovery through `jfr assemble` on purpose.
2. **Test the unfinished-chunk case.**
   - Current JDK names in-progress chunks `.jfr` ([ChunkFilename.java](https://raw.githubusercontent.com/openjdk/jdk/master/src/jdk.jfr/share/classes/jdk/jfr/internal/management/ChunkFilename.java)), while the man page talks about skipping `.part` files.
   - **[Unverified]** whether `jfr assemble` or `RecordingFile` reads a killed chunk up to its last flush.
   - Write a recovery test: kill the process with `taskkill /F`, then assemble.
   - If recovery is lossy, lower `maxchunksize` (default 12 MB) to shrink the loss window.
3. **Keep a settings file in version control.**
   - Generate it with `jfr configure` from `default.jfc` (typically under 1% overhead) and add only the `profile.jfc` items we need (about 2%) ([Oracle](https://docs.oracle.com/en/java/javase/24/jfapi/flight-recorder-configurations.html), [Red Hat](https://docs.redhat.com/en/documentation/red_hat_build_of_openjdk/8/html-single/using_jdk_flight_recorder_with_red_hat_build_of_openjdk/index)).
   - Measure overhead on our own workload; the docs say it depends on the application.
4. **Privacy at the source.**
   - Disable `jdk.SystemProcess` and `jdk.InitialEnvironmentVariable`.
   - On JDK 27, keep JEP 536's default redaction and add our own `redact-key` filters for tokens and secrets.
   - Decide explicitly how file events (`file-threshold`) handle user file paths. Either raise the threshold or redact paths on export; they are personal data for a sync tool.
   - Never put raw paths or account identifiers into custom events. Use opaque ids.

**SHOULD**
1. **Custom events for sync operations.** Use `@Throttle` for high-rate events and `@Contextual` on an operation-span event so JDK I/O and lock events carry the operation id (JDK 25) ([JDK 25 post](https://egahlin.github.io/2025/05/31/whats-new-in-jdk-25.html)). Add periodic events for queue depth and backlog.
2. **Memory signal.** Use the RSS event (JDK 21) for always-on memory tracking, and NMT events only on demand (5-10% overhead per [Morling](https://morling.dev/blog/tracking-java-native-memory-with-jdk-flight-recorder)).
3. **Anomaly-triggered snapshots.** When the daemon detects a stall, dump the ring buffer (`FlightRecorder.takeSnapshot()` / `Recording.dump`), like Azure and Cryostat triggers.
4. **Accept the Windows limits.** No `jdk.CPUTimeSample` (JEP 509 is Linux-only) and no async-profiler. Rely on `jdk.ExecutionSample` (cooperative sampling since JDK 25) plus `jdk.ThreadCPULoad`.

**COULD**
1. Use `jcmd <pid> JFR.start method-timing=…` (JEP 520) for targeted investigations of provider I/O methods. Do not leave it always on.
2. Use `report-on-exit=<view>` in diagnostics builds so a summary lands in the logs.
3. Stream a few events in-process (GC pause, thread CPU) into the daemon's own status and metrics, as OTel's JFR runtime metrics do.
4. If the daemon ever runs generational ZGC on JDK 27, expect `jdk.OldObjectSample` to be off ([inside.java](https://inside.java/2026/09/12/jdk-27-runtime-updates/)).

### 3.3 Testing (JFR-based regression checks in CI)

**MUST**
1. **A small in-house JUnit 5 extension instead of the dormant JfrUnit.**
   - Built on `jdk.jfr.Recording` / `RecordingStream`.
   - Asserts, per sync operation, the proxies Morling recommends: allocation, file-write bytes and counts with `jdk.FileWrite#threshold=0ms`, socket bytes and counts, exception counts, and custom-event counts such as provider API calls per operation (to catch N+1 patterns) ([Morling](https://www.morling.dev/blog/towards-continuous-performance-regression-testing/)).
   - Use tolerances, because `jdk.ObjectAllocationSample` is sampled.
2. **Assert counts and bytes, not wall-clock time.**

**SHOULD**
1. Record a fixed workload in CI on each build, archive the `.jfr`, and run the MCP `compare` tool (or `jfrconv --diff`) against the last green build. Fail on threshold breaches of the proxies.
2. Run the privacy scrubber in CI on archived recordings before they leave the runner.

**COULD**
1. Use JMH `-prof jfr` for microbenchmarks of hot paths ([jmh-dev](https://mail.openjdk.org/pipermail/jmh-dev/2020-September/002991.html)).
2. Use Spock-style or QuickPerf-style annotations if the test DSL grows.

---

## 4. Not verified or not found

- **Not found at all:**
  - a maintained Python JFR parser;
  - JFR on Android/ART;
  - an official OpenTelemetry Collector JFR receiver;
  - evidence that CodeGuru Profiler uses JFR.
- **JDK 27 details:**
  - the `jdk.SystemProcess` command-line removal (JDK-8384164; Oracle page returned 403);
  - the exact spelling `redact-arguments` versus `redact-argument`.
- **JEPs whose pages returned 403:**
  - JEP 509's platform status after JDK 25;
  - JEP 520's final annotation-filter syntax.
- **Tool behaviour:**
  - whether jfrconv reads JDK-produced `jdk.ExecutionSample` recordings;
  - whether a killed in-progress chunk can be recovered.
- **Versions and licences:**
  - the JDK version that first shipped the container events (probably 17);
  - `dumppath` availability and the OOM-dump behaviour across JDK versions (JDK-8275314 lists fix version 18; JDK-8364090 adds a dump on `CrashOnOutOfMemoryError`, backported as JDK-8364787);
  - QuickPerf's current maintenance status;
  - Cryostat and cryostat-mcp licences (Apache-2.0 on the repo page, NOASSERTION from the API).
- **Unopened lead:** I did not read the JDK-8380294 draft (unbiased stack-walk API) that Datadog's blog mentions.

---

## 5. Sources

**JEPs, JDK documentation, source code and bug tracker**
- JEP 349: https://openjdk.org/jeps/349
- JEP 509: https://openjdk.org/jeps/509
- JEP 520: https://openjdk.org/jeps/520
- JDK-8356994 (JEP 520 implementation issue): https://bugs.openjdk.org/browse/JDK-8356994
- JDK-8365815 (`jfr query` in debug builds): https://bugs.openjdk.org/browse/JDK-8365815
- JDK-8271585 (`jfr scrub`): https://bugs.openjdk.org/browse/JDK-8271585
- JDK-8265272 (.jfc options on the command line): https://bugs.openjdk.org/browse/JDK-8265272
- JDK-8356699 (`@Contextual`): https://bugs.openjdk.org/browse/JDK-8356699
- JDK-8215771 (path to GC roots): https://bugs.openjdk.org/browse/JDK-8215771
- `java` man page, JDK 25: https://docs.oracle.com/en/java/javase/25/docs/specs/man/java.html
- `jfr` man page, JDK 27: https://man.archlinux.org/man/jfr-openjdk27.1.en.txt
- JDK source, ChunkFilename.java: https://raw.githubusercontent.com/openjdk/jdk/master/src/jdk.jfr/share/classes/jdk/jfr/internal/management/ChunkFilename.java
- JDK source, Repository.java: https://raw.githubusercontent.com/openjdk/jdk/master/src/jdk.jfr/share/classes/jdk/jfr/internal/Repository.java
- JDK source, RepositoryChunk.java: https://raw.githubusercontent.com/openjdk/jdk/master/src/jdk.jfr/share/classes/jdk/jfr/internal/RepositoryChunk.java
- Oracle, Flight Recorder configurations: https://docs.oracle.com/en/java/javase/24/jfapi/flight-recorder-configurations.html
- Oracle, event stream in process: https://docs.oracle.com/en/java/javase/23/jfapi/create-event-stream-process-passive.html
- Oracle, event stream from an external process: https://docs.oracle.com/en/java/javase/23/jfapi/create-event-stream-external-process.html
- Oracle, troubleshooting memory leaks: https://docs.oracle.com/en/java/javase/11/troubleshoot/troubleshooting-memory-leaks.html
- RemoteRecordingStream javadoc: https://cr.openjdk.org/~alanb/sc-jdk26/api/jdk.management.jfr/jdk/management/jfr/RemoteRecordingStream.html
- SAP JFR events catalogue, JDK 17: https://sap.github.io/jfrevents/17.html
- SAP JFR events catalogue, JDK 25: https://sap.github.io/jfrevents/25.html
- dev.java, monitoring security with JFR: https://dev.java/learn/security/monitor/

**OpenJDK people, mailing lists and news**
- Gahlin, JDK 26-27: https://egahlin.github.io/2026/05/26/whats-new-in-jdk-26-27.html
- Gahlin, JDK 25: https://egahlin.github.io/2025/05/31/whats-new-in-jdk-25.html
- Gahlin, deprecated event: https://egahlin.github.io/2024/05/31/deprecated-event.html
- Gahlin, view command: https://egahlin.github.io/2023/05/30/views.html
- Gahlin, improved ergonomics: https://egahlin.github.io/2022/05/31/improved-ergonomics.html
- Gahlin, remote recording stream: https://egahlin.github.io/2021/05/17/remote-recording-stream.html
- inside.java, JDK 27 runtime updates: https://inside.java/2026/09/12/jdk-27-runtime-updates/
- inside.java, JFR and AI: https://inside.java/2026/06/02/jfr-ai-monitor/
- inside.java, JMS for Kubernetes: https://inside.java/2026/03/13/jms-secure-scalable-jvm/
- inside.java, Sip of Java on JFR scrub: https://inside.java/2022/10/03/sip068/
- InfoQ, JDK 25 released: https://www.infoq.com/news/2025/09/java25-released
- InfoQ, JDK 27 and 28 so far: https://www.infoq.com/news/2026/08/java-27-so-far/
- hotspot-dev, NMT integrated with JFR: https://mail.openjdk.org/pipermail/hotspot-dev/2022-December/067737.html
- core-libs-dev, container events review: https://mail.openjdk.org/pipermail/core-libs-dev/2021-May/077728.html
- hotspot-jfr-dev, path-to-gc-roots fix thread: https://mail.openjdk.org/archives/list/hotspot-jfr-dev@openjdk.org/thread/ZD4Q5TVBOO5D7DS2AVHUCC7DFXOZI4EN
- jmh-dev, profiling benchmarks with JFR: https://mail.openjdk.org/pipermail/jmh-dev/2020-September/002991.html
- JMC 10 wiki page: https://wiki.openjdk.org/x/VwAMBQ
- Azul Mission Control 9.1.2 notes: https://docs.azul.com/azul-mission-control/releases/9.1.2

**Blogs and talks**
- Bachorík, JFR analysis over MCP: https://jbachorik.github.io/posts/jfr-mcp-serve
- Morling, continuous performance regression testing: https://www.morling.dev/blog/towards-continuous-performance-regression-testing/
- Morling, thread leaks with JFR and SQL: https://morling.dev/blog/finding-java-thread-leaks-with-jdk-flight-recorder-and-bit-of-sql
- Morling, native memory with JFR: https://morling.dev/blog/tracking-java-native-memory-with-jdk-flight-recorder
- Morling, REST API monitoring with custom events: https://morling.dev/blog/rest-api-monitoring-with-custom-jdk-flight-recorder-events
- Datadog, JFR CPU-time profiling: https://www.datadoghq.com/blog/engineering/jfr-cpu-time-profiling/
- Red Hat, Cryostat 4.2: https://developers.redhat.com/articles/2026/06/02/red-hat-build-cryostat-42-enhanced-java-monitoring-openshift
- Cryostat 4.0 release announcement: https://groups.google.com/g/cryostat-development/c/dqjZi_DCA8A
- FOSDEM 2025, security operations with JFR (slides): https://fosdem.org/2025/events/attachments/fosdem-2025-5261-monitoring-security-operations-with-jdk-flight-recorder-events/slides/236845/JFR_FOSDE_uzSlfX3.pdf
- FOSDEM 2023, Firefox Profiler beyond the web: https://archive.fosdem.org/2023/schedule/event/mozilla_firefox_profiler_beyond_the_web/
- yCrash webinar, JFR and AI: https://blog.ycrash.io/jfr-ai-java-performance-troubleshooting-webinar/
- yCrash webinar, JFR analysis with AI: https://blog.ycrash.io/jfr-analysis-using-ai-webinar/
- DZone, Jeffrey flame graphs: https://dzone.com/articles/jeffrey-java-flame-graphs

**Vendor documentation**
- Datadog Java profiler troubleshooting: https://docs.datadoghq.com/profiler/profiler_troubleshooting/java/
- Grafana Pyroscope Java SDK: https://grafana.com/docs/pyroscope/latest/configure-client/language-sdks/java/
- Azure Application Insights Java Profiler: https://learn.microsoft.com/en-us/azure/azure-monitor/app/java-standalone-profiler
- Azure profiler preview, April 2023: https://techcommunity.microsoft.com/t5/azure-observability-blog/application-insights-java-profiler-april-2023-public-preview/ba-p/3801416
- Elastic APM Java profiling configuration: https://www.elastic.co/docs/reference/apm/agents/java/config-profiling
- Elastic forum, inferred spans on Java 25: https://discuss.elastic.co/t/elastic-apm-java-agent-on-java-25-with-inferred-spans/383042
- OpenTelemetry runtime-telemetry instrumentation: https://explorer.opentelemetry.io/java-agent/instrumentation/runtime-telemetry
- GraalVM Native Image JFR (GraalVM 25): https://www.graalvm.org/jdk25/reference-manual/native-image/debugging-and-diagnostics/JFR/
- OpenJ9 `-XX:FlightRecorder`: https://eclipse.dev/openj9/docs/xxflightrecorder/
- IBM cookbook, OpenJDK Mission Control: https://publib.boulder.ibm.com/httpserv/cookbook/Major_Tools-OpenJDK_Mission_Control.html
- IntelliJ IDEA profiler configurations: https://www.jetbrains.com/help/idea/custom-profiler-configurations.html
- Quarkus JFR guide: https://quarkus.io/version/3.33.4-emergency/guides/jfr/
- AWS CodeGuru Profiler, JVM integration: https://docs.aws.amazon.com/codeguru/latest/profiler-ug/integrating-with-java.html
- Perfetto Android tracing: https://perfetto.dev/docs/quickstart/android-tracing
- JProfiler MCP help: https://www.ej-technologies.com/resources/jprofiler/help/doc/main/mcp.html
- Arthas MCP server: https://arthas.aliyun.com/en/doc/mcp-server.html
- QuickPerf JVM annotations wiki: https://github.com/quick-perf/doc/wiki/JVM-annotations

**Repositories and registries**
- jafar: https://github.com/btraceio/jafar
- jafar `jfr-mcp` README: https://github.com/btraceio/jafar/blob/main/jfr-mcp/README.md
- jafar README (raw): https://raw.githubusercontent.com/btraceio/jafar/main/README.md
- jfr-analytics: https://github.com/moditect/jfr-analytics
- Cryostat: https://github.com/cryostatio/cryostat
- Cryostat `pom.xml` (raw): https://raw.githubusercontent.com/cryostatio/cryostat/main/pom.xml
- cryostat-mcp: https://github.com/cryostatio/cryostat-mcp
- jfr-datasource: https://github.com/cryostatio/jfr-datasource
- JMC: https://github.com/openjdk/jmc
- async-profiler: https://github.com/async-profiler/async-profiler
- async-profiler converter docs: https://github.com/async-profiler/async-profiler/blob/master/docs/ConverterUsage.md
- async-profiler releases: https://github.com/async-profiler/async-profiler/releases
- ap-loader: https://github.com/jvm-profiling-tools/ap-loader
- JfrUnit: https://github.com/moditect/jfrunit
- jfr-custom-events: https://www.github.com/gunnarmorling/jfr-custom-events
- duckdb-jfr-extension: https://github.com/ocadaruma/duckdb-jfr-extension
- jfrs: https://github.com/ocadaruma/jfrs
- grafana/jfr-parser: https://github.com/grafana/jfr-parser
- jfr-flame-graph: https://github.com/chrishantha/jfr-flame-graph
- jfrtofp: https://github.com/parttimenerd/jfrtofp
- speedscope: https://github.com/jlfwong/speedscope
- speedscope JFR import wiki: https://github.com/jlfwong/speedscope/wiki/Importing-from-Java-Flight-Recorder
- Jeffrey: https://github.com/petrbouda/jeffrey
- Pyroscope Java agent: https://github.com/grafana/pyroscope-java
- Datadog java-profiler: https://github.com/DataDog/java-profiler
- microsoft/jfr-streaming: https://github.com/microsoft/jfr-streaming
- OpenTelemetry Java contrib CHANGELOG: https://github.com/open-telemetry/opentelemetry-java-contrib/blob/main/CHANGELOG.md
- method-tracer: https://github.com/flight-recorder/method-tracer
- mahaat/jfr-analyzer-mcp: https://github.com/mahaat/jfr-analyzer-mcp
- jfr-performance-mcp: https://github.com/rvsoni/jfr-performance-mcp
- javaperf (mcp-jperf): https://github.com/thesharque/mcp-jperf
- mcp-jvm-diagnostics: https://github.com/dmitriusan/mcp-jvm-diagnostics
- jvm-mcp-server: https://github.com/xzq-xu/jvm-mcp-server
- heap-seance: https://github.com/SegfaultSorcerer/heap-seance
- otel-jfr-extension: https://github.com/sfc-gh-pnguyen/otel-jfr-extension
- Maven Central, JMC rules.jdk: https://repo1.maven.org/maven2/org/openjdk/jmc/flightrecorder.rules.jdk/
- Maven Central, async-profiler: https://repo1.maven.org/maven2/tools/profiler/async-profiler/
- Maven Central, jafar-parser: https://repo1.maven.org/maven2/io/btrace/jafar-parser/
- Maven Central, Pyroscope agent: https://repo1.maven.org/maven2/io/pyroscope/agent/
- Maven Central, ap-loader-all: https://repo1.maven.org/maven2/me/bechberger/ap-loader-all/
- Maven Central search, JfrUnit: https://search.maven.org/solrsearch/select?q=g:org.moditect.jfrunit&core=gav&rows=6&wt=json
- Maven Central, opentelemetry-jfr-connection: https://central.sonatype.com/artifact/io.opentelemetry.contrib/opentelemetry-jfr-connection
- crates.io, jfrs: https://crates.io/api/v1/crates/jfrs
- Repository stars, licences and push dates also come from the GitHub REST API (`https://api.github.com/repos/<owner>/<repo>`) for the repositories listed above.

---

