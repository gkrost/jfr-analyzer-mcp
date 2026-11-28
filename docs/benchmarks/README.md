# Field bench: tracking progress (or regressions) of the tools

The bench plays one fixed list of scenarios (`bench/scenarios.json`) over stdio against a server jar and six real recordings. It scores each scenario against **ground truth**: what a manual analysis of the same recordings established (see `docs/field-evaluation-2026-11-28.md`, §4).
- A failing check is a **tracked gap**, not a bench error.
- Run it on every change and compare the scorecard with the last one.

## Files

| Path | What | Committed? |
|---|---|---|
| `bench/run_bench.py` | the stdio client, the checks and the scrubbing | yes |
| `bench/scenarios.json` | the scenario list: role, tool, args, checks | yes |
| `bench/recordings.example.json` | the template for the role → path map | yes |
| `bench/recordings.local.json` | your local paths to the recordings | **no** (git-ignored; the recordings hold private data) |
| `bench/results/<date>-<label>.json` | one run: timings, sizes, error flags, check outcomes, all scrubbed of paths and user names | yes |
| `docs/benchmarks/<date>-*.md` | the readable scorecard per comparison | yes |

The recordings themselves are never committed. They contain file paths, process lists, environment values and account-derived names. A result file stores only numbers, booleans and short details scrubbed of local paths, the home directory and the user name. Raw tool output goes to `--raw-dir` (outside the repository) when you want to inspect it.

## Run

```shell
./mvnw -q -B package -Dquarkus.package.jar.type=uber-jar -DskipTests
python -I bench/run_bench.py --jar target/jfr-analyzer-mcp-1.0.0-SNAPSHOT-runner.jar --label <label> \
    --java "<path to java>" --out bench/results/<yyyy-mm-dd>-<label>.json [--raw-dir <dir outside the repo>]
```

For a before/after comparison, build both commits in separate worktrees and run the bench on each with the same `recordings.local.json`.

## Scenario groups

| Group | What it measures |
|---|---|
| R | the rule report: ranking, compactness, clean texts, redaction |
| E | errors and odd inputs: a missing file, a directory, an unfinished chunk, a repository |
| Q | discovery (`eventTypes`) |
| G | ground truth: one scenario per finding of the 2026-11-28 analysis, each asking whether the tool surfaces the cause in one call |
| P | privacy: sensitive event types, account-derived names |

To add a scenario, add an entry to `scenarios.json` with an `id`, a `role`, the `tool`, its `args`, and checks of kind `contains`, `not_contains`, `in_top_lines`, `count_at_least`, `min_lines`, `max_chars`, `is_error_with_message` or `field_values_masked`. Never write a check that would need private text in the repository: match the shape, for example a class name or a host, not a user's file name.

## Scorecards

| Date | Comparison | Score | Scorecard |
|---|---|---|---|
| 2026-11-28 | main 491a16d → PR #1 ca4210b | 5/31 → **25/31** | [2026-11-28-baseline-vs-pr1.md](2026-11-28-baseline-vs-pr1.md) |
| 2026-11-28 | PR #2 97f7a09, PR #4 69521372, PR #4 + b16ca97 | 25/31, 28/31, **31/31** | [2026-11-28-pr2-pr4.md](2026-11-28-pr2-pr4.md) |
| 2026-11-28 | main ee1d423 (all of #1–#6), and main-154 against main-156 | **31/31**, 28.4 s | [2026-11-28-rerun-latest.md](2026-11-28-rerun-latest.md) |
