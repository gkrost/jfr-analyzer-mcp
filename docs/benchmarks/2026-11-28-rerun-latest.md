# Re-run 2026-11-28 night: the latest MCP (main ee1d423) on the field recordings, and main-154 against main-156

## 1. The field bench on the latest main
- **main ee1d423**, which has #6 merged, so #1, #2, #4 and the review fix b16ca97 are all on main.
- **Build and tests:** 57 tests, 0 failures.
- **Bench:** **31/31 checks**, in 28.4 s for all 24 scenarios (33 k characters of output).

| Build | Checks | Note |
|---|---|---|
| main 491a16d (baseline) | 5/31 | `getReport` only |
| main 1cdf067 (only #1 had reached main) | 24/30 | the stacked merges were stranded |
| **main ee1d423** | **31/31** | everything from #1–#6 |

The agent analysis of the same recordings took 38–53 min and about 400 k tokens per daemon. The bench answers all of its ground-truth questions in under half a minute.

## 2. main-154 against main-156, through the latest MCP
**Recordings**
- main-154: engine 7e26872d, 2.24 h, from 07:42 local.
- main-156: engine 3fab823b, a 1.78 h snapshot from 18:41 local.

**What changed between the builds:** the merges since 7e26872d fixed only cli#1073 (the full-drive hold). The JFR findings cli#1079–#1087 are still open.

**What happened in the main-156 window:**
- **OneDrive profile:** a live test drive (3 uploads, the sync scope narrowed and widened again, a re-enumeration of 88 folders).
- **Internxt profile:** paused. The drive had been emptied, so its 566 failed rows are final `parent_gone` refusals. It was resumed for 3 minutes and then paused again.

Rates are per hour; the MCP's `aggregate` was used, and `groupBy=package` for the TLS share.

### OneDrive profile (main-156 was not idle, so only the shares compare)

| Signal | main-154 | main-156 | Reading |
|---|---|---|---|
| `sun.security` share of CPU samples | 20.8 % | 19.1 % | **unchanged**: a new TLS connection per poll is still the largest idle cost (cli#1082 open) |
| Upload-snapshot share | 1.2 % | 4.4 % | the test drive's uploads |
| ipc-io parks/h | 16,372 | 29,280 | the test drive's IPC traffic; the 1 s recheck itself is unchanged (cli#1081 open) |
| CPU samples/h | 365 | 7,062 | the test drive and the re-enumeration |
| Exceptions/h | 2,445 | 19,486 | `WindowsException` and `NoSuchFileException` from the re-enumeration's path probes (cli#1087) |
| GCs/h | 2.7 | 33 | the same |

### Internxt profile (paused in both windows)

| Signal | main-154 | main-156 | Reading |
|---|---|---|---|
| CPU samples/h | 1,094 | 4,721 | **4.3× higher while paused** |
| Upload-snapshot share | 67.6 % | **80.9 %** | **worse**: the status snapshot now walks 572 pending and 566 failed rows on every poll (cli#1080) |
| Exceptions/h | 15,159 | 16,194 | unchanged; still mostly the rule-file probes (`NoSuchFileException` + `WindowsException`, cli#1080/#1087) |
| ipc-io parks/h | 16,270 | 19,974 | +23 %; the 1 s recheck is unchanged (cli#1081) |
| Thread starts/h | 379 | 375 | **unchanged**: the websocket still reconnects every 60 s (cli#1083) |
| GCs/h | 196 | 90 | −54 %: fewer rows rebuilt per poll in this window |

**JMC rules (`compare`):**
- OneDrive: `ApplicationHalts` and `SocketWrite` rose to WARNING, and `ContextSwitch`, `FileForce`, `MethodProfiling` and `VMOperations` to INFO. That fits the test drive's I/O.
- Internxt: `ApplicationHalts`, `HighGc` and `SocketRead` rose to INFO.

### Conclusions
1. **No regression from the new engine build in the signals the open issues track.** TLS per poll, the IPC recheck, websocket churn and the exception sites are unchanged, as expected while cli#1079–#1087 are open.
2. **cli#1080 (the status snapshot per poll) is the cost to fix first.** On a paused account with about 1,100 pending and failed rows it takes 81 % of the daemon's CPU samples, 4.3× more than in the morning window.
3. **This comparison took about 10 s per pair through the MCP.** It needed per-hour rates computed by hand from `jfr summary` durations. A `ratesPerHour` option on `aggregate`, or a duration in `eventTypes` that scripts can parse, would remove that step (roadmap C2).
