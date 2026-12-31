"""Stream Gradle output and report cache usage in the GitHub job summary."""

import os
import re
import subprocess
import sys


def write_summary(path, totals):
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
        for name, key in (("Gradle tasks", "GRADLE_TASKS_HIT"),
                          ("Native sources", "NATIVE_SOURCES_HIT"),
                          ("Native build", "NATIVE_BUILD_HIT")):
            if key in os.environ:
                status = {"true": "exact", "false": "fallback"}.get(os.environ[key], "miss")
                caches.append(f"{name} **{status}**")
        if caches:
            print("GitHub cache · " + " · ".join(caches) + "\n", file=out)


def run_gradle(command, on_line=None):
    totals = None
    process = subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    for raw in process.stdout:
        sys.stdout.buffer.write(raw)
        sys.stdout.buffer.flush()
        if b" actionable task" in raw:
            totals = re.match(r"^(\d+) actionable tasks?: (.*)", raw.decode(errors="replace")) or totals
        if on_line:
            on_line(raw)
    result = process.wait()
    if path := os.getenv("GITHUB_STEP_SUMMARY"):
        try:
            write_summary(path, totals)
        except OSError as error:
            print(f"::warning::Could not report Gradle task counts ({error})")
    return result


if __name__ == "__main__":
    sys.exit(run_gradle(sys.argv[1:]))
