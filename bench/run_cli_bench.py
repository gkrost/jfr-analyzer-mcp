"""Runs the same scenarios (scenarios.json and holdout.json) against command-line tools instead of the MCP server:
the JDK's own `jfr` tool and JAFAR's `jfr-shell`. The scenario list, the recordings map and the checks are the ones of
run_bench.py (it is imported); what differs is the binding: one command line (or several) per scenario and tool, in
alt_bindings.json. A scenario with no binding, or marked "unsupported", is a tool that has no way to answer it: its
checks count as failed, like a missing MCP tool in run_bench.py. Exit code != 0 is a tool error; stderr is its message.

Usage:
  python -I bench/run_cli_bench.py --tool jdk-jfr --label jdk-jfr --out bench/results/<date>-jdk-jfr.json \
      --scenarios bench/scenarios.json --recordings <map> --jfr "<path>\\jfr.exe" [--raw-dir <dir outside the repo>]
  python -I bench/run_cli_bench.py --tool jfr-shell --java "<path>\\java.exe" --shell-jar <jfr-shell all jar> ...
"""
import argparse, json, os, re, shutil, subprocess, sys, tempfile, time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)  # python -I leaves the script's folder off the path
import run_bench as rb
NOISE = re.compile(r"^Picked up JAVA_TOOL_OPTIONS.*$", re.M)


def run_steps(steps, subst, timeout):
    """Runs the command lines in order; the answer is the last one's stdout. A failing step ends the scenario."""
    out, err, code, t0 = "", "", 0, time.time()
    for step in steps:
        cmd = [a.format(**subst) for a in step]
        try:
            p = subprocess.run(cmd, capture_output=True, timeout=timeout, cwd=subst["tmp"])
        except subprocess.TimeoutExpired:
            return "", "timeout after %ds" % timeout, 124, time.time() - t0
        out = p.stdout.decode("utf-8", "replace")
        err = NOISE.sub("", p.stderr.decode("utf-8", "replace")).strip()
        code = p.returncode
        if code != 0:
            break
    return out, err, code, time.time() - t0


def json_rows(txt):
    """jfr-shell --format json prints one field per line; put each row on one line (k=v | k=v), like the MCP does,
    so the line-based checks can read a count next to its key. Presentation only: no value is changed."""
    try:
        data = json.loads(txt)
    except ValueError:
        return txt
    rows = data if isinstance(data, list) else [data]
    lines = []
    for row in rows:
        lines.append(" | ".join(f"{k}={v}" for k, v in row.items()) if isinstance(row, dict) else str(row))
    return "\n".join(lines)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--tool", required=True, choices=["jdk-jfr", "jfr-shell"])
    ap.add_argument("--label", required=True); ap.add_argument("--out", required=True)
    ap.add_argument("--scenarios", default=os.path.join(HERE, "scenarios.json"))
    ap.add_argument("--bindings", default=os.path.join(HERE, "alt_bindings.json"))
    ap.add_argument("--recordings", default=os.path.join(HERE, "recordings.local.json"))
    ap.add_argument("--jfr", default="jfr"); ap.add_argument("--java", default="java")
    ap.add_argument("--shell-jar", default=""); ap.add_argument("--timeout", type=int, default=300)
    ap.add_argument("--raw-dir", default=None)
    a = ap.parse_args()
    scen = json.load(open(a.scenarios, encoding="utf-8"))
    bind = json.load(open(a.bindings, encoding="utf-8"))[a.tool]
    recs = json.load(open(a.recordings, encoding="utf-8"))
    rb.PRIVATE_TERMS.update(recs.pop("_private_terms", {}))
    rb.PLANTED.update(scen.get("planted", {}))
    for role in {s["role"] for s in scen["scenarios"] if s.get("role", "").startswith("fx-")}:
        recs.setdefault(role, os.path.join(rb.FIXTURES, role[3:] + ".jfr"))
    out = {"label": a.label, "tool": a.tool, "started": time.strftime("%Y-%m-%dT%H:%M:%S"), "scenarios": []}
    variants = {}
    for s in scen["scenarios"]:
        r = {"id": s["id"], "title": s["title"], "role": s.get("role")}
        b = bind.get(s["id"])
        checks = s.get("checks", [])
        if not b or "unsupported" in b:
            r.update(status="unsupported", reason=(b or {}).get("unsupported", "no binding"),
                     checks=[{"name": c["name"], "ok": False, "detail": "no way to answer"} for c in checks])
            out["scenarios"].append(r); print(f"{s['id']}: unsupported"); continue
        path = recs.get(s["role"]) if "role" in s else ""
        if "role" in s and (path is None or (not os.path.exists(path) and s["role"] != "missing")):
            r.update(status="skipped", reason="recording file not found"); out["scenarios"].append(r)
            print(f"{s['id']}: skipped"); continue
        if s.get("pathVariant"):
            path = rb.path_variant(path, s["pathVariant"]); variants[s["id"]] = path; r["pathVariant"] = s["pathVariant"]
        tmp = tempfile.mkdtemp(prefix="cli-bench-")
        try:
            subst = {"file": path, "jfr": a.jfr, "java": a.java, "jar": a.shell_jar, "tmp": tmp,
                     "dir": os.path.dirname(path) if path else ""}
            txt, err, code, dt = run_steps(b["steps"], subst, a.timeout)
            if b.get("format") == "json-rows" and code == 0:
                txt = json_rows(txt)
        finally:
            shutil.rmtree(tmp, ignore_errors=True)
        is_err = code != 0
        res = []
        for c in checks:
            ok, detail = rb.run_check(c, txt, is_err, err if is_err else "")
            res.append({"name": c["name"], "ok": ok, "detail": re.sub(r"\S*cli-bench-\w+", "<tmp>", rb.scrub(detail, {**recs, **variants}))})
        r.update(status="ran", seconds=round(dt, 2), chars=len(txt), lines=txt.count("\n") + (1 if txt else 0),
                 is_error=is_err, exit_code=code, note=b.get("note", ""), checks=res)
        out["scenarios"].append(r)
        if a.raw_dir:
            os.makedirs(a.raw_dir, exist_ok=True)
            open(os.path.join(a.raw_dir, f"{a.label}-{s['id']}.txt"), "w", encoding="utf-8").write(txt or err)
        print(f"{s['id']}: {dt:.1f}s chars={len(txt)} exit={code} " + " ".join(f"[{'PASS' if c['ok'] else 'fail'}] {c['name']}" for c in res))
    out["passed"] = sum(1 for s in out["scenarios"] for c in s.get("checks", []) if c["ok"])
    out["total_checks"] = sum(len(s.get("checks", [])) for s in out["scenarios"])
    os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
    json.dump(out, open(a.out, "w", encoding="utf-8"), indent=1)
    print(f"== {a.label}: {out['passed']}/{out['total_checks']} checks passed")


if __name__ == "__main__":
    main()
