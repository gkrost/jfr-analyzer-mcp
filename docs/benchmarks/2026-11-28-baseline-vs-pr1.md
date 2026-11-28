# Scorecard 2026-11-28: main 491a16d against PR #1 ca4210b ("rank rule reports and add JFR query tools")

**Setup**
- Both uber-jars were built from clean worktrees; PR #1's own test suite passes 31/0.
- Server JVM: Zulu 27. Machine: Windows 11, 12 hardware threads.
- Six recordings of two Kotlin/JVM daemons (roles in `bench/scenarios.json`):
  - idle, JDK 25: 13 and 19 MB;
  - upload burst, reassembled: 36 MB;
  - retry storm on a full drive, reassembled: 98 MB;
  - idle and paused, Zulu 27: 15 and 20 MB.
- Results: `bench/results/2026-11-28-main.json` and `bench/results/2026-11-28-pr1.json`.

## Summary

| | main 491a16d | PR #1 ca4210b |
|---|---|---|
| Tools | `getReport` | `getReport` (ranked, compact, redacted), `eventTypes`, `events`, `aggregate`, `timeseries` |
| Checks passed | **5 / 31** | **25 / 31** |
| Scenarios it can run | 7 of 24 | 24 of 24 |
| Server start (`initialize`) | 1.95 s | 1.39 s |
| Time for all scenarios it ran | 11.7 s (7 scenarios) | **17.7 s (24 scenarios)** |
| Output for those scenarios | 71,799 chars | 28,444 chars |
| Ground-truth causes reachable in one call (G01–G12) | 0 of 10 | **9 of 10** (missing: TLS cost, G11) |
| stdout noise on the protocol channel | 0 lines | 0 lines |

**Against the LLM analysis of the same recordings**
- The manual agent analysis took 38 min 33 s and 53 min 12 s, with 404,466 and 395,939 tokens, one run per daemon (`docs/field-evaluation-2026-11-28.md`, §3).
- With PR #1, the same nine causes come out of the bench's 24 calls in 17.7 s and 28 k characters of output, about 7 k tokens. That is roughly 130–180× faster in wall time and about 50× less text to read.
- What remains for an LLM is interpretation, not parsing.

## Per scenario

| ID | Scenario | main | PR #1 |
|---|---|---|---|
| R01 | Report on an idle recording is ranked and clean | 1/4 (16,818 chars, Ignored + `null` texts) | **4/4** (856 chars) |
| R02 | Report on the storm recording: exceptions, duplicate flag, redaction | 2/4 (user name in text) | 3/4 (redacted; **exception rate hidden** by the default filter) |
| R03 | Report on a JDK 25 recording | 1/1 | 1/1 |
| E01 | Missing file → tool error with a message | 0/1 (`-32603`, no message) | **1/1** |
| E02 | Directory → tool error with a message | 0/1 | **1/1** |
| E03 | Unfinished trailing chunk is still analysed | 1/1 | 1/1 |
| E04 | A JFR repository directory is analysed (roadmap S4) | 0/1 | 0/1 (refused with a message; not in scope) |
| Q01 | Event types, custom events listed | — | **2/2** |
| G01 | Storm: exceptions by class → `InsufficientRemoteSpaceException` ≥ 10,000 | — | **1/1** (12,158; 0.18 s) |
| G02 | Storm over time, 10-min buckets | — | **1/1** (0.10 s) |
| G03 | Tombstone sweep tops the hottest application stacks (cold) | — | **1/1** (0.67 s) |
| G03b | Same query again, cache hit | — | **1/1** (0.33 s) |
| G04 | Paused: status snapshot dominates CPU | — | **1/1** (0.41 s) |
| G05 | Paused: allocation by stack, weighted | — | **1/1** (0.90 s) |
| G06 | Idle IPC: parks by thread → `ipc-io` on top | — | **1/1** (0.33 s) |
| G07 | Websocket reconnects: `ConnectException` ≥ 100 | — | **1/1** (0.02 s) |
| G08 | Burst: GC causes → G1 Humongous Allocation ≥ 30 | — | **1/1** (62; 0.64 s) |
| G09 | Burst: monitor contention by class → StateDatabase | — | **1/1** (0.02 s) |
| G10 | Burst: custom lock-hold event by method | — | **1/1** (0.02 s) |
| G11 | TLS per poll: JDK security frames reachable | — | 0/1 (JDK frames are always dropped) |
| G12 | Socket reads by host, weighted | — | **1/1** (0.02 s) |
| P01 | Environment values not in clear text | — | 0/1 (**clear text**; only values the JVM redacted at record time are masked) |
| P02 | Process command lines not in clear text | — | 0/1 (**clear text**) |
| P03 | Account-derived names masked in thread aggregations | — | 0/1 (slug in thread names) |

## Open gaps after PR #1 (ranked; review on the PR)

| Class | Gap | Scenario |
|---|---|---|
| MUST | Sensitive event types (`InitialEnvironmentVariable`, `SystemProcess`, `InitialSystemProperty`, JVM arguments) come out in clear text | P01, P02 |
| MUST | Redaction uses the analyst's `user.home` and `user.name`, not those of the recorded machine | (code review) |
| SHOULD | Account-derived slugs in thread names are not masked | P03 |
| SHOULD | The two redactors follow different rules | (code review) |
| SHOULD | The default `minSeverity=INFO` hides the exception rate (JMC scores it OK) | R02 |
| SHOULD | JDK and library frames: no option to include JDK frames, and libraries count as application code | G11 |
| COULD | `getReport` does not share the recording cache (98 MB: 7.6–11.5 s, then reloaded by the query tools) | R02 → Q01 |
| COULD | Epoch-millisecond windows; accept ISO times or offsets from the start | (usability) |
| roadmap | Repository directories (S4), rule evidence (S5), rule windows (S6), JSON output (S7), compare (S8) | E04 |

## How to read the next scorecard
- **Progress:** more checks passing, fewer seconds, or fewer characters for the same answers.
- **Regression:** a check that passed here fails, or a G-scenario needs more time or text.
- **Ground truth:** keep the scenario list stable. When a finding is added or corrected, version the scenarios file and say so in the new scorecard.
