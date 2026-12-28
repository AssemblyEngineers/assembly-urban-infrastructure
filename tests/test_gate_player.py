"""The stand-in player against a server of a few lines on a port of this machine."""

import socket
import threading
import unittest
from unittest.mock import patch

import gate_player
from gate_player import DISCONNECT, KEEP_ALIVE, LOGGED_IN, POSITION, Player, varint


class PlayerTest(unittest.TestCase):
    def serve(self, *packets):
        """A server that sends these packets to whoever connects and then only listens. It notes
        when the player has gone."""
        listener = socket.create_server(("127.0.0.1", 0))
        self.addCleanup(listener.close)
        self.gone = threading.Event()

        def run():
            connection, _ = listener.accept()
            with connection:
                connection.settimeout(10)
                for kind, data in packets:
                    body = varint(kind) + data
                    connection.sendall(varint(len(body)) + body)
                try:
                    while connection.recv(4096):
                        pass
                except ConnectionResetError:
                    pass
                except TimeoutError:
                    return
            self.gone.set()

        server = threading.Thread(target=run, daemon=True)
        server.start()
        self.addCleanup(server.join, 10)
        return listener.getsockname()[1]

    def test_joins_stays_and_has_left_once_closed(self):
        port = self.serve(
            (LOGGED_IN, b""), (POSITION, bytes(33) + varint(7)), (KEEP_ALIVE, bytes(8))
        )
        player = Player(port)
        player.require_present()

        player.close()

        self.assertTrue(self.gone.wait(5))
        self.assertFalse(player.thread.is_alive())
        self.assertIsNone(player.ended)

    def test_a_refused_login_leaves_no_connection(self):
        port = self.serve((0x00, b"no"))
        try:
            Player(port)
        except ConnectionError as refused:
            # The error still holds the player here, so nothing else has closed its connection.
            self.assertIn("Login refused", str(refused))
            self.assertTrue(self.gone.wait(5))
        else:
            self.fail("The login passed")

    def test_a_server_that_says_nothing_ends_the_login(self):
        port = self.serve()
        with patch.object(gate_player, "JOIN_TIMEOUT_SECONDS", 0.2):
            with self.assertRaises(TimeoutError):
                Player(port)

        self.assertTrue(self.gone.wait(5))

    def test_a_player_who_was_sent_away_is_not_present(self):
        port = self.serve((LOGGED_IN, b""), (DISCONNECT, b"bye"))
        player = Player(port)
        self.addCleanup(player.close)
        player.thread.join(5)

        with patch.object(gate_player, "JOIN_TIMEOUT_SECONDS", 0.1):
            with self.assertRaisesRegex(ConnectionError, "not on the server"):
                player.require_present()


if __name__ == "__main__":
    unittest.main()
