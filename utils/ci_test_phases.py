"""Time the emulator action and its single Gradle invocation on the same runner."""

import json
import os
import re
import sys
import time
from pathlib import Path

from ci_gradle import run_gradle


START = re.compile(r"Starting (\d+) tests? on ")
FINISH = re.compile(r"Finished \d+ tests? on ")
PHASES = {
    "emulator": "SDK and emulator setup",
    "build": "Gradle setup and build",
    "books": "Upload test books",
    "prepare": "Install APKs and prepare tests",
    "tests": "Run instrumentation tests",
    "cleanup": "Collect results and stop emulator",
}


def timeline():
    return Path(os.environ["RUNNER_TEMP"]) / "orion-test-phases"


def mark(phase):
    # The surrounding workflow steps and the emulator script run in separate processes.
    try:
        with timeline().open("w" if phase == "emulator" else "a") as out:
            print(time.time_ns() // 1_000_000, phase, file=out)
    except OSError as error:
        print(f"::warning::Could not record {phase} time ({error})", flush=True)


def run_tests(command, report=None):
    if not os.getenv("RUNNER_TEMP") or not timeline().exists():
        return run_gradle(command, report)

    current = None

    def switch(phase, title=None):
        nonlocal current
        if phase == current:
            return
        if current:
            print("::endgroup::", flush=True)
        mark(phase)
        current = phase
        print(f"::group::{title or PHASES[phase]}", flush=True)

    def on_line(raw):
        line = raw.decode(errors="replace").strip()
        if line == "Uploading Android test books":
            switch("books")
        elif line == "Preparing Android instrumentation":
            switch("prepare")
        elif match := START.match(line):
            switch("tests", f"Run {match[1]} instrumentation tests")
        elif FINISH.match(line):
            switch("cleanup", "Collect results and finish Gradle")
        if report:
            report(raw)

    switch("build")
    try:
        return run_gradle(command, on_line)
    finally:
        print("::endgroup::", flush=True)
        # A failed build or a disconnected emulator may never print "Finished".
        if current != "cleanup":
            mark("cleanup")


def duration(seconds):
    if seconds is None:
        return "—"
    if seconds < 1:
        return "<1s"
    minutes, seconds = divmod(round(seconds), 60)
    return f"{minutes}m {seconds:02d}s" if minutes else f"{seconds}s"


def summarize(api, outcome):
    mark("end")
    # Prefer the timestamps Gradle recorded at source. The console events also
    # cover test runners whose output bypasses Gradle's task logging listener.
    starts = {}
    for line in timeline().read_text().splitlines():
        timestamp, phase = line.split()
        starts.setdefault(phase, int(timestamp))
    events = list(starts.items())
    times = {phase: (end - start) / 1000
             for (phase, start), (_, end) in zip(events, events[1:])}
    total = sum(times.values())
    print(f"<details><summary>Run tests · API {api} · {duration(total)} · {outcome}</summary>\n")
    print("| Phase | Elapsed | Share |\n| --- | ---: | ---: |")
    for phase, label in PHASES.items():
        seconds = times.get(phase)
        share = f"{seconds / total:.1%}" if seconds is not None and total else "—"
        print(f"| {label} | {duration(seconds)} | {share} |")
    print(f"| **Total** | **{duration(total)}** | |\n\n</details>\n")
    with open(os.environ["GITHUB_OUTPUT"], "a") as out:
        print(f"api{api}=" + json.dumps(dict(times, total=total, outcome=outcome)), file=out)


def compare(matrix, outputs):
    print("### Android test phases\n")
    print("| API | Result | SDK + boot | Build | Books | Install + setup | Tests | Cleanup | Total |")
    print("| ---: | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |")
    for target in matrix["include"]:
        api = target["api"]
        row = json.loads(outputs.get(f"api{api}") or "{}")
        cells = [duration(row.get(key)) for key in (*PHASES, "total")]
        print(f"| {api} | {row.get('outcome', '—')} | " + " | ".join(cells) + " |")
    print("\nElapsed time per emulator action, including SDK setup and shutdown. "
          "A dash means no measurement.")


if __name__ == "__main__":
    if sys.argv[1] == "start":
        mark("emulator")
    elif sys.argv[1] == "summary":
        summarize(os.environ["EMULATOR_API"], os.environ["RESULT"])
    elif sys.argv[1] == "compare":
        compare(json.loads(os.environ["MATRIX"]), json.loads(os.environ["TIMINGS"]))
