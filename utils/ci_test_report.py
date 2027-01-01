"""Render Android JUnit XML for the final update of a GitHub check."""

import re
import subprocess
import xml.etree.ElementTree as ET
from html import escape
from urllib.parse import quote


FRAME = re.compile(r"\bat ([\w.$]+)\(([^():/]+\.(?:kt|java)):(\d{1,9})\)")


def sources():
    try:
        paths = subprocess.check_output(["git", "ls-files", "-z", "--", "*.kt", "*.java"])
    except (OSError, subprocess.CalledProcessError):
        return []
    return paths.decode(errors="replace").split("\0")


def location(trace, paths):
    # Skip framework frames. The file name can differ from the JVM class (e.g. FooKt).
    for method, filename, line in FRAME.findall(trace):
        package = method.rsplit(".", 2)[0].replace(".", "/")
        suffix = f"/{package}/{filename}"
        matches = [path for path in paths if path.endswith(suffix)]
        if len(matches) == 1 and int(line) > 0:
            return matches[0], int(line)


def read_results(directory):
    total = skipped = unreadable = 0
    failures = []
    for path in sorted(directory.glob("TEST-*.xml")):
        try:
            report = ET.parse(path)
        except (OSError, ET.ParseError):
            unreadable += 1
            continue
        for case in report.iter("testcase"):
            total += 1
            error = case.find("failure")
            if error is None:
                error = case.find("error")
            if error is not None:
                trace = (error.text or "").strip() or error.get("message") or error.get("type") or "Test failed"
                failures.append((case.get("classname", "?"), case.get("name", "?"), trace))
            elif case.find("skipped") is not None:
                skipped += 1
    return total, skipped, failures, unreadable


def test_report(directory, result, source_url, *, token=""):
    total, skipped, failures, unreadable = read_results(directory)
    if result == "success" and (failures or unreadable or not total):
        result = "failure"
    title = result.capitalize()
    summary = []
    if total:
        title += f" · {total} tests · {len(failures)} failed · {skipped} skipped"
        summary.append(f"**{total - len(failures) - skipped} passed** · **{len(failures)} failed** · {skipped} skipped")
    if unreadable:
        summary.append(f"Could not read {unreadable} JUnit report(s). Counts may be incomplete.")
    if result == "cancelled":
        summary.append("Run cancelled. Results may be incomplete.")
    elif not total:
        summary.append("No test results were recorded. Check the emulator and instrumentation logs.")
    elif result == "failure" and not failures and not unreadable:
        summary.append("The test step failed outside the reported test cases. Check the workflow log.")

    paths = sources() if failures else []
    annotations = []
    details = []
    # Leave room for headings and keep each details block intact under the Checks API text limit.
    remaining = 60000
    for cls, name, trace in failures:
        # Checks API payloads bypass the Actions log masker. Redact before truncating.
        if token:
            cls, name, trace = (value.replace(token, "***") for value in (cls, name, trace))
        label = f"{cls.rsplit('.', 1)[-1]}.{name}"[:240]
        message = trace.splitlines()[0][:500]
        link = ""
        frame = location(trace, paths)
        if frame:
            path, line = frame
            link = f" [{path.split('/')[-1]}:{line}]({source_url}/{quote(path)}#L{line})"
            # GitHub accepts at most 50 annotations in one check update.
            if len(annotations) < 50:
                annotations.append({
                    "path": path, "start_line": line, "end_line": line, "annotation_level": "failure",
                    "title": label, "message": message, "raw_details": trace[:8000],
                })
        stack = trace[:4000] + ("\n…" if len(trace) > 4000 else "")
        block = (f"**❌ <code>{escape(label)}</code>**{link}\n\n"
                 f"<code>{escape(message)}</code>\n\n"
                 f"<details><summary>Stack trace</summary>\n\n<pre>{escape(stack)}</pre>\n\n</details>\n\n")
        size = len(block.encode("utf-8"))
        if size <= remaining:
            details.append(block)
            remaining -= size
    if len(details) < len(failures):
        summary.append(f"Showing {len(details)} of {len(failures)} failures. See the workflow log for the rest.")
    output = {"title": title, "summary": "\n\n".join(summary)}
    if details:
        output["text"] = "".join(details)
    if annotations:
        output["annotations"] = annotations
    return result, output
