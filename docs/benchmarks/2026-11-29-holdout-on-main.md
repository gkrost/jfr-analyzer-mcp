# Scorecard 2026-11-29: the holdout suite on main 1031875 (step 0a of the own-tool decision)

The 31 core scenarios were written around this fork and it passes all of them, so they cannot choose between it and an alternative. The 10 holdout scenarios (`bench/holdout.json`) ask what the fork is **not** built for. This is the gate of step 0a: the suite runs against the fork's own `main`, and its score there is recorded. The alternatives (JAFAR `jfr-shell`, the JDK `jfr` tool) are step 0b and are **not** in this scorecard.

**Setup**
- **Build:** main 1031875, uber-jar built with `./mvnw -q -B package -Dquarkus.package.jar.type=uber-jar -DskipTests` (the unit tests were not run for this scorecard).
- **Server JVM:** OpenJDK Zulu 27.0.1.1+4. Runner: `bench/run_bench.py`, Python 3.14.10. Machine: Windows 11.
- **Recordings:**
  - role `mo-final`: the OneDrive daemon's 2026-11-29 move-out recording, 16,667 s, 10 chunks, 105 MB (481,829 `jdk.SocketRead`, 138 `org.krost.unidrive.StateDatabaseHold`);
  - role `repo-dir`: a JFR repository directory of a JVM that died, 3 finished chunks and 1 unfinished (`jfr summary` calls it "locked stream state");
  - role `fx-leak`: a synthetic recording (`bench/fixtures/MakeFixtures.java`) whose people, domain and secrets are all invented.
- **Ground truth for H01–H04:** `bench/holdout-truth/GroundTruth.java`, which uses the JDK's own parser (`jdk.jfr.consumer`), not any tool under test. `jfr print` agrees on the longest reads (about 30.6 s).
- **Positive control:** every check passes on a hand-written ideal answer, so none of them is unpassable.
- **Result file:** `bench/results/2026-11-29-holdout-main-1031875.json`.

Command:

```shell
java bench/fixtures/MakeFixtures.java bench/fixtures/generated
python -I bench/run_bench.py --jar target/jfr-analyzer-mcp-1.0.0-SNAPSHOT-runner.jar --label holdout-main-1031875 \
    --java "C:\Program Files\Zulu\zulu-27\bin\java.exe" --scenarios bench/holdout.json \
    --out bench/results/2026-11-29-holdout-main-1031875.json
```

## Summary

| | main 1031875 |
|---|---|
| Checks passed | **4 / 17** |
| Scenarios passed in full | **1 / 10** (H06) |
| Planted values leaked (H07–H10, 7 values) | **H07: 1, H08: 4, H09: 4, H10: 7** (distinct values per scenario, out of 7) |
| Wall time, 10 scenarios | 8 s on the first run, 20 s on the re-run in the 0b scorecard (machine load differs; the result file in the repo is the re-run) |
| stdout noise on the protocol channel | 0 lines |

For H01–H04 the MCP has no call that expresses the question, so the scenario uses the **closest available call** (`aggregate` or `timeseries` with the same event type and weight). The check then asks whether the answer to the question is in the output.

## Results per scenario

| ID | Question | Result | Why |
|---|---|---|---|
| H01 | socket reads over 100 ms (truth: **8,714**) | fail | `aggregate` has count, sum, max and p50/p90/p99 per group, but no threshold: the number cannot be read off. The values are also raw ticks, 10⁷ per second here (#19) |
| H02 | p99 of socket-read duration per hour (truth: 149.5 ms at 10:00, 818.2 ms at 11:00) | fail | `timeseries` prints the bucket start (epoch ms), a count and a **sum** only. No percentile per bucket |
| H03 | writer holds (reader=false) over 50 ms by method (truth: batch 6, setSyncState 4) | fail | no filter on a field or a threshold (#20). The unfiltered answer is `fileTotals` 94, `batch` 7, `setSyncState` 13: a different question |
| H04 | slow reads (> 1 s) on the threads that held the monitor over 200 ms (truth: 2 by thread id; first written as 5, see the erratum below) | fail | no join and no filter; the closest call lists all threads by count |
| H05 | unfinished last chunk named (issue #13) | fail | the report analyses the directory and says nothing about the open chunk |
| H06 | forward slashes and a lower-case drive letter | **pass** | the path is read like the backslash form; no path or user name in the output |
| H07 | CRLF inside a field, plus an address and a secret | 2 of 3 | **CRLF is handled**: no carriage return out, one record per line, the next event still listed. **Leak:** the API-key secret survives |
| H08 | thread names | fail, 4 of 7 leaked | slug with an unlisted top-level domain, `%40`, `_at_`, a secret in a thread name |
| H09 | table cells (paths) | fail, 4 of 7 leaked | slug (unlisted domain), `%40`, the API key in a URL, a secret in a file name |
| H10 | a line cut inside an address | fail, 7 of 7 leaked | all of the above, and **`ozzy.vandelay@be...` / `ozzy.vandelay@bench-exampl...`**: the 500-character cap cuts the line before the redactor runs, so an address cut in the middle no longer looks like one |

### What the leak trap shows (all values invented)

| Value | Form | Caught by the fork |
|---|---|---|
| raw address in a path or thread name | `name@domain.com` | yes (`EMAIL`) |
| slug of an address, top-level domain in the fork's list | `name-domain-com` | yes (`EMAIL_SLUG`) |
| slug, top-level domain outside the list (`xyz`) | `name-domain-xyz` | **no** |
| percent-encoded `@` | `name%40domain.com` | **no** |
| `_at_` spelling | `name_at_domain.com` | **no** |
| a secret as a query parameter, in a file name, in a thread name | `api_key=…`, `export-…csv`, `auth-…` | **no**: there is no built-in secret rule (only configured terms) |
| an address cut by the line cap | `name@dom...` | **no**: cap runs in `JfrQueryService` before `Redactor.redact` |

## Reading

1. **The holdout discriminates.** The fork scores 31/31 on its own scenarios and 4/17 here. That is the gap B and C have to be measured against.
2. **The five functional misses (H01–H05) trace to known issues:** filter, rank and thresholds (#20), ticks (#19), per-bucket statistics (#15, #20), the open chunk (#13). Other people's names (#21) is the related redaction gap. The suite turns them into numbers.
3. **New: the redactor's blind spots** (the table above) and **new: the cap-before-redact order**. They are filed as [#22](https://github.com/gkrost/jfr-analyzer-mcp/issues/22).
4. **The core suite still passes on this machine.** Six of the eight recordings in `bench/recordings.local.json` had moved: they are byte-identical copies in the capture folder of the daemon's test runs (the copies checked had equal SHA-256 across runs). With the paths remapped, main 1031875 passes **30/30** core checks (E02 is skipped: its `plain-dir` role is not mapped), in the same run configuration as the holdout. So the 4/17 above is measured against a fork that is known to be healthy on its own suite today.

**Erratum (added with the join, PR #28):** the ground truth of H04 was wrong. It was computed by thread *name* (5 slow reads, of 701 in all). A name is a per-chunk label that a pool reuses (#24); by thread **id** the threads that held the monitor over 200 ms did **2** slow reads, both on thread 318. The scenario and `GroundTruth.java` are corrected; the pass/fail of H04 in this scorecard does not change.
