# Field evaluation, 2026-11-28: jfr-analyzer-mcp against LLM-driven JFR analysis

The task was to analyse six real JFR recordings of a production-like Kotlin/JVM sync daemon, the [UniDrive engine](https://github.com/gkrost/universal-drive-core). It was done two ways:
1. with this MCP server (`getReport`, i.e. JMC 9.1.1 rules);
2. with two LLM agents driving the JDK's `jfr` CLI and writing their own aggregation scripts.

This document records what each found, the cost of each, the defects of the server seen in use, and a roadmap of enhancements classed MUST / SHOULD / COULD.

Upstream: `mahaat/jfr-analyzer-mcp` at 491a16d, the commit this fork starts from.

---

## 1. The recordings

| # | Daemon | Runtime | Length | Size | Load |
|---|---|---|---|---|---|
| R1 | OneDrive profile | JDK 25 | 1 h 59 min | 13.4 MB | idle |
| R1 | Internxt profile | JDK 25 | 1 h 59 min | 18.8 MB | light |
| R2 | OneDrive profile | Zulu 27 | 1 h 20 min (3 chunks, reassembled) | 36.5 MB | an upload burst of 1,061 files |
| R2 | Internxt profile | Zulu 27 | 1 h 52 min (8 chunks, reassembled) | 97.9 MB | a retry storm on a full cloud drive |
| R3 | OneDrive profile | Zulu 27 | 2 h 14 min | 15.4 MB | idle |
| R3 | Internxt profile | Zulu 27 | 2 h 14 min | 19.9 MB | paused, 606 uploads pending |

- All recordings used `settings=profile`, on Windows 11 with 12 hardware threads.
- Two engine builds: d57ae936 (R1, R2) and 7e26872d (R3).
- R2 lost its unfinished last chunk when the process stopped. The rest was rebuilt with `jfr assemble` after the incomplete chunk was dropped (see §5, D7).

## 2. How each side was run

**MCP.**
- A minimal stdio JSON-RPC client: `initialize`, then `tools/list`, then one `tools/call getReport {jfrFilePath}`.
- The uber-jar ran on Zulu 27.
- The client timed each call, counted the rules, and checked stdout for non-JSON lines.

**LLM agents.**
- One agent per daemon (Claude), with:
  - the Zulu 27 `jfr` CLI: `summary`, `view` (hot-methods, cpu-time-hot-methods, gc, gc-pauses, allocation-by-site/class/thread, contention-by-site/class, exception-by-type/site, socket-reads-by-host, …), and `print --stack-depth N --events …`;
  - 17 small Python stream parsers over the `jfr print` text, written on the spot (§6);
  - `git grep` / `git show <commit>:<path>` on the engine source, to map frames to file:line at the recorded commit.

## 3. Time and token cost

| | MCP `getReport` | LLM agent, OneDrive daemon | LLM agent, Internxt daemon |
|---|---|---|---|
| Wall time | **2.7 s** (R1, 13.4 MB), **3.1 s** (R3, 15.4 MB), **5.5 s** (R2, 36.5 MB), **10.0 s** (R2, 97.9 MB); plus 2.4–3.4 s server start | **38 min 33 s** for three recordings | **53 min 12 s** for three recordings |
| Tokens | 0 to produce; about 4–5 k to read the 17–20 k character report | **404,466** | **395,939** |
| Tool calls | 1 per recording | 136 | 161 |
| Output | 68 rule texts per recording | classed findings with per-recording numbers, code locations and fixes | the same |

- **Speed:** one rule pass is **300–750× faster** than the agent analysis of the same recordings.
  - 10.0 s against 53 min 12 s is about 1 : 320.
  - 3.1 s against 38 min 33 s is about 1 : 750.
- **Reading cost:** one report costs about **80–100× fewer tokens** to read than one agent run consumes.
- The outputs differ in kind. The MCP gives symptoms in seconds; the agents gave causes, code locations and fixes, but needed most of an hour and about 0.4 M tokens each. Most of the agents' time went into re-implementing queries a server could answer directly (§6, §7).

## 4. Findings: who found what

### 4.1 Found by the agents, missed by the MCP (the important ones)

| Class | Finding | Signal in the recording | What the MCP said |
|---|---|---|---|
| MUST | A retry storm when the cloud drive is full: every client retry cleared the engine's space deferral, giving about 4.3 refused uploads/s for 47 min, up to 2.8 cores, 49.6 GB allocated ([universal-drive-core#1073](https://github.com/gkrost/universal-drive-core/issues/1073)) | about 12 k of each of three exception types, 1 : 1 with IPC requests and socket reads per 10-min bucket | "135 exceptions per second", "12 errors per minute", "many context switches"; **"The JVM does not seem to cause a lot of CPU load"** (the load was kernel time from file opens) |
| MUST | Cleanup sweep per upload reads every sidecar, O(n²) per queue pass: 42 % of CPU samples, 64 % of allocation ([universal-drive-core#1079](https://github.com/gkrost/universal-drive-core/issues/1079)) | `UploadTombstoneStore.gc` under 23 k of 55 k samples; 66,880 sidecar reads | the `MethodProfiling` rule: "no methods where optimization would be particularly efficient" |
| MUST (privacy) | Thread names carry an account-derived profile name; the `profile` preset records process command lines, environment and file paths ([universal-drive-core#1086](https://github.com/gkrost/universal-drive-core/issues/1086)) | ThreadDump, SystemProcess, InitialEnvironmentVariable, FileRead events | the `PasswordsIn*` rules only check for *password-like* keys, so the rest goes unflagged |
| SHOULD | A status snapshot rebuilt per poll, O(pending rows): 73 % of samples and 7.2 GB/h allocation while paused ([universal-drive-core#1080](https://github.com/gkrost/universal-drive-core/issues/1080)) | hot stack `takeUploadSnapshot` → ignore-rule globbing | top allocating type `byte[]` and thread name only |
| SHOULD | An IPC selector wakes every idle connection once per second ([universal-drive-core#1081](https://github.com/gkrost/universal-drive-core/issues/1081)) | 12–16 k ThreadPark events/h at about 800 ms median | nothing |
| SHOULD | A new TLS connection per 60 s poll; the poll keeps running while push is connected ([universal-drive-core#1082](https://github.com/gkrost/universal-drive-core/issues/1082)) | about 64 TCP connects/h; `sun.security` in 21 % of samples | "long socket read pauses (30.4 s)". That is the push channel's ping and normal, so it is a **false positive** |
| SHOULD | A websocket reconnects every 60 s forever, about 6 threads per attempt ([universal-drive-core#1083](https://github.com/gkrost/universal-drive-core/issues/1083)) | 130 ConnectExceptions and 848 thread starts in 2 h | nothing |
| SHOULD | Humongous allocations from reading whole files into memory; RSS not returned after a burst ([universal-drive-core#1084](https://github.com/gkrost/universal-drive-core/issues/1084)) | GC cause "G1 Humongous Allocation", 62 times; RSS 649 MB with 29 MB of heap used | "GC pauses over target", "longest GC pause 207 ms" |
| SHOULD | A single DB writer monitor blocks user file operations for up to 2.2 s ([universal-drive-core#1085](https://github.com/gkrost/universal-drive-core/issues/1085)) | JavaMonitorEnter on the DB class; the app's **custom** lock-hold event | the `JavaBlocking` rule was "Ignored"; the custom event is invisible to rules |
| COULD | Control-flow exceptions, a 50 ms connection probe, thread churn, JFR's own periodic cost above the app's at idle ([universal-drive-core#1087](https://github.com/gkrost/universal-drive-core/issues/1087)) | exception stacks by site | "8.25 exceptions per second" over a 2-second window |

### 4.2 Found by the MCP, missed by the agents

| Finding | Rule | Value |
|---|---|---|
| A JVM flag given twice (`-Xlog:gc*:file=…`): the launcher and a wrapper both add it | `DuplicateFlags` | real; not seen by either agent |
| Stack traces truncated at depth 64 (0.6–2 % of samples) | `StackdepthSetting` | real; explains incomplete stacks in the agents' aggregations |
| GC inverted parallelism (632 of 1,015 GC events in R2) | `GcInvertedParallelism` | a real hint, on a CPU-saturated machine |
| No passwords in arguments, environment or system properties | `PasswordsIn*` | a clean bill, useful for privacy triage |
| Context switches high during the storm | `ContextSwitch` | consistent with the storm |
| Long file-force pauses (344 ms) and a 3.1 s VM operation | `FileForce`, `VMOperations` | real; the agents saw fsync latency but not the VM operation |

### 4.3 Conclusion
- The rule pass is excellent **triage**. It is cheap, catches configuration errors the agents skip, and flags the right *areas*: exceptions, GC, I/O.
- It found **none of the root causes**. Each of those needed a follow-up query the server cannot answer:
  - which stack throws these 12 k exceptions;
  - what is under 42 % of the samples;
  - how events per 10 minutes line up across types.
- The best workflow combines both: rules first, in seconds, then targeted queries. §7 proposes making those queries part of the server.

## 5. Defects of the server seen in use

| # | Defect | Evidence |
|---|---|---|
| D1 | **No severity or score.** All 68 rules are printed as prose, including about 15 "Ignored" ones, so a reader cannot rank the findings. | the report format in `JfrAnalysisService.getFullReport` |
| D2 | **Unresolved or empty texts.** | `GarbageCollectionInfoRule: null`, `PID1Rule: PID1Rule_TEXT_OK`, many `Solution : null` |
| D3 | **No redaction.** Rule texts quote local paths that contain the OS user name (for example the duplicated `-Xlog` file path) and thread names, and file I/O rules can quote file names. A report pasted into an issue leaks them. | the `DuplicateFlags` explanation |
| D4 | **Errors without a message.** A missing file comes back as JSON-RPC `-32603 Internal error`, and the "File doesn't exists" text never reaches the client. | probe call on a non-existent path |
| D5 | **stdout on a stdio server.** A failing rule is logged with `System.out.println(t.toString())`. On stdio transport stdout is the protocol channel, so one failing rule can corrupt the JSON-RPC stream. Not observed in this run, because no rule threw. | `JfrAnalysisService.java`, in the `catch` of the result loop |
| D6 | **Whole recording loaded per call, no cache.** Every call reloads the file: 10 s for 98 MB. | `loadRecording` on every call |
| D7 | **No handling of unfinished recordings.** A disk repository whose last chunk is still open ("locked stream state") must be repaired outside the tool with `jfr assemble`, after the incomplete chunk is removed. | manual repair needed for R2 |
| D8 | **Custom (application) events are ignored.** | the app's lock-hold event played no part |
| D9 | **One tool only.** No query, aggregation, time window or comparison of recordings. | `JfrAnalyzerTool.java` |

## 6. What the agents had to build (and the server could offer)

The two agents wrote 17 throw-away parsers over the `jfr print` text output. One agent hit an `OutOfMemoryError` in `jfr print` at stack depth 64 on the 98 MB file and had to use depth 40. Each script is a query the server could serve from the already loaded `IItemCollection`:

| Script | Query it implements | Proposed tool (§7) |
|---|---|---|
| `tagg.py`, `agg.py`, `above.py` | group events by the first N application frames, the top N frames, a field, or the frames just above a marker frame | `aggregate` |
| `wagg.py`, `share.py` | sum a weight field (allocation size, CPU) by stack, within a time window; the share of weight under marker frames | `aggregate` (weight, `marker`) |
| `park.py` | ThreadPark / MonitorWait by thread-name pattern plus top frames, with median duration | `aggregate` (groupBy thread pattern, duration stats) |
| `win.py`, `twin.py` | events per type within [from, to], per-hour rates | `count` / `events` with a window |
| `ts.py`, `gaps.py` | time series of fields in buckets; gaps between events | `timeseries` |
| `sock.py` | socket I/O per host: counts, bytes, 10-min histogram, latency percentiles | `aggregate` on SocketRead/Write by host, with percentiles |
| `cpusum.py` | mean JVM user/system CPU and the sum of per-thread loads over a window | `cpu` summary with a window |
| `holds.py` | an application's custom lock-hold event, aggregated by method | `aggregate` on custom event types |
| `msgscan.py`, `msgshape.py`, `msgdistinct.py` | exception messages by shape and class without printing content (privacy) | `exceptions` with redaction and message *shapes* |
| `wtl.py` | per-thread timeline | `threads` |

## 7. Enhancement proposals

### MUST

| # | Proposal | Why (from this evaluation) |
|---|---|---|
| M1 | **Return severity and score per rule, and filter by them.** Use `IResult.getSeverity()` and the score (`TypedResult.SCORE`). Add `minSeverity` (default `INFO`) and drop `Ignored`/`N/A` rules unless `includeIgnored=true`. | D1: 68 unranked texts per call; the reader cannot tell the 30 s socket read (benign) from the exception rate (real). |
| M2 | **Never write to stdout outside JSON-RPC.** Route all diagnostics to stderr or the Quarkus log (a file), and add a test that a throwing rule leaves the protocol stream intact. | D5: a single failing rule can break every client. |
| M3 | **Meaningful tool errors.** Return `isError: true` with a message for a missing file, an unreadable file, a file that is not JFR, or an unfinished chunk (with the hint "assemble the repository, dropping the open chunk"). | D4: `-32603 Internal error` with no message. |
| M4 | **Redaction on by default.** Replace the user home, the user name and e-mail-like strings in paths, thread names and messages with placeholders. Never emit environment or system-property values. Provide `redact=false` only explicitly. | D3: the reports quoted user-name paths; analysis results end up in issues. |
| M5 | **Clean texts.** Resolve message keys, omit `null` fields, and print one line per rule in compact mode. | D2. |

### SHOULD

| # | Proposal | Why |
|---|---|---|
| S1 | **Query tools on a loaded recording:** `eventTypes(file)` (types and counts); `events(file, type, from?, to?, fields?, limit)`; `aggregate(file, type, groupBy = stack\|topFrames\|thread\|field, depth, packagePrefix?, marker?, weightField?, from?, to?, top)` with count, sum, p50, p90, p99 and max; `timeseries(file, type, field?, bucket)`. | §6: the agents spent most of 40–50 min and about 400 k tokens each re-implementing exactly these. With them, the root causes in §4.1 are a handful of calls away. |
| S2 | **Recording cache.** An LRU keyed by path plus mtime, so follow-up queries do not reload 98 MB, with a configurable memory cap. | D6: 10 s per call on the big file. |
| S3 | **Custom events.** Accept any event type in S1 (for example an application's lock-hold or business events), and list them in `eventTypes`. | D8: the DB-lock finding relied on a custom event. |
| S4 | **Accept a JFR repository directory**, assemble it in memory, and skip an incomplete last chunk with a warning. | D7: a process that dies leaves only its repository. |
| S5 | **The evidence behind a rule.** For the exceptions, allocation, hot-methods and I/O rules, return the top N stacks or sites, not just a sentence. | §4.1: "135 exceptions per second" became actionable only after the agents grouped by site. |
| S6 | **Time windows for rules** (`from`, `to`), so a storm phase and an idle phase can be judged apart. | R2 mixed an idle hour and a storm; the averages hid both. |
| S7 | **Structured output.** JSON per rule (`id`, `severity`, `score`, `summary`, `evidence[]`) with a size budget (`maxChars`). | LLM clients pay per token; prose with nulls wastes context. |
| S8 | **Compare two recordings.** `compare(a, b)`: rule deltas and aggregation deltas (rates per hour). | The questions "JDK 25 against 27" and "build A against B" were answered by hand. |

### COULD

| # | Proposal | Why |
|---|---|---|
| C1 | **Known-benign patterns.** A configurable allowlist, for example long reads on websocket or push hosts, which are pings. | the `SocketRead` false positive (30 s ping). |
| C2 | **Rates and idle cost.** Per-hour normalisation, and an "idle cost" summary: CPU-s/h, allocation/h, wake-ups/h, thread starts/h, connects/h. | the most useful numbers for a daemon came from hand-made rates. |
| C3 | **A privacy-safe `.jfc` generator**, derived from `profile` with SystemProcess, InitialEnvironmentVariable and InitialSystemProperty off, a file I/O threshold raised, and periodic intervals lengthened. | §4.1 privacy finding; JFR's periodic thread cost more CPU than the app at idle. |
| C4 | **Source mapping.** Optional `sourceRoots` (package prefix → repository path, plus commit), so frames come back as `file:line`. | the agents mapped every hot frame to code by hand. |
| C5 | **Golden tests on real recordings**, for example JDK 21, 25 and 27 files, to catch JMC parser or rule regressions across JDK versions. | `jfr print` on JDK 27 needed a smaller stack depth; JMC 9.1.1 parsed JDK 27 fine, which should stay true. |
| C6 | **Memory views:** heap after GC trend, RSS, code cache and metaspace over time, and NMT events when present. | "is it a leak?" was answered by hand in both agent runs. |
| C7 | **A `triage` prompt or resource** that runs M1 first, then S5 on the top three rules, and returns a short ranked list. | That workflow found both the configuration issues and the root-cause areas in under a minute. |

## 8. Recommended workflow (now, and after the roadmap)

**Now:**
1. Run `getReport` for a 10-second triage, reading only rules that are not OK.
2. Then do targeted `jfr print` / `jfr view` work for the areas it flags.
3. Repair unfinished repositories with `jfr assemble` first.
4. Never paste report text unredacted.

**After M1–M5 and S1–S5:**
1. Run the rules filtered by severity.
2. Pull the evidence stacks for the top rules.
3. Run 2–5 `aggregate` / `timeseries` calls to confirm a cause.
4. Only then hand the LLM the short, structured result.

Expected cost: minutes and a few tens of thousands of tokens, instead of 40–50 min and about 400 k tokens per daemon.
