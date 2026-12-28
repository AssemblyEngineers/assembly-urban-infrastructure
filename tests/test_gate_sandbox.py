"""What the sandbox does to Docker, with a recorder in Docker's place. Nothing here runs it."""

import json
from pathlib import Path
import socket
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch

import gate_sandbox
from gate_rules import CHECKOUT_LABEL, FORWARDER, LABEL, NETWORK, PREFIX, SERVER, VOLUME, Refused

OWN = {LABEL: "true"}


class FakeDocker:
    """Containers, volumes and networks by name, with their labels, and the commands sent."""

    def __init__(self, containers=(), volumes=(), networks=()):
        self.objects = {
            "container": dict(containers),
            "volume": dict(volumes),
            "network": dict(networks),
        }
        self.changes = []

    def __call__(self, *arguments, stdin=None, timeout=0):
        if arguments[0] == "ps":
            return "\n".join(self.objects["container"])
        if arguments[:2] == ("context", "inspect"):
            return json.dumps([{"Endpoints": {"docker": {"Host": "unix:///docker.sock"}}}])
        kind, verb = arguments[0], arguments[1]
        if verb == "ls":
            return "\n".join(self.objects[kind])
        if verb == "inspect":
            labels = self.objects[kind][arguments[2]]
            if kind == "container":
                detail = {"Config": {"Labels": labels}, "State": {"Running": True}}
            else:
                detail = {"Labels": labels}
            return json.dumps([detail])
        self.changes.append(" ".join(arguments))
        return ""


class SandboxTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self.directory = self.root / "here"
        self.patch("DIRECTORY", self.directory)

    def patch(self, name, replacement):
        patcher = patch.object(gate_sandbox, name, replacement)
        patcher.start()
        self.addCleanup(patcher.stop)

    def docker(self, **objects):
        docker = FakeDocker(**objects)
        self.patch("docker", docker)
        return docker

    def test_finds_every_container_volume_and_network_of_its_names(self):
        self.docker(
            containers={SERVER: OWN, FORWARDER: OWN},
            volumes={VOLUME: OWN, "another": {}},
            networks={NETWORK: {}},
        )

        found = {(one.kind, one.name, one.owned()) for one in gate_sandbox.inventory()}

        self.assertEqual(
            {
                ("container", SERVER, True),
                ("container", FORWARDER, True),
                ("volume", VOLUME, True),
                ("network", NETWORK, False),
            },
            found,
        )

    def test_removes_what_carries_its_label_and_leaves_the_rest(self):
        docker = self.docker(
            containers={SERVER: {}, FORWARDER: OWN},
            volumes={VOLUME: {}},
            networks={NETWORK: OWN},
        )

        removed = gate_sandbox.remove_owned()

        self.assertEqual([f"container {FORWARDER}", f"network {NETWORK}"], removed)
        self.assertEqual(
            [
                f"stop --timeout 120 {FORWARDER}",
                f"rm --volumes {FORWARDER}",
                f"network rm {NETWORK}",
            ],
            docker.changes,
        )

    def sandbox_of(self, checkout, project=PREFIX):
        directory = checkout / gate_sandbox.SANDBOX
        directory.mkdir(parents=True)
        (directory / "compose.yaml").write_text(json.dumps({"name": project}))
        (directory / "secrets.env").write_text("secret")
        return directory

    def test_removes_the_key_files_from_the_checkout_that_made_the_sandbox(self):
        other = self.sandbox_of(self.root / "other")
        self.docker(volumes={VOLUME: {**OWN, CHECKOUT_LABEL: str(self.root / "other")}})

        removed = gate_sandbox.remove_owned()

        self.assertFalse(other.exists())
        self.assertIn(f"key files {other}", removed)

    def test_leaves_a_directory_it_did_not_write_and_one_a_stranger_labeled(self):
        strange = self.sandbox_of(self.root / "strange", project="other")
        unowned = self.sandbox_of(self.root / "unowned")
        self.docker(
            volumes={VOLUME: {**OWN, CHECKOUT_LABEL: str(self.root / "strange")}},
            networks={NETWORK: {CHECKOUT_LABEL: str(self.root / "unowned")}},
        )

        with patch("sys.stderr"):
            gate_sandbox.remove_owned()

        self.assertTrue((strange / "secrets.env").is_file())
        self.assertTrue((unowned / "secrets.env").is_file())

    def test_a_sandbox_that_appeared_since_the_run_began_is_not_replaced(self):
        docker = self.docker(containers={SERVER: OWN})
        sandbox = gate_sandbox.Sandbox(1, 2)

        with self.assertRaisesRegex(Refused, "already running"):
            sandbox.create(self.root / "mod.jar", self.root)

        self.assertFalse(sandbox.claimed)
        self.assertEqual([], docker.changes)
        self.assertFalse(self.directory.exists())

    def test_the_servers_log_is_given_without_its_key_or_password(self):
        sandbox = gate_sandbox.Sandbox(1, 2)
        sandbox.directory = self.sandbox_of(self.root)
        output = f"key {sandbox.key}\n".encode(), f"password {sandbox.rcon_password}\n".encode()
        answer = SimpleNamespace(stdout=output[0], stderr=output[1])

        with patch.object(gate_sandbox.subprocess, "run", lambda *_, **__: answer):
            text = sandbox.log()

        self.assertEqual("key [redacted]\npassword [redacted]\n", text)

    def test_the_world_can_be_written_before_the_start_and_not_after(self):
        docker = self.docker(containers={SERVER: OWN})
        self.patch("inspect", lambda *_: {"State": {"Status": "created", "Running": False}})
        sandbox = gate_sandbox.Sandbox(1, 2)
        sandbox.volume_is_new = True

        sandbox.write_world(b"archive")
        self.assertEqual([f"cp - {SERVER}:/data"], docker.changes)

        with patch.object(sandbox, "_compose"), patch.object(sandbox, "_wait_for_sync"):
            sandbox.start()
        with self.assertRaisesRegex(Refused, "first start"):
            sandbox.write_world(b"archive")
        self.assertEqual(1, len(docker.changes))

    def test_refuses_to_start_while_something_listens_on_either_port(self):
        self.docker()
        with socket.create_server(("127.0.0.1", 0)) as listener:
            busy = listener.getsockname()[1]
            with socket.create_server(("127.0.0.1", 0)) as other:
                free = other.getsockname()[1]
            for ports in ((busy, free), (free, busy)):
                with self.subTest(ports=ports), self.assertRaisesRegex(Refused, str(busy)):
                    gate_sandbox.Sandbox(*ports).require_free()

    def test_a_game_rule_the_server_did_not_take_is_an_error(self):
        box = {"cx": 0, "cz": 0, "count_x": 1, "count_z": 1}
        sandbox = gate_sandbox.Sandbox(1, 2)

        def console(*command):
            if command[0] != "gamerule":
                return "The difficulty is Peaceful"
            rule = command[1]
            value = gate_sandbox.GAME_RULES[rule]
            return f"Gamerule {rule} is currently set to: {'3' if rule == 'randomTickSpeed' else value}"

        with patch.object(sandbox, "console", console):
            with self.assertRaisesRegex(RuntimeError, "did not take randomTickSpeed"):
                sandbox.configure(box)

    def test_no_command_reaches_a_server_that_is_not_its_own(self):
        docker = self.docker()
        sandbox = gate_sandbox.Sandbox(1, 2)

        with patch.object(sandbox, "require_own", side_effect=Refused("not the gate's")):
            with self.assertRaises(Refused):
                sandbox.console("stop")

        self.assertEqual([], docker.changes)

    def test_random_ticks_are_off_again_when_turning_them_on_is_interrupted(self):
        told = []

        def console(*command):
            told.append(command)
            if command[-1] == "400":
                raise KeyboardInterrupt
            return "Creative Mode Teleported : 0"

        sandbox = gate_sandbox.Sandbox(1, 2)
        player = SimpleNamespace(name="somebody", require_present=lambda: None)
        with patch.object(sandbox, "console", console):
            with self.assertRaises(KeyboardInterrupt):
                with sandbox.grown_by(player, 400, (1, 2, 3)):
                    self.fail("The game was left to grow things")

        self.assertEqual(("gamerule", "randomTickSpeed", "0"), told[-1])

    def test_refuses_a_server_with_random_ticks_or_a_chunk_that_is_not_kept_loaded(self):
        box = {"cx": 0, "cz": 0, "count_x": 2, "count_z": 1}
        forced = {"minecraft:overworld": [[0, 0], [1, 0]]}
        sandbox = gate_sandbox.Sandbox(1, 2)
        for speed, chunks in ((3, forced), (0, {"minecraft:overworld": [[0, 0]]}), (0, {})):
            settings = {"random_tick_speed": speed, "forceloaded": chunks}
            with self.subTest(settings=settings), self.assertRaisesRegex(RuntimeError, "settings"):
                with patch.object(sandbox, "info", return_value={"settings": settings}):
                    sandbox.require_settings(box)

        settings = {"random_tick_speed": 0, "forceloaded": forced}
        with patch.object(sandbox, "info", return_value={"settings": settings}):
            self.assertEqual(settings, sandbox.require_settings(box))

    def test_waits_until_the_game_time_has_advanced_by_the_ticks_asked(self):
        ticks = iter((100, 150, 299, 300, 900))
        sandbox = gate_sandbox.Sandbox(1, 2)

        with patch.object(sandbox, "info", lambda: {"tick": next(ticks)}):
            with patch.object(gate_sandbox.time, "sleep"):
                waited = sandbox.wait_ticks(200)

        self.assertEqual({"asked": 200, "from_tick": 100, "to_tick": 300}, waited)


if __name__ == "__main__":
    unittest.main()
