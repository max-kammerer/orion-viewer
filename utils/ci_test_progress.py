"""Publish Android test progress without changing Gradle's output or exit status."""

import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor
from http.client import HTTPException
from pathlib import Path
from urllib.request import Request, urlopen


START = re.compile(r"Starting (\d+) tests? on ")
PROGRESS = re.compile(r"Tests (\d+)/(\d+) completed\. \((\d+) skipped\) \((\d+) failed\)")


def progress_line(line):
    match = PROGRESS.search(line)
    if match:
        return tuple(map(int, match.groups()))
    match = START.search(line)
    if match:
        return 0, int(match[1]), 0, 0


def describe(done, total, skipped, failed):
    percent = 100 * done // total if total else 0
    blocks = percent // 10
    bar = "█" * blocks + "░" * (10 - blocks)
    return f"{bar} {percent}% · {done}/{total} · {failed} failed · {skipped} skipped"


class Check:
    def __init__(self, token):
        self.token = token
        self.name = f"Android tests · API {os.environ['EMULATOR_API']}"
        repo = os.environ["GITHUB_REPOSITORY"]
        self.url = f"{os.environ['GITHUB_API_URL']}/repos/{repo}/check-runs"
        self.run_url = f"{os.environ['GITHUB_SERVER_URL']}/{repo}/actions/runs/{os.environ['GITHUB_RUN_ID']}"
        self.id_file = Path(os.environ["RUNNER_TEMP"]) / "android-test-check-id"

    def send(self, message, check_id=None, **fields):
        payload = {
            "name": self.name if "conclusion" in fields else f"{self.name} · {message}",
            "output": {"title": message, "summary": f"[View workflow run]({self.run_url})"},
            **fields,
        }
        request = Request(
            self.url if not check_id else f"{self.url}/{check_id}",
            method="PATCH" if check_id else "POST",
            data=json.dumps(payload).encode(),
            headers={"Authorization": f"Bearer {self.token}", "Content-Type": "application/json"},
        )
        try:
            with urlopen(request, timeout=5) as response:
                return json.load(response)["id"]
        except (OSError, HTTPException, ValueError, KeyError, TypeError) as error:
            print(f"::warning::Could not publish test progress ({error})", flush=True)

    def run(self, command):
        check_id = self.send("Preparing tests", head_sha=os.environ["CHECKS_SHA"], status="in_progress")
        if not check_id:
            os.execvp(command[0], command)
        try:
            self.id_file.write_text(str(check_id))
        except OSError:
            self.send("Progress tracking unavailable", check_id, conclusion="neutral")
            os.execvp(command[0], command)

        # A slow request must not block Gradle or the live log.
        with ThreadPoolExecutor(max_workers=1) as pool:
            pending = None
            last_update = -30
            last_done = None
            process = subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
            for raw in process.stdout:
                sys.stdout.buffer.write(raw)
                sys.stdout.buffer.flush()
                if time.monotonic() - last_update < 30:
                    continue
                counts = progress_line(raw.decode(errors="replace"))
                if not counts or (pending and not pending.done()):
                    continue
                done, total, _, _ = counts
                # All ten API jobs share GitHub's write quota. Cap each at ~34 updates.
                if last_done is not None and (done - last_done) * 100 < 3 * total:
                    continue
                pending = pool.submit(self.send, describe(*counts), check_id)
                last_update = time.monotonic()
                last_done = done
            return process.wait()

    def finish(self, result):
        if not self.id_file.exists():
            return
        # The last periodic progress line often precedes the final test.
        cases = []
        for path in Path(os.environ["TEST_RESULTS"]).glob("TEST-*.xml"):
            try:
                cases.extend(ET.parse(path).iter("testcase"))
            except (OSError, ET.ParseError):
                continue
        message = result.capitalize()
        if cases:
            failed = sum(t.find("failure") is not None or t.find("error") is not None for t in cases)
            skipped = sum(t.find("skipped") is not None for t in cases)
            message += f" · {len(cases)} tests · {failed} failed · {skipped} skipped"
        self.send(message, int(self.id_file.read_text()), conclusion=result)


if __name__ == "__main__":
    # Never pass the Checks token to Gradle or the test process.
    token = os.environ.pop("CHECKS_TOKEN", "")
    if sys.argv[1] == "finish":
        if token:
            Check(token).finish(os.environ["RESULT"])
    elif not token:
        os.execvp(sys.argv[1], sys.argv[1:])
    else:
        sys.exit(Check(token).run(sys.argv[1:]))
