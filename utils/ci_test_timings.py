"""Summarize connected Android test durations from Gradle's JUnit XML reports."""

import math
import sys
import xml.etree.ElementTree as ET
from collections import defaultdict
from html import escape
from pathlib import Path


def read_tests(directory):
    for path in sorted(directory.glob("TEST-*.xml")):
        try:
            report = ET.parse(path)
        except (ET.ParseError, OSError) as error:
            print(f"Skipping {path}: {error}", file=sys.stderr)
            continue
        for case in report.iter("testcase"):
            if case.find("skipped") is not None:
                continue
            try:
                seconds = float(case.get("time", ""))
            except ValueError:
                continue
            if not math.isfinite(seconds) or seconds < 0:
                continue
            cls = case.get("classname", "?").removeprefix("universe.constellation.orion.viewer.test.")
            yield seconds, cls, case.get("name", "?")


def table(title, headers, rows):
    print(f"<details><summary>{title}</summary>")
    print("<table><tr>" + "".join(f"<th>{h}</th>" for h in headers) + "</tr>")
    for row in rows:
        print("<tr>" + "".join(f"<td>{escape(cell)}</td>" for cell in row) + "</tr>")
    print("</table></details>\n")


def summarize(api, directory):
    tests = sorted(read_tests(directory), key=lambda test: -test[0])
    if not tests:
        print("No test timings available.", file=sys.stderr)
        return

    classes = defaultdict(list)
    for seconds, cls, _ in tests:
        classes[cls].append(seconds)

    print(f"### Test timings · API {escape(api)}\n")
    print(f"Sum of recorded test durations: **{sum(t[0] for t in tests):.2f} s**\n")
    slowest = tests[:20]
    table(
        f"Slowest tests ({len(slowest)})",
        ["Seconds", "Class", "Test"],
        [(f"{seconds:.3f}", cls, name) for seconds, cls, name in slowest],
    )
    totals = [(sum(times), len(times), cls) for cls, times in classes.items()]
    totals.sort(reverse=True)
    table(
        "Time by class",
        ["Total (s)", "Tests", "Mean (s)", "Class"],
        [(f"{total:.3f}", str(count), f"{total / count:.3f}", cls) for total, count, cls in totals],
    )


if __name__ == "__main__":
    summarize(sys.argv[1], Path(sys.argv[2]))
