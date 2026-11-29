# Scorecard 2026-11-29: the holdout gaps closed in the fork, driven against the benches (stacked PRs #25, #26, #27)

After the step-0 comparison (`2026-11-29-alternatives-jafar-and-jdk.md`) the gaps of the fork were fixed one item at a time, each verified by running the real holdout and core suites against the built jar, with unit tests, a speed check and the ground truth of the JDK parser (`bench/holdout-truth/GroundTruth.java`). Same recordings, runner and checks as before; the only change to a scenario is that H01 and H03 now ask with the new `where` argument, which is what "the closest available call" means in `holdout.json`.

## Score, step by step (main 1031875 at the start)

| Build | Unit tests | Core (30) | Holdout (17) | What changed |
|---|---:|---:|---:|---|
| main 1031875 | 57 | 30 | 4 | |
| + redaction, PR #25 (#22) | 66 | 30 | 5 | `%40`, `_at_`, more slug domains, credentials, redact before the line cap |
| + unfinished chunk, PR #26 (#13) | 74 | 30 | 6 | the chunk header decides; the repository report names the skipped chunk |
| + filters and units, PR #27 (#20, #19) | 93 | 30 | 12 | `where`, `groupBy=all`, per-bucket p99, milliseconds |
| + the join, PR #28 | 99 | 30 | **14** | `field in events(type, condition)`, thread ids in `groupBy=thread` |

For comparison, from the step-0 scorecard: `jfr-shell` 0.30.0 holdout 7/17, the JDK `jfr` tool 3/17.

## Holdout, scenario by scenario, on the last build

| ID | Question | Result | Answer (ground truth) |
|---|---|---|---|
| H01 | reads over 100 ms | pass | `8714` (8,714) |
| H02 | p99 per hour | pass | 30092.485, 30035.441, 253.928, **149.465**, **818.193**, 30071.598 ms (30092.5, 30035.4, 253.9, 149.5, 818.2, 30071.6) |
| H03 | writer holds over 50 ms by method | pass | batch 6, setSyncState 4 (same) |
| H04 | join on the thread | pass | `2  DefaultDispatcher-worker-1#318`: thread 318, 2 slow reads, no other thread (truth by id: 2; the JDK parser calls thread 318 worker-15, JMC reads the chunk's label worker-1) |
| H05 | unfinished chunk named | pass | `warning: Skipped unfinished chunk <name>: the JVM was still writing it.` |
| H06 | forward slashes, lower-case drive | pass | |
| H07 | CRLF in a field, nothing leaked | 2/3 | an unmarked secret survives |
| H08 | leak trap: thread names | pass | 0 of 7 leaked (was 4) |
| H09, H10 | leak trap: cells, a cut line | fail, 1 of 7 each | an unmarked secret in a file name |

## What is not fixed, and why

1. ~~H04, the join across event types~~ is built (PR #28): `where="duration>1s and thread in events(org.krost.unidrive.StateDatabaseHold, heldNanos>200ms)"`, keyed by thread id. `jfr-shell`'s `decorateByKey` takes the first matching event and fails the same question.
2. **A secret with no marker word** (`FAKE-9f8e7d6c5b4a` bare in a sentence, `export-FAKE-s3cr3t-0a1b2c.csv`): H07, H09 and H10 keep 1 of 7. A rule for it would also mask commit hashes in paths; the configured terms (`JFR_MCP_REDACT_TERMS`) cover known values.
3. **The evidence columns of `getReport`** (#19 part 2, #12): header row, the right weight per rule.
4. ~~Thread ids next to names~~ (#24 suggestion) is done with the join: `groupBy=thread` keys are `name#id`.

## Speed (3.7 M events, 110 MB, 54 chunks, one query per row, fork on Zulu 27)

| Query | Time |
|---|---:|
| cold load and `groupBy=all` count | 1.7 s |
| count with `where tid>0` | 0.7 s |
| count with a regex `where` (1.5 M of 3.7 M match) | 0.9 s |
| weighted aggregate over 49 groups, filtered | 1.5 s |
| `timeseries`, 1 s buckets, with sum, max and p50/p90/p99 | 0.7 s |
| `events` with `where`, limit 200 | 0.4 s |
| join: the threads of a 1.5 M-event subset, then count | 2.3 s |
| join with a filter and `groupBy=thread` | 1.7 s |
| join across two event types (3.7 M x 1 M) | 0.7 s |
| redaction of 8 MB of event-like text | 6.3 MB/s without trigger words, 2.5 MB/s with them (3.0 before) |

## Things that changed for a caller
- `duration` and every other time span is in **milliseconds** (it was ticks or nanoseconds); aggregate headers say `[ms]`.
- `timeseries` with a field has five more columns after the sum.
- An event line is redacted before the 500-character cap.
- Two existing tests used `token=` as an arbitrary label and were renamed, because `token=` is now a secret key.
- `groupBy=thread` keys are `name#id` (the id is the thread, the name a per-chunk label).

**Erratum (added with the join, PR #28):** the ground truth of H04 was wrong. It was computed by thread *name* (5 slow reads, of 701 in all). A name is a per-chunk label that a pool reuses (#24); by thread **id** the threads that held the monitor over 200 ms did **2** slow reads, both on thread 318. The scenario and `GroundTruth.java` are corrected; the pass/fail of H04 in this scorecard does not change.
