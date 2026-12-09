#!/usr/bin/env python3
"""Touchpoint guard: keeps our edits to Nuvio One's files from spreading or growing (LAUNCHER_RULES.md section 0).

Compares Nuvio One files we modify (since the commit in NUVIO_ONE_BASE) with scripts/touchpoints_baseline.txt.
Fails if a Nuvio One file is edited that isn't in the baseline, or an edit grows past max(baseline, 30) added lines.
  scripts/check_touchpoints.py            check (CI)
  scripts/check_touchpoints.py --update   rewrite the baseline after a deliberate, recorded hook change
"""
import subprocess, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BASELINE = ROOT / "scripts/touchpoints_baseline.txt"
EXTS = (".kt", ".kts", ".java", ".gradle", ".xml", ".pro", ".cmake", ".txt")
LIMIT = 30


def edits():
    base = (ROOT / "NUVIO_ONE_BASE").read_text().split()[0]
    out = subprocess.run(["git", "diff", "--numstat", "--diff-filter=M", base, "HEAD"],
                         cwd=ROOT, check=True, capture_output=True, text=True).stdout
    result = {}
    for line in out.splitlines():
        added, _, path = line.split("\t", 2)
        if added != "-" and path.endswith(EXTS) and not path.startswith(".github/"):
            result[path] = int(added)
    return result


def main():
    current = edits()
    if "--update" in sys.argv:
        BASELINE.write_text("# added-lines path: Nuvio One files we edit. Regenerate with --update.\n" +
                            "".join(f"{n} {p}\n" for p, n in sorted(current.items())))
        print(f"Baseline: {len(current)} files.")
        return 0
    baseline = {}
    for line in BASELINE.read_text().splitlines():
        if line and not line.startswith("#"):
            n, p = line.split(" ", 1)
            baseline[p] = int(n)
    errors = []
    for path, added in sorted(current.items()):
        if path not in baseline:
            errors.append(f"new edit to a Nuvio One file: {path} (+{added}). Move the code to our own file, "
                          "or record the hook in LAUNCHER_TOUCHPOINTS.md and run --update.")
        elif added > max(baseline[path], LIMIT):
            errors.append(f"{path} grew from +{baseline[path]} to +{added} lines. Move code out to our own file.")
    shrunk = [p for p in baseline if current.get(p, 0) < baseline[p]]
    for e in errors:
        print(f"::error::{e}")
    if shrunk:
        print(f"{len(shrunk)} edits shrank or went away: run --update to lock that in.")
    print(f"{len(current)} Nuvio One files edited; {len(errors)} problems.")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
