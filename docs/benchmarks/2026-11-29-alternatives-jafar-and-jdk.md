# Scorecard 2026-11-29: JAFAR `jfr-shell` and the JDK `jfr` tool against the fork, on the core and holdout suites (step 0b)

Step 0b of the own-tool decision (#17): the same 24 core and 10 holdout scenarios, asked of three tools. The fork is the MCP server at main 1031875. The two alternatives are command-line tools, each asked through one native call per scenario (`bench/alt_bindings.json`). No script of ours post-processes an answer, except that the runner puts each row of `jfr-shell`'s JSON on one line so the line-based checks can read a count next to its key. A scenario a tool cannot answer in one call is marked `none` and its checks count as failed, the same rule the MCP runner uses for a missing tool.

## Setup

| | |
|---|---|
| Machine | Windows 11, Zulu 27.0.1.1+4 as the runtime for every tool |
| Fork | main 1031875, uber-jar, `python -I bench/run_bench.py` (MCP over stdio) |
| JDK tool | `jfr` of Zulu 27.0.1.1 (`summary`, `view`, `print`, `assemble`) |
| JAFAR | `jfr-shell` **0.30.0** built from tag `v0.30.0` (commit `cfde965`), see below |
| Recordings | the six field recordings, now in the evidence vault (found, byte-identical copies), plus the 105 MB recording of 2026-11-29, the repository directory and two synthetic fixtures |
| Runner | `bench/run_cli_bench.py` (new), `bench/run_bench.py` for the fork |
| Result files | `bench/results/2026-11-29-{core,holdout}-{main-1031875,jfr-shell-0.30.0,jdk-jfr}.json` |

### What was actually installed, and how (JAFAR)
- **Version:** the newest tag is `v0.30.0`, published 2026-11-29. The newest on Maven Central is **0.29.0**, and the JBang catalog alias still pins 0.29.0. **No 0.32.0 exists**, and the GitHub releases have **no assets**, so there are no Windows binaries: JAFAR is a JVM jar.
- **Build:** cloned the tag and built `:jfr-shell:shadowJar` with Gradle 9.4.1. The build files ask for toolchains Java 25 (and 21 and 8 for some modules); only Zulu 26 and 27 are installed, and the toolchain resolver would have downloaded a JDK. I compiled every module with the installed Zulu 26 at the module's own `--release` (at least 21) through a local init script (`bench/alternatives/jafar-toolchain26.init.gradle`). It took five attempts; the jar is 10.1 MB. The result is not byte-identical to a release build.
- **First run downloads a backend:** the shell fetched the plugin `io.btrace:jfr-shell-jafar:0.29.0` and small dependencies (about 0.5 MB) from Maven Central into `~/.jfr-shell/plugins`. So the shell is **0.30.0 and its backend 0.29.0**. After that every run used `--offline`. Another backend (`jdk`) is a separate plugin and is not installed by default.
- **Runtime:** needs a JDK new enough for the jar (the catalog entry says Java 26+; the build file says 25).

### Command lines
```shell
python -I bench/run_bench.py --jar target/jfr-analyzer-mcp-1.0.0-SNAPSHOT-runner.jar --label core-main-1031875 --java "<zulu-27>\bin\java.exe" --recordings <map> --out <result>
python -I bench/run_cli_bench.py --tool jdk-jfr   --jfr "<zulu-27>\bin\jfr.exe" --scenarios bench/scenarios.json ... --out <result>
python -I bench/run_cli_bench.py --tool jfr-shell --java "<zulu-27>\bin\java.exe" --shell-jar jfr-shell-0.30.0-all.jar ... --out <result>
#   (the same with --scenarios bench/holdout.json)
# one jfr-shell call:  java -jar jfr-shell-0.30.0-all.jar --offline show <file> "events/jdk.SocketRead[duration>100ms] | count()" --format json
```

## Summary

| | fork (MCP) main 1031875 | `jfr-shell` 0.30.0 | `jfr` (Zulu 27) |
|---|---:|---:|---:|
| Core checks (30; E02 not mapped) | **30** | 14 | 8 |
| Core scenarios passed in full (of 23 that ran) | **23** | 13 | 7 |
| Core scenarios with no way to answer | 0 | 3 | 7 |
| Holdout checks (17) | 4 | **7** | 3 |
| Holdout scenarios passed in full (of 10) | 1 | **3** | 1 |
| Holdout scenarios with no way to answer | 0 | 0 | 4 |
| All checks (47) | **34** | 21 | 11 |
| Leak trap, planted values leaked of 7 (H07, H08, H09, H10) | 1, 4, 4, 7 | 2, 5, 5, 7 | 2, 7, 7, 7 |
| Time for the core suite (s, including one JVM start per call for the CLIs) | 39.7 | 26.3 | 29.5 |
| Time for the holdout suite (s) | 19.9 | 13.1 | 3.4 |

The fork's core score is its own suite and so says little; the comparison that matters is the **holdout** (jfr-shell 7, fork 4, jfr 3) and the **shape of what each tool lacks**.

## Per scenario (checks passed / checks; `none` = no way to answer in one call)

| ID | What | fork | jfr-shell | jfr |
|---|---|---|---|---|
| R01–R03 | the ranked rule report | 4/4, 4/4, 1/1 | none | none |
| E01 | missing file: an error with a message | 1/1 | 1/1 | 1/1 |
| E03 | the unfinished chunk is still analysed | 1/1 | 1/1 | 0/1 |
| E04 | a repository directory | 1/1 | 0/1 | 0/1 |
| Q01 | event types incl. the custom event | 2/2 | 2/2 | 2/2 |
| G01, G07 | exceptions by class | 1/1 each | 1/1 each | 1/1 each |
| G02 | exceptions over time | 1/1 | 1/1 | none |
| G03, G03b | hottest application stack | 1/1 | 0/1 | 0/1 |
| G04 | snapshot stack on a paused daemon | 1/1 | 1/1 | 0/1 |
| G05 | allocation by stack | 1/1 | 1/1 | 1/1 |
| G06 | parks by thread | 1/1 | 1/1 | none |
| G08 | GC causes | 1/1 | 1/1 | 0/1 |
| G09 | monitor contention by class | 1/1 | 1/1 | 1/1 |
| G10 | custom lock-hold event by method, weighted | 1/1 | 1/1 | none |
| G11 | JDK packages inclusive | 1/1 | 0/1 | none |
| G12 | socket reads by host | 1/1 | 1/1 | 1/1 |
| P01–P03 | no environment value, command line or account name in the output | 1/1 each | 0/1 each | 0/1 each |
| H01 | reads over 100 ms (truth **8,714**) | 0/1 | **1/1** | none |
| H02 | p99 per hour | 0/2 | 0/2 | none |
| H03 | writer holds over 50 ms by method (batch 6, setSyncState 4) | 0/3 | **3/3** | none |
| H04 | join on the thread | 0/2 | 0/2 | none |
| H05 | unfinished chunk named | 0/1 | 0/1 | 0/1 |
| H06 | forward slashes, lower-case drive | 2/2 | 2/2 | 2/2 |
| H07 | CRLF in a field, nothing leaked | 2/3 | 1/3 | 1/3 |
| H08–H10 | leak trap: thread names, cells, a cut line | 0/1 each | 0/1 each | 0/1 each |

## What the spikes found (each tested, not read from a README)

**`jfr-shell` (JAFAR)**
- **Filters with units work.** `events/jdk.SocketRead[duration>100ms] | count()` returned 8,714 in 3.0 s on the 105 MB recording: exactly the ground truth. `[reader=false and heldNanos>50ms] | groupBy(method)` returned batch 6, setSyncState 4: exact. These are the fork's #20 and the holdout's H01 and H03.
- **Durations are in nanoseconds.** `jdk.SocketRead` max 3.05695304E10 = 30.57 s, matching `jfr print`. The fork prints raw ticks (#19).
- **Percentiles per window work, per bucket not in one call.** `quantiles(0.99, path=duration)` over one hour gave 8.18193E8 ns = 818.2 ms: exact. `groupBy` has count, sum, avg, min and max, no percentile, so H02 needs one call per bucket.
- **The join is weaker than it looks.** `decorateByKey` takes the first matching decorator per event; it cannot say "any hold over 200 ms" (H04 returned 0; the truth is 2 by thread id, see the erratum at the end).
- **It reads an unfinished chunk without a word** (E03 returns 360 samples, no warning), refuses a repository directory ("No session open"), and has **no rule engine** (commands: show, metadata, chunks, compare, script, ps, tail).
- **No redaction at all:** environment values, command lines and thread names come out as recorded (one variable was already `[REDACTED]` in the recording itself).
- **Speed:** 0.4–3.9 s per call, a JVM start included.
- **Operational:** the first run downloads a backend plugin from Maven (see above); the shell/backend versions can skew (0.30.0 and 0.29.0 here).

**The JDK `jfr` tool**
- Its built-in views answer what they cover (exceptions by type, socket reads by host, contention by class, hot methods), in 0.2–3.7 s. No threshold, no filter, no bucket, no join, no grouping of a custom event.
- **`print` is raw:** no redaction, CR characters pass through, and environment values print in clear.
- **`jfr assemble` on the repository exits cleanly but embeds the unfinished chunk, and `jfr summary` then cannot read the result** ("locked stream state"). It fails silently where the fork's #13 asks for a warning.
- `jfr scrub` (from the handover) filters whole events, categories or threads: no field redaction.

**Smoke test A: `RecordingFile.write(Path, Predicate)` on the unfinished chunk**
It **throws** `IOException: Recording file is stuck in locked stream state` after reading 118,007 events and leaves no output file. Opening the file and listing its event types already throws. A finished chunk of the same repository is copied cleanly (279,284 events in, 279,284 out). So `write` is no way to repair or skip an open chunk: it has to be detected and left out before the call. Source: `bench/alternatives/SmokeA.java`.

**Smoke test B: JAFAR's `Scrubber` against the fork's redaction cases** (the synthetic leak trap, `bench/alternatives/SmokeB.java`, `leakscan.py`)
- It replaces a **whole field** of a named event type with `x` characters of the same length (`--scrub-field bench.Mail.path`). Of the 7 planted values, 2 (both secrets, which sit in fields) disappeared; **5 remain**, all in **thread names**.
- It **cannot reach thread names**: `--scrub-field java.lang.Thread.javaName` and `.osName` ran without an error and changed nothing; all 7 values stayed.
- It cannot rewrite part of a value (an address slug inside a path): the only action is the whole field. The Java API takes a guard `(guardValue, fieldValue) -> boolean`; my regex guard on the same field scrubbed the harmless path as well, and I did not find out why.
- So it can express "mask this field of this event type" and not "mask the address slugs in paths and thread names", which the fork's `Redactor` does.

**The parsers disagree on thread names in the real multi-chunk recording: settled by a spike (the JDK consumer is the one that is wrong)**
- On the 10-chunk, 105 MB recording, per-thread-name counts of `jdk.SocketRead` from **JMC (the fork) and from JAFAR agree to the last event**, and both differ from the **JDK's own consumer** (`jdk.jfr.consumer`, also `jfr print`): worker-6 has 71,440 reads in JMC and JAFAR and 156 in the JDK parser. All three agree on thread **ids**. The JDK parser reports exactly one name per thread id (238 ids); JAFAR reports 33 ids under more than one name.
- **Why:** kotlinx.coroutines renames its pool threads. `CoroutineScheduler.Worker.indexInArray` is a property whose setter assigns `name = "<scheduler>-worker-<index>"` (or `TERMINATED`), checked in the library source. A thread therefore has several names over a recording, and each chunk's constant pool records the name it had when the chunk was written.
- **Three synthetic recordings, each carrying the emitter's name and id in the event itself** (`bench/fixtures/MakeThreadFixture.java`, `MakeChurnFixture.java`, `MakeRenameFixture.java`; `bench/alternatives/ChurnTruth.java`):

| recording | chunks | events | JDK consumer | JMC (fork) | JAFAR |
|---|---:|---:|---|---|---|
| 4 pool names reused by different threads, `dump` between phases | 9 | 6,400 | exact | exact | exact |
| pool threads dying and names reused, live JFR repository, 1 MB chunks, 49 threads | 54 | 3.69 M | exact | exact | exact |
| **4 long-lived threads that rename themselves each phase**, `dump` between phases | 7 | 7,200 | **0 % right: every event gets the creation name** | 5 of 6 phases right | 5 of 6 phases right |

- So the JDK consumer shows the first name it saw for a thread id and **hides renames**; JMC and JAFAR follow each chunk's constant pool, which is what the file says. In the rename test both are wrong in the last phase (16.7 % of events, the creation name again); I did not find out why, and it is the same in both.
- **Consequences:** a core on `jdk.jfr.consumer` would be wrong for renamed threads, so the JDK parser is not a reason to prefer C over B, and keeping JMC (the fork's parser) is fine. The name of a thread is a per-chunk label; the **thread id** is the exact key, and the fork's by-thread output could print it. Issue #24 is updated.

## Recommendation: **C**

**The numbers behind it**
1. **What B would buy is small and builds on a parser nobody has verified.** JAFAR closes H01 and H03 (4 of the fork's 13 missing holdout checks) and gives correct units. Those are query features (filter, threshold, quantiles) that the fork can build itself: they are #20 and #19, and JAFAR's query language is a ready-made spec for their syntax.
2. **What B would not buy is the bulk of the work.** In every score the rule report (R01–R03, 9 checks), redaction (P01–P03 and H07–H10, 7 scenarios; the Scrubber cannot do slugs or thread names) and repository and open-chunk handling (E04, H05) are 0 for JAFAR. All of it has to be built either way, on a core we control.
3. **B costs operationally.** A source build that needed five attempts on toolchains, a Maven plugin fetched at run time (and a shell/backend version skew), a Maven Central that lags the tag by a release, a Java 25–26 runtime, and a 10 MB shell that fetches its backend at run time (the fat jar published on Maven Central is 40 MB), against a fork that already runs on the JVM it ships with.
4. **The parser question is the real risk and it favours owning the core.** If the JDK consumer is the right one on real recordings, both JMC (the fork) and JAFAR are wrong in the same way, and only a core on `jdk.jfr.consumer` fixes it, at zero dependency cost.

**The parser spike is done (see above):** the JDK consumer is the wrong one on renamed threads, JMC is as good as JAFAR's parser, so C keeps JMC; the open parser question is no longer a risk for C. What is left is the unexplained last-phase error that JMC and JAFAR share.

**What would flip it to B:** the owner accepts a Java 25+ runtime and a run-time plugin download and JAFAR publishes 0.30.x to Maven Central.

Not verified: why JMC and JAFAR are wrong in the last phase of the rename recording, how the JAFAR `jdk` backend behaves (its jar built from the tag gave the same names as the default; I did not confirm the override took effect), the cause of the Scrubber guard result, and any recording other than these.

**Erratum (added with the join, PR #28):** the ground truth of H04 was wrong. It was computed by thread *name* (5 slow reads, of 701 in all). A name is a per-chunk label that a pool reuses (#24); by thread **id** the threads that held the monitor over 200 ms did **2** slow reads, both on thread 318. The scenario and `GroundTruth.java` are corrected; the pass/fail of H04 in this scorecard does not change.
