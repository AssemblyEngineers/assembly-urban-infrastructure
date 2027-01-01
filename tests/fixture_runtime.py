"""Check the runtime pin and the installed Engine it names, before anything runs on either."""

import hashlib
import json
import os
from pathlib import Path
import re
import sys


ROOT = Path(__file__).resolve().parents[1]
PIN = json.loads((ROOT / "gradle/engine-runtime.json").read_text())
PIN_FORMS = {
    "path": r"(?!/)(?!.*\.\.).+",
    "vanillaSha256": "[0-9a-f]{64}",
    "revision": "[0-9a-f]{40}",
    "studioInstaller": "[0-9a-f]{40}",
    "earthworks": r"\d+\.\d+\.\d+",
}
RUNTIME_MODULES = frozenset({
    "cli.jar", "engine.jar", "sync-protocol.jar", "canonical-json.jar",
    "extension-api.jar", "authoring.jar", "authoring-api.jar", "lsp.jar",
    "serve.jar", "workspace.jar", "world.jar",
})
EXECUTABLES = ("ae", "jdk/bin/java", "jdk/bin/javac")
PACK = Path("packs/vanilla-1.20.1/vanilla-1.20.1.jar")


class RuntimeRefused(ValueError):
    """The build cannot use this runtime. The message says how to get one it can."""


def sha(data):
    return hashlib.sha256(data).hexdigest()


def validate_pin(pin, compiled):
    """The pin is well formed, and `compiled` is the coordinate of the Earthworks it names."""
    if not isinstance(pin, dict) or pin.keys() != PIN_FORMS.keys():
        raise ValueError(f"The runtime pin must have exactly the keys {', '.join(PIN_FORMS)}")
    for key, form in PIN_FORMS.items():
        if not isinstance(pin[key], str) or not re.fullmatch(form, pin[key]):
            raise ValueError(f"Invalid {key} in the runtime pin: {pin[key]!r}")

    # Each revision installs into its own directory, so one bumped without the other is a mistake.
    if Path(pin["path"]).name != pin["revision"]:
        raise ValueError("The runtime pin's path does not end with its revision")
    expected = f"org.assemblyengine:earthworks-authoring:{pin['earthworks']}"
    if compiled != expected:
        raise ValueError(f"The build compiles against {compiled}, but the pin names {expected}")


def _check_jars(runtime, record):
    """The record must hash every jar it lists, and the Engine's own modules must be among them."""
    jars, hashes = record.get("jars"), record.get("runtime_sha256")
    if not isinstance(jars, list) or not all(
        isinstance(name, str) and name.endswith(".jar") and Path(name).name == name
        for name in jars
    ):
        raise ValueError("Invalid Engine jar inventory")
    if not isinstance(hashes, dict) or set(jars) != hashes.keys():
        raise ValueError("Engine hashes do not cover its jar inventory")
    missing = RUNTIME_MODULES - set(jars)
    if missing:
        raise ValueError(f"Missing Engine modules: {', '.join(sorted(missing))}")

    for name in sorted(jars):
        file = runtime / "lib" / name
        if not file.is_file() or sha(file.read_bytes()) != hashes[name]:
            raise ValueError(f"Missing or changed Engine jar: {name}")


def _check_installation(runtime, pin):
    """Hold the installation to the record the pinned Studio installer writes."""
    record = json.loads((runtime / ".installed").read_text())
    if not isinstance(record, dict) or record.get("revision") != pin["revision"]:
        raise ValueError("The installed Engine revision does not match the pinned revision")
    _check_jars(runtime, record)

    for name in EXECUTABLES:
        path = runtime / name
        if not path.is_file() or not os.access(path, os.X_OK):
            raise ValueError(f"Missing Engine executable: {name}")
    if sha((runtime / "ae").read_bytes()) != record.get("launcher_sha256"):
        raise ValueError("Engine launcher hash mismatch")

    pack = runtime / PACK
    if (
        record.get("vanilla_sha256") != pin["vanillaSha256"]
        or not pack.is_file()
        or sha(pack.read_bytes()) != pin["vanillaSha256"]
    ):
        raise ValueError("Missing or mismatched vanilla 1.20.1 physics pack")


def validate_runtime(runtime, pin=PIN):
    """Check a complete runtime before creating a site or invoking the launcher.

    Returns the runtime's physics pack, which every fixture site installs.
    """
    try:
        _check_installation(runtime, pin)
    except (OSError, ValueError) as error:
        raise RuntimeRefused(
            f"No usable Engine runtime at {runtime}: {error}\n"
            f"Provision Engine {pin['revision']} as \"Provision the Engine runtime\" in "
            "docs/reference.md describes, or set AE_RUNTIME to an installation of that revision."
        ) from error
    return runtime / PACK


if __name__ == "__main__":
    (coordinate,) = sys.argv[1:]
    validate_pin(PIN, coordinate)
    print("runtime pin: Engine", PIN["revision"], "with Earthworks", PIN["earthworks"])
