"""Stream Gradle output and report cache usage in the GitHub job summary."""

import os
import re
import subprocess
import sys
import tempfile
from collections import Counter
from html import escape
from pathlib import Path


def ninja_report(log):
    lines = log.read_text(errors="replace").splitlines()
    objects = sum("Building " in line and " object " in line for line in lines)
    if "ninja: no work to do." in lines:
        return f"{log.stem} · no work to do"
    if not lines or lines[-1].startswith("Ninja dry run"):
        return f"{log.stem} · " + "\n".join(lines[-3:] or ["no Ninja output"])

    inputs = Counter()
    other = []
    for line in lines:
        if not line.startswith("ninja explain: ") or line.endswith(" is dirty") or "phony edge" in line:
            continue
        reason = line.removeprefix("ninja explain: ")
        if " older than most recent input " in reason:
            path = reason.split(" older than most recent input ", 1)[1].rsplit(" (", 1)[0]
            inputs[path] += 1
        elif len(other) < 3:
            other.append(reason)

    result = [f"{log.stem} · {objects} object file{'s' if objects != 1 else ''} scheduled for compilation"]
    ndk = sum(count for path, count in inputs.items() if "/ndk/" in path)
    if ndk:
        result.append(f"  {ndk} × newer NDK inputs")
    for path, count in inputs.most_common(3):
        result.append(f"  {count} × newer input {path.removeprefix(os.getcwd() + '/')}")
    result.extend(f"  {reason}" for reason in other)
    return "\n".join(result)


def write_summary(path, totals, timings, ninja_logs=None):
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
                          ("NDK", "NDK_HIT"),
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

        if ninja_logs:
            reports = [ninja_report(log) for log in sorted(ninja_logs.glob("*.log"))]
            if reports:
                print("<details><summary>Ninja rebuild reasons</summary>\n", file=out)
                print("<pre>" + escape("\n\n".join(reports)) + "</pre>\n\n</details>\n", file=out)


def run_gradle(command, on_line=None):
    totals = None
    timings = []
    path = os.getenv("GITHUB_STEP_SUMMARY")
    ninja_logs = None
    env = os.environ.copy()
    if path and "-Porion.CIBuild=true" in command:
        script = Path(__file__).with_name("ci_task_times.init.gradle")
        command = [*command, "--init-script", str(script)]
        if os.getenv("NATIVE_BUILD_HIT") in ("true", "false"):
            try:
                Path("build/reports").mkdir(parents=True, exist_ok=True)
                ninja_logs = Path(tempfile.mkdtemp(prefix="ninja-", dir="build/reports")).resolve()
                env["ORION_NINJA_LOGS"] = str(ninja_logs)
            except OSError as error:
                print(f"::warning::Could not set up Ninja diagnostics ({error})")
    process = subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, env=env)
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
            write_summary(path, totals, timings, ninja_logs)
        except OSError as error:
            print(f"::warning::Could not report Gradle tasks ({error})")
    return result


if __name__ == "__main__":
    sys.exit(run_gradle(sys.argv[1:]))
