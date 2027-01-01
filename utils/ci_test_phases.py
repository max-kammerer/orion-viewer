"""Time the emulator action from boot through instrumentation and cleanup."""

import json
import os
import sys
import time
from pathlib import Path


PHASES = {
    "emulator": "SDK and emulator setup",
    "books": "Upload test books",
    "prepare": "Install APKs and prepare tests",
    "tests": "Run instrumentation tests",
    "cleanup": "Collect results and stop emulator",
}


def timeline():
    return Path(os.environ["RUNNER_TEMP"]) / "orion-test-phases"


def mark(phase):
    if not os.getenv("RUNNER_TEMP"):
        return
    # The surrounding workflow steps and the emulator script run in separate processes.
    try:
        with timeline().open("w" if phase == "emulator" else "a") as out:
            print(time.time_ns() // 1_000_000, phase, file=out)
    except OSError as error:
        print(f"::warning::Could not record {phase} time ({error})", flush=True)


def duration(seconds):
    if seconds is None:
        return "—"
    if seconds < 1:
        return "<1s"
    minutes, seconds = divmod(round(seconds), 60)
    return f"{minutes}m {seconds:02d}s" if minutes else f"{seconds}s"


def summarize(api, outcome):
    mark("end")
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
    print("| API | Result | SDK + boot | Books | Install + setup | Tests | Cleanup | Total |")
    print("| ---: | --- | ---: | ---: | ---: | ---: | ---: | ---: |")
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
