"""Counts the planted leak-trap values (bench/holdout.json 'planted') in the raw bytes of a recording and in `jfr print` output."""
import json, re, subprocess, sys
planted = json.load(open(sys.argv[1], encoding="utf-8"))["planted"]["leak-trap"]
data = open(sys.argv[2], "rb").read().decode("latin-1")
printed = subprocess.run([sys.argv[3], "print", sys.argv[2]], capture_output=True).stdout.decode("utf-8", "replace")
for label, text in (("raw bytes", data), ("jfr print", printed)):
    hits = {p["id"]: len(re.findall(p["pattern"], text, re.I)) for p in planted}
    leaked = {k: v for k, v in hits.items() if v}
    print(f"  {label:10s}: {len(leaked)} of {len(planted)} planted values present, {sum(leaked.values())} occurrences" + (": " + ", ".join(sorted(leaked)) if leaked else ""))
