"""Publish Android test progress without changing Gradle's output or exit status."""

import json
import os
import re
import sys
import time
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor
from http.client import HTTPException
from pathlib import Path
from urllib.request import Request, urlopen

from ci_gradle import run_gradle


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
        self.state_file = Path(os.environ["RUNNER_TEMP"]) / "android-test-check.json"

    def request(self, method, check_id=None, **fields):
        request = Request(
            f"{self.url}/{check_id}" if check_id else self.url,
            method=method,
            data=json.dumps(fields).encode() if fields else None,
            headers={"Authorization": f"Bearer {self.token}", "Content-Type": "application/json"},
        )
        try:
            with urlopen(request, timeout=5) as response:
                data = json.load(response)
                return data if isinstance(data, dict) else {}
        except (OSError, HTTPException, ValueError) as error:
            print(f"::warning::Could not publish test progress ({error})", flush=True)
            return {}

    def send(self, message, check_id=None, **fields):
        payload = {
            "name": self.name if "conclusion" in fields else f"{self.name} · {message}",
            "output": {"title": message, "summary": f"[View workflow run]({self.run_url})"},
            **fields,
        }
        return self.request("PATCH" if check_id else "POST", check_id, **payload)

    def run(self, command):
        check_id = os.getenv("PROGRESS_JOB_ID")
        job_name = None
        if check_id:
            # GitHub owns the job's status, conclusion and output. Only rename it.
            job_name = self.request("GET", check_id).get("name")
            if not job_name:
                return run_gradle(command)
        else:
            check = self.send("Preparing tests", head_sha=os.environ["CHECKS_SHA"], status="in_progress")
            check_id = check.get("id")
            if not check_id:
                return run_gradle(command)
        try:
            self.state_file.write_text(json.dumps({"id": check_id, "job_name": job_name}))
        except OSError:
            if not job_name:
                self.send("Progress tracking unavailable", check_id, conclusion="neutral")
            return run_gradle(command)

        # A slow request must not block Gradle or the live log.
        with ThreadPoolExecutor(max_workers=1) as pool:
            pending = None
            last_update = -30
            last_done = None

            def report(raw):
                nonlocal pending, last_update, last_done
                if time.monotonic() - last_update < 30:
                    return
                counts = progress_line(raw.decode(errors="replace"))
                if not counts or (pending and not pending.done()):
                    return
                if job_name and pending and not pending.result():
                    # Stop updating after a rejected rename. Finish still restores the original name.
                    return
                done, total, _, _ = counts
                # All ten API jobs share GitHub's write quota. Cap each at ~34 updates.
                if last_done is not None and (done - last_done) * 100 < 3 * total:
                    return
                message = describe(*counts)
                if job_name:
                    pending = pool.submit(self.request, "PATCH", check_id, name=f"{job_name} · {message}")
                else:
                    pending = pool.submit(self.send, message, check_id)
                last_update = time.monotonic()
                last_done = done

            return run_gradle(command, report)

    def finish(self, result):
        if not self.state_file.exists():
            return
        state = json.loads(self.state_file.read_text())
        if state["job_name"]:
            self.request("PATCH", state["id"], name=state["job_name"])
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
        self.send(message, state["id"], conclusion=result)


if __name__ == "__main__":
    # Never pass the Checks token to Gradle or the test process.
    token = os.environ.pop("CHECKS_TOKEN", "")
    if sys.argv[1] == "finish":
        if token:
            Check(token).finish(os.environ["RESULT"])
    elif not token:
        sys.exit(run_gradle(sys.argv[1:]))
    else:
        sys.exit(Check(token).run(sys.argv[1:]))
