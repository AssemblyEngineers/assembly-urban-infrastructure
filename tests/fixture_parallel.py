"""Run checks that share nothing side by side, and report every one that fails."""

from concurrent.futures import ProcessPoolExecutor
import contextlib
import functools
import io
import json
import multiprocessing
import os
from pathlib import Path
import sys
import time
import traceback

from fixture_publication import private_site


def on_private_site(check):
    """The check of `(ae, site)` as one of `(runtime, target)`, on a copy of the site of its own."""
    return functools.partial(_on_private_site, check)


def _on_private_site(check, runtime, target):
    with private_site(target) as site:
        check(runtime / "ae", site)


def name_of(check):
    """The function's name, with the case it was given when one function checks several."""
    if not isinstance(check, functools.partial):
        return check.__name__
    if check.func is _on_private_site:
        return name_of(check.args[0])
    cases = [argument for argument in check.args if isinstance(argument, str)]
    return name_of(check.func) + "".join(f" [{case}]" for case in cases)


def worker_count():
    """What the caller allows in AE_PLAN_WORKERS, or one for each processor, up to 8."""
    allowed = os.environ.get("AE_PLAN_WORKERS")
    return max(1, int(allowed)) if allowed else min(8, os.cpu_count() or 1)


def part_of(checks, part):
    """Every check without a part, or for "2/3" the second of three parts that take about as long.
    The parts from 1/n to n/n hold every check once between them.

    The longest check comes first and goes to the part with the least to do so far, and so on down.
    How long each takes stands in plan_seconds.json, which plan_seconds.py writes. A check that is
    missing there counts like a short one, so an old table costs time but never a check.
    """
    if not part:
        return list(checks)
    number, count = map(int, part.split("/"))
    if not 1 <= number <= count:
        raise ValueError(f"no such part: {part}")
    known = json.loads(Path(__file__).with_name("plan_seconds.json").read_text(encoding="utf-8"))

    def seconds(check):
        return known["checks"].get(name_of(check), known["others"])

    parts, busy = [[] for _ in range(count)], [0] * count
    for check in sorted(checks, key=seconds, reverse=True):
        least = busy.index(min(busy))
        parts[least].append(check)
        busy[least] += seconds(check)
    return parts[number - 1]


def _captured(check):
    """What the check printed, why it failed or nothing, and its seconds."""
    said = io.StringIO()
    started = time.monotonic()
    failure = None
    with contextlib.redirect_stdout(said):
        try:
            check()
        except (Exception, SystemExit):
            failure = traceback.format_exc()
    return said.getvalue(), failure, time.monotonic() - started


def run_checks(checks, workers=None):
    """Run the checks, each in a process of the pool, and print them in the order given. With a part
    such as "1/2" in AE_PLAN_PART, run that part of them alone.

    A failure does not stop the others. Each check has to be a function of a module or a partial of
    one, since another process looks it up by name.
    """
    part = os.environ.get("AE_PLAN_PART")
    whole, checks = len(checks), part_of(checks, part)
    context = multiprocessing.get_context("spawn")
    failed = []
    with ProcessPoolExecutor(workers or worker_count(), mp_context=context) as pool:
        running = [(name_of(check), pool.submit(_captured, check)) for check in checks]
        for name, result in running:
            said, failure, seconds = result.result()
            print(said, end="")
            print(f"{name}: {'failed' if failure else 'passed'} in {seconds:.0f} s", flush=True)
            if failure:
                failed.append(name)
                print(failure, file=sys.stderr, flush=True)
    if failed:
        raise SystemExit(f"{len(failed)} of {len(running)} checks failed: {', '.join(failed)}")
    print(f"{len(running)} checks passed" + (f", part {part} of {whole}" if part else ""))
