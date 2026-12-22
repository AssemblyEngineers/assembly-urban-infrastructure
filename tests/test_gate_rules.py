"""The refusal rules: what is not the gate's own is never touched, and no other server is used."""

import copy
from pathlib import Path
import unittest

from fixture_runtime import ROOT
from gate_rules import (
    CHECKOUT_LABEL,
    FORWARD_PORT,
    GAME_PORT,
    LABEL,
    PREFIX,
    PROJECT_LABEL,
    SERVER,
    VOLUME,
    Refused,
    Resource,
    require_fresh_world,
    require_local_docker,
    require_own_server,
    require_unclaimed,
    servers_file,
)
from gate_sandbox import compose_file

OWN = {LABEL: "true"}


def server():
    """A trimmed `docker container inspect` of the gate's own running server."""
    return {
        "Name": "/" + SERVER,
        "Config": {"Labels": {LABEL: "true", PROJECT_LABEL: PREFIX}},
        "State": {"Running": True, "Status": "running"},
        "NetworkSettings": {
            "Ports": {
                GAME_PORT: [{"HostIp": "127.0.0.1", "HostPort": "25590"}],
                FORWARD_PORT: [{"HostIp": "127.0.0.1", "HostPort": "28790"}],
            }
        },
    }


class OwnershipTest(unittest.TestCase):
    def test_stopped_leftovers_of_the_gate_may_be_replaced(self):
        require_unclaimed([])
        require_unclaimed([Resource("container", SERVER, OWN), Resource("volume", VOLUME, OWN)])

    def test_a_name_without_the_label_stops_the_run(self):
        for resource in (
            Resource("container", SERVER, {}),
            Resource("container", "other", {PROJECT_LABEL: PREFIX}, running=True),
            Resource("volume", VOLUME, {}),
            Resource("network", PREFIX, {LABEL: "false"}),
        ):
            with self.subTest(resource=resource), self.assertRaisesRegex(Refused, "without"):
                require_unclaimed([Resource("volume", "owned", OWN), resource])

    def test_a_running_sandbox_is_not_replaced(self):
        with self.assertRaisesRegex(Refused, "already running"):
            require_unclaimed([Resource("container", SERVER, OWN, running=True)])


class ServerTest(unittest.TestCase):
    def test_accepts_its_own_server_on_loopback(self):
        require_own_server(server(), 25590, 28790)

    def test_refuses_any_other_server_or_address(self):
        changes = {
            "name": lambda s: s.update(Name="/earthworks-flat"),
            "label": lambda s: s["Config"]["Labels"].pop(LABEL),
            "project": lambda s: s["Config"]["Labels"].update({PROJECT_LABEL: "other"}),
            "stopped": lambda s: s["State"].update(Running=False),
            "every address": lambda s: s["NetworkSettings"]["Ports"][GAME_PORT][0].update(
                HostIp="0.0.0.0"
            ),
            "tailnet": lambda s: s["NetworkSettings"]["Ports"][FORWARD_PORT][0].update(
                HostIp="100.64.0.1"
            ),
            "second address": lambda s: s["NetworkSettings"]["Ports"][FORWARD_PORT].append(
                {"HostIp": "::", "HostPort": "28790"}
            ),
            "other port": lambda s: s["NetworkSettings"]["Ports"][FORWARD_PORT][0].update(
                HostPort="28754"
            ),
            "extra port": lambda s: s["NetworkSettings"]["Ports"].update(
                {"25575/tcp": [{"HostIp": "127.0.0.1", "HostPort": "25575"}]}
            ),
        }
        for name, change in changes.items():
            inspect = copy.deepcopy(server())
            change(inspect)
            with self.subTest(name), self.assertRaises(Refused):
                require_own_server(inspect, 25590, 28790)

    def test_refuses_a_docker_daemon_on_another_machine(self):
        require_local_docker("unix:///var/run/docker.sock")
        for endpoint in ("tcp://192.0.2.1:2375", "ssh://host.example"):
            with self.subTest(endpoint=endpoint), self.assertRaises(Refused):
                require_local_docker(endpoint)

    def test_the_world_is_written_only_before_the_first_start(self):
        created = {"State": {"Status": "created", "Running": False}}
        require_fresh_world(created, volume_is_new=True)
        for inspect, is_new in (
            (created, False),
            ({"State": {"Status": "exited", "Running": False}}, True),
            (server(), True),
        ):
            with self.subTest(state=inspect["State"], new=is_new), self.assertRaises(Refused):
                require_fresh_world(inspect, is_new)

    def test_the_servers_file_names_one_sandbox_for_one_site(self):
        servers = servers_file("/work/site", 28790, "example-key")

        self.assertEqual(
            {
                "gate": {
                    "key": "example-key",
                    "port": 28790,
                    "sandbox": True,
                    "sites": ["/work/site"],
                }
            },
            servers,
        )


class ComposeTest(unittest.TestCase):
    def test_every_name_is_the_gates_own_labeled_and_published_on_loopback(self):
        compose = compose_file(Path("/work/sandbox"), 25590, 28790)

        self.assertEqual(PREFIX, compose["name"])
        for service in compose["services"].values():
            self.assertTrue(service["container_name"].startswith(PREFIX))
            self.assertEqual("true", service["labels"][LABEL])
            self.assertTrue(all(p.startswith("127.0.0.1:") for p in service.get("ports", [])))
        for group in ("volumes", "networks"):
            for resource in compose[group].values():
                self.assertTrue(resource["name"].startswith(PREFIX))
                self.assertEqual("true", resource["labels"][LABEL])

    def test_everything_is_labeled_with_the_checkout_that_made_it(self):
        compose = compose_file(Path("/work/sandbox"), 25590, 28790)

        for group in ("services", "volumes", "networks"):
            for resource in compose[group].values():
                self.assertEqual(str(ROOT), resource["labels"][CHECKOUT_LABEL])

    def test_no_secret_is_written_into_the_compose_project(self):
        compose = str(compose_file(Path("/work/sandbox"), 25590, 28790))

        self.assertNotIn("PASSWORD", compose)
        self.assertNotIn("key=", compose)


if __name__ == "__main__":
    unittest.main()
