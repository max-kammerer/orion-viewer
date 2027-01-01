"""Publish live instrumentation counts and finalize the same GitHub check."""

import json
import os
import sys
import time
from concurrent.futures import ThreadPoolExecutor
from http.client import HTTPException
from pathlib import Path
from urllib.request import Request, urlopen

from ci_instrumentation import run_tests
from ci_test_report import test_report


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
        self.repo_url = f"{os.environ['GITHUB_SERVER_URL']}/{repo}"
        self.run_url = f"{self.repo_url}/actions/runs/{os.environ['GITHUB_RUN_ID']}"
        self.id_file = Path(os.environ["RUNNER_TEMP"]) / "android-test-check-id"

    def send(self, title, check_id=None, summary="", text=None, annotations=None, **fields):
        output = {"title": title, "summary": f"{summary}\n\n[View workflow run]({self.run_url})".lstrip()}
        if text:
            output["text"] = text
        if annotations:
            output["annotations"] = annotations
        payload = {
            "name": self.name if "conclusion" in fields else f"{self.name} · {title}",
            "output": output,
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

    def run(self, args):
        check_id = self.send("Preparing tests", head_sha=os.environ["CHECKS_SHA"], status="in_progress")
        if not check_id:
            return run_tests(args)
        try:
            self.id_file.write_text(str(check_id))
        except OSError:
            self.send("Progress tracking unavailable", check_id, conclusion="neutral")
            return run_tests(args)

        # Keep network requests off the instrumentation stream.
        with ThreadPoolExecutor(max_workers=1) as pool:
            pending = None
            last_update = -30
            last_done = None

            def report(done, total, skipped, failed):
                nonlocal pending, last_update, last_done
                if time.monotonic() - last_update < 30:
                    return
                if pending and not pending.done():
                    return
                # All ten API jobs share GitHub's write quota. Cap each at ~34 updates.
                if last_done is not None and (done - last_done) * 100 < 3 * total:
                    return
                pending = pool.submit(self.send, describe(done, total, skipped, failed), check_id)
                last_update = time.monotonic()
                last_done = done

            return run_tests(args, report)

    def finish(self, result):
        if not self.id_file.exists():
            return
        check_id = int(self.id_file.read_text())
        source_url = f"{self.repo_url}/blob/{os.environ['CHECKS_SHA']}"
        result, output = test_report(Path(os.environ["TEST_RESULTS"]), result, source_url, token=self.token)
        if not self.send(check_id=check_id, conclusion=result, **output) and "annotations" in output:
            # A rejected annotation must not leave the progress check running.
            del output["annotations"]
            self.send(check_id=check_id, conclusion=result, **output)


if __name__ == "__main__":
    # Do not pass the Checks token to adb.
    token = os.environ.pop("CHECKS_TOKEN", "")
    if sys.argv[1] == "finish":
        if token:
            Check(token).finish(os.environ["RESULT"])
    elif not token:
        sys.exit(run_tests(sys.argv[2:]))
    else:
        sys.exit(Check(token).run(sys.argv[2:]))
