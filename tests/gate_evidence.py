"""Keep each run's evidence in a directory of its own, with no secret in it."""

from datetime import datetime, timezone
import json
from pathlib import Path
import secrets

RESULT = "result.json"
REDACTED = "[redacted]"


def timestamp():
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def new_run_directory(runs, case):
    """A directory no earlier run has, named for the moment and the case."""
    runs = Path(runs)
    runs.mkdir(parents=True, exist_ok=True)
    stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    directory = runs / f"{stamp}-{case}-{secrets.token_hex(3)}"
    directory.mkdir()
    return directory


def scrub(text, hidden):
    """The text with every secret replaced."""
    for secret in hidden:
        if secret:
            text = text.replace(secret, REDACTED)
    return text


def write_result(directory, result, hidden):
    """Write the result file once. An existing one is never replaced."""
    text = scrub(json.dumps(result, indent=2, sort_keys=True), hidden)
    path = Path(directory) / RESULT
    with path.open("x", encoding="utf-8") as output:
        output.write(text + "\n")
    return path
