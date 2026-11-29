"""Field bench for jfr-analyzer-mcp: plays a fixed scenario list over stdio against one server jar and a set of
recordings, scores each scenario against known ground truth, and writes a JSON result file.

Recordings are private (they hold file paths, process lists and account names), so they are never committed: map the
roles used in scenarios.json to local paths in a recordings.local.json next to this file (see recordings.example.json).
The result file holds timings, sizes, error flags and check outcomes only -- never raw tool output. Raw output can be
kept for local inspection with --raw-dir (outside the repository).

Usage:
  python -I bench/run_bench.py --jar target/jfr-analyzer-mcp-1.0.0-SNAPSHOT-runner.jar --label pr1 \
      --java "C:\\Program Files\\Zulu\\zulu-27\\bin\\java.exe" --out bench/results/2026-11-28-pr1.json [--raw-dir <dir>]
"""
import argparse, json, os, re, subprocess, sys, threading, time

HERE = os.path.dirname(os.path.abspath(__file__))
PRIVATE_TERMS = {}
PLANTED = {}  # set name -> [{"id", "pattern"}]: invented values the output must not contain (holdout.json)
FIXTURES = os.path.join(HERE, "fixtures", "generated")


def path_variant(path, variant):
    """The same file spelled the way other Windows clients spell it."""
    if variant == "forward-lower-drive":
        p = path.replace("\\", "/")
        return p[0].lower() + p[1:] if len(p) > 1 and p[1] == ":" else p
    if variant == "extended-prefix":
        return "\\\\?\\" + path
    if variant == "trailing-separator":
        return path.rstrip("\\/") + "\\"
    raise ValueError("unknown pathVariant " + variant)


class Server:
    def __init__(self, java, jar):
        self.p = subprocess.Popen([java, "-jar", jar], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        self.msgs, self.junk, self.next_id = [], [], 1
        threading.Thread(target=self._read, daemon=True).start()
        threading.Thread(target=lambda: [None for _ in self.p.stderr], daemon=True).start()

    def _read(self):
        for raw in self.p.stdout:
            s = raw.decode("utf-8", "replace").strip()
            if not s:
                continue
            try:
                self.msgs.append(json.loads(s))
            except ValueError:
                self.junk.append(s[:200])

    def send(self, obj):
        self.p.stdin.write((json.dumps(obj) + "\n").encode()); self.p.stdin.flush()

    def call(self, method, params=None, timeout=900):
        i = self.next_id; self.next_id += 1
        msg = {"jsonrpc": "2.0", "id": i, "method": method}
        if params is not None:
            msg["params"] = params
        t0 = time.time(); self.send(msg)
        while time.time() - t0 < timeout:
            for m in self.msgs:
                if m.get("id") == i:
                    return m, time.time() - t0
            time.sleep(0.02)
        return None, time.time() - t0

    def close(self):
        try:
            self.p.kill()
        except Exception:
            pass


def text_of(resp):
    if resp is None:
        return "", True, "timeout"
    if "error" in resp:
        return "", True, str(resp["error"].get("message", ""))
    res = resp.get("result", {})
    txt = "".join(c.get("text", "") for c in res.get("content", []) if c.get("type") == "text")
    return txt, bool(res.get("isError")), (txt[:300] if res.get("isError") else "")


def scrub(text, recs):
    """Result files are committed: replace every local recording path, the home directory and the user name."""
    if not text:
        return text
    for role, path in sorted(recs.items(), key=lambda kv: -len(kv[1])):
        text = text.replace(path, "<" + role + ">")
    home = os.path.expanduser("~")
    for h in {home, home.replace("\\", "/")}:
        text = re.sub(re.escape(h), "<home>", text, flags=re.I)
    user = os.environ.get("USERNAME") or os.environ.get("USER")
    if user:
        text = re.sub(r"(?<![A-Za-z0-9])" + re.escape(user) + r"(?![A-Za-z0-9])", "<user>", text, flags=re.I)
    return text


def run_check(check, txt, is_error, err):
    kind = check["kind"]
    if kind == "is_error_with_message":
        ok = is_error and len(err.strip()) >= check.get("min_len", 10) and "Internal error" not in err
        return ok, f"isError={is_error} message_len={len(err.strip())}"
    if is_error:
        return False, "tool error: " + err[:160]
    if kind == "contains":
        ok = re.search(check["pattern"], txt, re.I | re.M) is not None
        return ok, ("found" if ok else "absent")
    if kind == "not_contains":
        ok = re.search(check["pattern"], txt, re.I | re.M) is None
        return ok, ("absent" if ok else "present")
    if kind == "not_contains_private":
        # the terms live in the git-ignored recordings.local.json ("_private_terms"), never in scenarios.json
        terms = [t for t in PRIVATE_TERMS.get(check["terms"], []) if t]
        if not terms:
            return False, "no private terms configured"
        hits = sum(1 for t in terms if re.search(re.escape(t), txt, re.I))
        return hits == 0, f"{hits} of {len(terms)} private terms present"
    if kind == "no_planted_values":
        # the planted values are invented (bench/fixtures/MakeFixtures.java); the detail names ids, never values
        planted = PLANTED[check["set"]]
        hit = {p["id"]: len(re.findall(p["pattern"], txt, re.I)) for p in planted}
        leaked = {k: v for k, v in hit.items() if v}
        return not leaked, (f"leaked {len(leaked)} of {len(planted)} values, {sum(leaked.values())} occurrences"
                            + (": " + ", ".join(sorted(leaked)) if leaked else ""))
    if kind == "in_top_lines":
        lines = [l for l in txt.splitlines() if l.strip()][check.get("skip", 0):check.get("skip", 0) + check["n"]]
        ok = any(re.search(check["pattern"], l, re.I) for l in lines)
        return ok, f"in first {check['n']} data lines: {ok}"
    if kind == "count_at_least":
        m = None
        for l in txt.splitlines():
            if re.search(check["pattern"], l, re.I):
                nums = [int(x.replace(",", "")) for x in re.findall(r"(?<![\w.])\d[\d,]*(?![\w.])", l)]
                m = max(nums) if nums else None
                break
        ok = m is not None and m >= check["min"]
        return ok, f"count={m}"
    if kind == "max_chars":
        return len(txt) <= check["max"], f"chars={len(txt)}"
    if kind == "field_values_masked":
        # every value of check["field"] must be masked or empty; never prints a value
        vals = [m.group(1).strip() for m in re.finditer(r"\b" + re.escape(check["field"]) + r"=(.*?)(?:\s*\||$)", txt, re.M)]
        mask = re.compile(r"[<\[{(]?\s*(redacted|masked|withheld|\*+|\$\{[^}]+\})\s*[>\]})]?", re.I)
        refused = re.search(r"refus|not allowed|sensitive", txt, re.I) is not None and not vals
        clear = [v for v in vals if v and not mask.fullmatch(v)]
        return (refused or (vals and not clear)), f"values={len(vals)} clear={len(clear)} refused={refused}"
    if kind == "min_lines":
        n = len([l for l in txt.splitlines() if l.strip()])
        return n >= check["min"], f"lines={n}"
    return False, "unknown check kind " + kind


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--jar", required=True); ap.add_argument("--label", required=True)
    ap.add_argument("--java", default="java"); ap.add_argument("--out", required=True)
    ap.add_argument("--scenarios", default=os.path.join(HERE, "scenarios.json"))
    ap.add_argument("--recordings", default=os.path.join(HERE, "recordings.local.json"))
    ap.add_argument("--raw-dir", default=None)
    a = ap.parse_args()
    scen = json.load(open(a.scenarios, encoding="utf-8"))
    recs = json.load(open(a.recordings, encoding="utf-8"))
    PRIVATE_TERMS.update(recs.pop("_private_terms", {}))
    PLANTED.update(scen.get("planted", {}))
    # synthetic fixtures: role "fx-<name>" is bench/fixtures/generated/<name>.jfr (java bench/fixtures/MakeFixtures.java)
    for role in {s["role"] for s in scen["scenarios"] if s.get("role", "").startswith("fx-")}:
        recs.setdefault(role, os.path.join(FIXTURES, role[3:] + ".jfr"))
    variants = {}
    srv = Server(a.java, a.jar)
    out = {"label": a.label, "jar": os.path.basename(a.jar), "started": time.strftime("%Y-%m-%dT%H:%M:%S"), "scenarios": []}
    try:
        init, dt = srv.call("initialize", {"protocolVersion": "2024-11-05", "capabilities": {}, "clientInfo": {"name": "bench", "version": "1"}}, 120)
        srv.send({"jsonrpc": "2.0", "method": "notifications/initialized"})
        out["initialize_s"] = round(dt, 2)
        tl, _ = srv.call("tools/list", {}, 60)
        tools = {t["name"]: sorted((t.get("inputSchema") or {}).get("properties", {}).keys()) for t in (tl or {}).get("result", {}).get("tools", [])}
        out["tools"] = tools
        for s in scen["scenarios"]:
            r = {"id": s["id"], "title": s["title"], "tool": s["tool"], "role": s.get("role")}
            if s["tool"] not in tools:
                r.update(status="unsupported", checks=[{"name": c["name"], "ok": False, "detail": "tool absent"} for c in s.get("checks", [])])
                out["scenarios"].append(r); print(f"{s['id']}: unsupported ({s['tool']})"); continue
            args = dict(s.get("args", {}))
            if "role" in s:
                path = recs.get(s["role"])
                if path is None:
                    r.update(status="skipped", reason="role not mapped"); out["scenarios"].append(r); continue
                if not os.path.exists(path) and s["role"] != "missing":
                    # a recording that is gone is not a tool failure: leave it out of the totals and say so
                    r.update(status="skipped", reason="recording file not found"); out["scenarios"].append(r)
                    print(f"{s['id']}: skipped (recording file not found)"); continue
                if s.get("pathVariant"):
                    r["pathVariant"] = s["pathVariant"]
                    path = path_variant(path, s["pathVariant"])
                    variants[s["id"]] = path  # scrubbed from the result file like a recording path
                args["jfrFilePath"] = path
            # drop arguments the tool does not declare (older servers), and note it
            dropped = [k for k in args if k not in tools[s["tool"]]]
            for k in dropped:
                args.pop(k)
            resp, dt = srv.call("tools/call", {"name": s["tool"], "arguments": args}, s.get("timeout", 900))
            txt, is_err, err = text_of(resp)
            checks = []
            for c in s.get("checks", []):
                ok, detail = run_check(c, txt, is_err, err)
                checks.append({"name": c["name"], "ok": ok, "detail": scrub(detail, {**recs, **variants})})
            r.update(status="ran", seconds=round(dt, 2), chars=len(txt), lines=txt.count("\n") + (1 if txt else 0),
                     is_error=is_err, dropped_args=dropped, checks=checks)
            out["scenarios"].append(r)
            if a.raw_dir:
                os.makedirs(a.raw_dir, exist_ok=True)
                open(os.path.join(a.raw_dir, f"{a.label}-{s['id']}.txt"), "w", encoding="utf-8").write(txt or err)
            print(f"{s['id']}: {dt:.1f}s chars={len(txt)} err={is_err} " + " ".join(f"[{'PASS' if c['ok'] else 'fail'}] {c['name']}" for c in checks))
        out["stdout_noise_lines"] = len(srv.junk)
    finally:
        srv.close()
    out["passed"] = sum(1 for s in out["scenarios"] for c in s.get("checks", []) if c["ok"])
    out["total_checks"] = sum(len(s.get("checks", [])) for s in out["scenarios"])
    os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
    json.dump(out, open(a.out, "w", encoding="utf-8"), indent=1)
    print(f"== {a.label}: {out['passed']}/{out['total_checks']} checks passed; stdout noise lines: {out['stdout_noise_lines']}")


if __name__ == "__main__":
    main()
