"""Install a prebuilt pair of APKs and turn AndroidJUnitRunner status bundles into JUnit XML."""

import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

from ci_test_phases import PHASES, mark


RUNNER = "universe.constellation.orion.viewer.test/.framework.Runner"
BOOKS = "/sdcard/Download/orion"
FAILURES = Path("orion-viewer/build/failures")


def events(lines):
    # am instrument -w -r prints multi-line values (notably stack) until the next field.
    fields = {}
    key = None
    for raw in lines:
        line = re.sub(r"[\x00-\x08\x0b\x0c\x0e-\x1f]", "", raw.rstrip("\r\n"))
        if line.startswith(("INSTRUMENTATION_STATUS: ", "INSTRUMENTATION_RESULT: ")):
            key, _, value = line.split(": ", 1)[1].partition("=")
            fields[key] = value
        elif line.startswith("INSTRUMENTATION_STATUS_CODE: "):
            yield int(line.split(": ")[1]), fields
            fields = {}
            key = None
        elif line.startswith("INSTRUMENTATION_CODE: "):
            if line != "INSTRUMENTATION_CODE: -1":
                raise RuntimeError(fields.get("shortMsg") or fields.get("Error") or line)
            return
        elif key == "stack":
            fields[key] += "\n" + line
    raise RuntimeError("Instrumentation ended without a final status")


def collect(lines, suite, report):
    total = failed = skipped = 0
    start = None
    for code, fields in events(lines):
        if not total and "numtests" in fields:
            total = int(fields["numtests"])
            if report:
                report(0, total, 0, 0)
        if code == 1:
            start = time.monotonic()
            continue
        if code not in (0, -1, -2, -3, -4):
            continue  # Other status bundles such as runner diagnostics.
        if not fields.get("class") or not fields.get("test"):
            raise RuntimeError(fields.get("Error") or "Missing test identity")
        elapsed = time.monotonic() - start if start is not None else 0
        start = None
        case = ET.SubElement(suite, "testcase", classname=fields["class"], name=fields["test"],
                             time=f"{elapsed:.3f}")
        if code in (-3, -4):  # Ignored or assumption failed.
            ET.SubElement(case, "skipped")
            skipped += 1
        elif code in (-1, -2):
            trace = fields.get("stack") or fields.get("stream") or "Test failed"
            ET.SubElement(case, "failure", message=trace.strip().partition("\n")[0]).text = trace
            failed += 1
            print(f"Failed: {fields['class']}.{fields['test']}\n{trace}", flush=True)
        if report:
            report(len(suite), total, skipped, failed)
        if len(suite) % 10 == 0 or len(suite) == total:
            print(f"Tests {len(suite)}/{total} completed. ({skipped} skipped) ({failed} failed)", flush=True)
    if not total or len(suite) != total:
        raise RuntimeError(f"Incomplete instrumentation run: {len(suite)} of {total} tests")


def record_output(lines):
    # Keep the original status bundles with logcat if the runner stops mid-suite.
    with (FAILURES / "instrumentation.txt").open("w", encoding="utf-8") as log:
        for line in lines:
            log.write(line)
            yield line


def instrument(args, report):
    suite = ET.Element("testsuite", name=f"Instrumentation tests, API {os.environ['EMULATOR_API']}")
    command = ["timeout", "50m", "adb", "shell", "am", "instrument", "-w", "-r", *args, RUNNER]
    try:
        with subprocess.Popen(command, stdout=subprocess.PIPE, text=True, errors="replace") as process:
            collect(record_output(process.stdout), suite, report)
        if process.returncode:
            raise RuntimeError(f"adb exited with code {process.returncode}")
    except (OSError, RuntimeError, ValueError) as error:
        print(f"Instrumentation failed: {error}", flush=True)
        case = ET.SubElement(suite, "testcase", classname="AndroidJUnitRunner", name="instrumentation", time="0")
        ET.SubElement(case, "error", message=str(error)).text = str(error)

    suite.set("tests", str(len(suite)))
    suite.set("time", f"{sum(float(c.get('time')) for c in suite):.3f}")
    for tag in ("failure", "error", "skipped"):
        suite.set(tag if tag == "skipped" else tag + "s", str(len(suite.findall(f"testcase/{tag}"))))
    directory = Path(os.environ["TEST_RESULTS"])
    directory.mkdir(parents=True, exist_ok=True)
    ET.ElementTree(suite).write(directory / "TEST-instrumentation.xml", encoding="utf-8", xml_declaration=True)
    return 1 if suite.get("failures") != "0" or suite.get("errors") != "0" else 0


def install(apk):
    # Some old Android versions report INSTALL_FAILED with a zero process exit code.
    result = subprocess.run(["adb", "install", "-r", "-t", apk], capture_output=True, text=True, timeout=180)
    if result.returncode or "Success" not in result.stdout.splitlines():
        raise RuntimeError(f"Could not install {apk}: {result.stdout} {result.stderr}")


def find_apk(pattern):
    matches = list(Path("build/test-apks").glob(pattern))
    if len(matches) != 1:
        raise RuntimeError(f"Expected one APK matching {pattern}, found {len(matches)}")
    return matches[0]


def run_tests(args, report=None):
    abi = os.environ["EMULATOR_ABI"]
    app = find_apk(f"debug/*-{abi}-debug.apk")
    tests = find_apk("androidTest/debug/*-androidTest.apk")
    result = 1
    FAILURES.mkdir(parents=True, exist_ok=True)
    with (FAILURES / "logcat.txt").open("wb") as log:
        logcat = subprocess.Popen(["adb", "logcat"], stdout=log, stderr=subprocess.STDOUT)
        try:
            mark("books")
            print(f"::group::{PHASES['books']}", flush=True)
            subprocess.run(["adb", "push", "--sync", "orion-viewer/src/androidTest/assets/.", BOOKS],
                           check=True, timeout=120)
            mark("prepare")
            print(f"::endgroup::\n::group::{PHASES['prepare']}", flush=True)
            install(app)
            install(tests)
            mark("tests")
            print(f"::endgroup::\n::group::{PHASES['tests']}", flush=True)
            result = instrument(args, report)
            return result
        finally:
            mark("cleanup")
            print("::endgroup::", flush=True)
            logcat.terminate()
            logcat.wait()
            if result:
                # Failures before the first activity starts have no screenshot directory.
                screenshots = f"{BOOKS}/failures"
                subprocess.run(["adb", "shell", "mkdir", "-p", screenshots], timeout=15)
                subprocess.run(["adb", "pull", f"{screenshots}/.", FAILURES], timeout=60)
