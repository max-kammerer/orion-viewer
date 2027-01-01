"""Stream Gradle output and report cache usage in the GitHub job summary."""

import os
import re
import subprocess
import sys
from pathlib import Path


def write_summary(path, totals, timings):
    api = os.getenv("EMULATOR_API")
    label = f"API {api}" if api else "Generate APKs"
    with open(path, "a", encoding="utf-8") as out:
        print(f"### Gradle · {label}\n", file=out)
        if totals:
            total, details = totals.groups()
            counts = {name: n for n, name in re.findall(r"(\d+) (executed|from cache|up-to-date)", details)}
            print("| Actionable | Executed | FROM-CACHE | UP-TO-DATE |", file=out)
            print("| ---: | ---: | ---: | ---: |", file=out)
            print(f"| {total} | {counts.get('executed', 0)} | {counts.get('from cache', 0)} | "
                  f"{counts.get('up-to-date', 0)} |\n", file=out)
        else:
            print("No Gradle task counts available.\n", file=out)

        # actions/cache reports false for a prefix match and an empty value for a miss.
        caches = []
        for name, key in (("Gradle dependencies", "GRADLE_DEPS_HIT"),
                          ("Gradle tasks", "GRADLE_TASKS_HIT"),
                          ("Native sources", "NATIVE_SOURCES_HIT"),
                          ("Native build", "NATIVE_BUILD_HIT")):
            if key in os.environ:
                status = {"true": "exact", "false": "fallback"}.get(os.environ[key], "miss")
                caches.append(f"{name} **{status}**")
        if caches:
            print("GitHub cache · " + " · ".join(caches) + "\n", file=out)

        if timings:
            print("<details><summary>Slowest Gradle tasks</summary>\n", file=out)
            print("| Task | Duration | Outcome |", file=out)
            print("| --- | ---: | --- |", file=out)
            for ms, outcome, name in timings:
                print(f"| `{name}` | {int(ms) / 1000:.2f} s | {outcome} |", file=out)
            print("\nTask durations can overlap.\n\n</details>\n", file=out)


def run_gradle(command, on_line=None):
    totals = None
    timings = []
    path = os.getenv("GITHUB_STEP_SUMMARY")
    if path and "-Porion.CIBuild=true" in command:
        script = Path(__file__).with_name("ci_task_times.init.gradle")
        command = [*command, "--init-script", str(script)]
    process = subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    for raw in process.stdout:
        if on_line:
            on_line(raw)
        sys.stdout.buffer.write(raw)
        sys.stdout.buffer.flush()
        if b" actionable task" in raw:
            totals = re.match(r"^(\d+) actionable tasks?: (.*)", raw.decode(errors="replace")) or totals
        elif raw.startswith(b"Orion task time: "):
            if match := re.fullmatch(r"Orion task time: (\d+) ms (\S+) (:.+)", raw.decode(errors="replace").strip()):
                timings.append(match.groups())
    result = process.wait()
    if path:
        try:
            write_summary(path, totals, timings)
        except OSError as error:
            print(f"::warning::Could not report Gradle tasks ({error})")
    return result


if __name__ == "__main__":
    sys.exit(run_gradle(sys.argv[1:]))
