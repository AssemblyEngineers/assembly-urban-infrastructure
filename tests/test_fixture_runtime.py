"""Checks the pin and the runtime evidence required before an offline fixture is installed."""

import json
import os
from pathlib import Path
import tempfile
import unittest

import fixture
import fixture_runtime as runtime


class PinValidationTest(unittest.TestCase):
    def setUp(self):
        self.compiled = f"org.assemblyengine:earthworks-authoring:{runtime.PIN['earthworks']}"

    def test_accepts_the_checked_in_pin(self):
        runtime.validate_pin(runtime.PIN, self.compiled)

    def test_refuses_an_earthworks_version_the_build_does_not_compile_against(self):
        pin = {**runtime.PIN, "earthworks": "999.0.0"}
        with self.assertRaisesRegex(ValueError, "compiles against"):
            runtime.validate_pin(pin, self.compiled)

    def test_refuses_missing_and_unknown_keys(self):
        missing = {key: value for key, value in runtime.PIN.items() if key != "studioInstaller"}
        for pin in (missing, {**runtime.PIN, "extra": "value"}, []):
            with self.subTest(pin=pin), self.assertRaisesRegex(ValueError, "exactly the keys"):
                runtime.validate_pin(pin, self.compiled)

    def test_refuses_malformed_values(self):
        for key, value in (
            ("revision", "4605108"),
            ("studioInstaller", "main"),
            ("vanillaSha256", "0" * 63),
            ("earthworks", "0.1.0-SNAPSHOT"),
            ("earthworks", 1),
            ("path", "/opt/runtimes/engine"),
            ("path", "../engine"),
        ):
            with self.subTest(key=key, value=value), self.assertRaisesRegex(ValueError, key):
                runtime.validate_pin({**runtime.PIN, key: value}, self.compiled)

    def test_refuses_a_path_left_behind_by_a_revision_change(self):
        pin = {**runtime.PIN, "revision": "0" * 40}
        with self.assertRaisesRegex(ValueError, "end with its revision"):
            runtime.validate_pin(pin, self.compiled)


class RuntimeValidationTest(unittest.TestCase):
    """A stand-in installation with the record the pinned Studio installer writes."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.runtime = Path(folder.name)
        (self.runtime / "jdk/bin").mkdir(parents=True)
        for path in runtime.EXECUTABLES:
            (self.runtime / path).write_text("executable")
            (self.runtime / path).chmod(0o755)
        (self.runtime / "lib").mkdir()
        self.jars = sorted(runtime.RUNTIME_MODULES | {"dependency.jar"})
        for name in self.jars:
            (self.runtime / "lib" / name).write_bytes(name.encode())
        pack = self.runtime / runtime.PACK
        pack.parent.mkdir(parents=True)
        pack.write_bytes(b"pack")

        self.pin = {**runtime.PIN, "vanillaSha256": runtime.sha(b"pack")}
        self.record = {
            "revision": self.pin["revision"],
            "jars": self.jars,
            "launcher_sha256": runtime.sha(b"executable"),
            "runtime_sha256": {name: runtime.sha(name.encode()) for name in self.jars},
            "vanilla_sha256": self.pin["vanillaSha256"],
        }
        self.write_record()

    def write_record(self, **changes):
        (self.runtime / ".installed").write_text(json.dumps({**self.record, **changes}))

    def assert_refused(self, reason):
        with self.assertRaisesRegex(runtime.RuntimeRefused, reason):
            runtime.validate_runtime(self.runtime, self.pin)

    def test_accepts_a_complete_installation_and_gives_its_physics_pack(self):
        pack = runtime.validate_runtime(self.runtime, self.pin)
        self.assertEqual(self.runtime / runtime.PACK, pack)

    def test_a_missing_runtime_says_how_to_provision_one(self):
        absent = self.runtime / "absent"
        with self.assertRaisesRegex(
                runtime.RuntimeRefused, "Provision .*docs/reference.md.*AE_RUNTIME"):
            runtime.validate_runtime(absent, self.pin)

    def test_refuses_another_revision_and_an_unreadable_record(self):
        self.write_record(revision="0" * 40)
        self.assert_refused("revision")
        (self.runtime / ".installed").write_text("{")
        self.assert_refused("Provision")

    def test_refuses_a_changed_or_missing_jar(self):
        (self.runtime / "lib/cli.jar").write_bytes(b"changed")
        self.assert_refused("cli.jar")
        (self.runtime / "lib/cli.jar").unlink()
        self.assert_refused("cli.jar")

    def test_refuses_an_inventory_that_leaves_a_jar_unchecked(self):
        hashes = dict(self.record["runtime_sha256"])
        del hashes["dependency.jar"]
        self.write_record(runtime_sha256=hashes)
        self.assert_refused("do not cover")
        self.write_record(jars=["../outside.jar"])
        self.assert_refused("inventory")

    def test_refuses_an_installation_without_an_engine_module(self):
        jars = [name for name in self.jars if name != "engine.jar"]
        hashes = {name: self.record["runtime_sha256"][name] for name in jars}
        self.write_record(jars=jars, runtime_sha256=hashes)
        self.assert_refused("engine.jar")

    def test_refuses_a_changed_or_unrunnable_launcher(self):
        (self.runtime / "ae").write_text("changed")
        self.assert_refused("launcher")
        os.chmod(self.runtime / "ae", 0o644)
        self.assert_refused("executable: ae")

    def test_refuses_a_missing_or_different_physics_pack(self):
        (self.runtime / runtime.PACK).write_bytes(b"another pack")
        self.assert_refused("physics pack")
        (self.runtime / runtime.PACK).unlink()
        self.assert_refused("physics pack")

    def test_install_checks_the_runtime_before_any_fixture_work(self):
        self.write_record(revision="0" * 40)
        jar = self.runtime / "unused.jar"
        with self.assertRaises(runtime.RuntimeRefused):
            fixture.install(self.runtime, self.runtime / "site", jar, jar, jar, jar, jar, jar)
        self.assertFalse((self.runtime / "site").exists())


if __name__ == "__main__":
    unittest.main()
