"""A stand-in player for a throwaway server of the gate.

The game ticks blocks at random only near a player, so a server without one never grows or covers
anything. This logs in to a server in offline mode, answers what keeps the connection open and does
nothing else. It speaks protocol 763, which is Minecraft 1.20.1.
"""

from contextlib import suppress
import socket
import struct
import threading
import uuid
import zlib

from gate_rules import LOOPBACK

PROTOCOL = 763
JOIN_TIMEOUT_SECONDS = 60
# What the server sends, and what is sent back.
COMPRESSION, LOGIN_QUESTION, LOGGED_IN = 0x03, 0x04, 0x02
KEEP_ALIVE, POSITION, DISCONNECT = 0x23, 0x3C, 0x1A
LOGIN_ANSWER, TELEPORT_CONFIRM, KEEP_ALIVE_ANSWER = 0x02, 0x00, 0x12


def varint(value):
    out = bytearray()
    while True:
        value, low = value >> 7, value & 0x7F
        out.append(low | (0x80 if value else 0))
        if not value:
            return bytes(out)


def text(value):
    data = value.encode()
    return varint(len(data)) + data


def read_varint(data, at):
    value = shift = 0
    while True:
        byte = data[at]
        value |= (byte & 0x7F) << shift
        at, shift = at + 1, shift + 7
        if not byte & 0x80:
            return value, at


class Player:
    """One player who stays on the server until `close`. `require_present` says whether it did."""

    def __init__(self, port, name="gate_player"):
        self.name = name
        self.socket = socket.create_connection((LOOPBACK, port), timeout=JOIN_TIMEOUT_SECONDS)
        self.stream = self.socket.makefile("rb")
        self.threshold = None
        self.joined = threading.Event()
        self.ended = None
        self.closing = False
        self.thread = None
        try:
            self._login(port)
            self.thread = threading.Thread(target=self._stay, daemon=True)
            self.thread.start()
        except BaseException:
            self.close()
            raise

    def send(self, kind, data):
        body = varint(kind) + data
        if self.threshold is not None:
            if len(body) >= self.threshold:
                body = varint(len(body)) + zlib.compress(body)
            else:
                body = b"\x00" + body
        self.socket.sendall(varint(len(body)) + body)

    def receive(self):
        size = shift = 0
        while True:
            byte = self.stream.read(1)
            if not byte:
                raise ConnectionError("The server closed the connection")
            size |= (byte[0] & 0x7F) << shift
            shift += 7
            if not byte[0] & 0x80:
                break
        body = self.stream.read(size)
        if self.threshold is not None:
            length, at = read_varint(body, 0)
            body = zlib.decompress(body[at:]) if length else body[at:]
        kind, at = read_varint(body, 0)
        return kind, body[at:]

    def _login(self, port):
        self.send(0x00, varint(PROTOCOL) + text(LOOPBACK) + struct.pack(">H", port) + varint(2))
        player = text(self.name) + b"\x01" + uuid.uuid3(uuid.NAMESPACE_DNS, self.name).bytes
        self.send(0x00, player)
        while True:
            kind, data = self.receive()
            if kind == COMPRESSION:
                self.threshold, _ = read_varint(data, 0)
            elif kind == LOGIN_QUESTION:
                number, _ = read_varint(data, 0)
                self.send(LOGIN_ANSWER, varint(number) + b"\x00")
            elif kind == LOGGED_IN:
                return
            else:
                raise ConnectionError(f"Login refused with packet {kind}: {data[:300]!r}")

    def _stay(self):
        try:
            while True:
                kind, data = self.receive()
                if kind == KEEP_ALIVE:
                    self.send(KEEP_ALIVE_ANSWER, data)
                elif kind == POSITION:
                    # Three doubles, two floats and the flags come before the number.
                    number, _ = read_varint(data, 33)
                    self.send(TELEPORT_CONFIRM, varint(number))
                    self.joined.set()
                elif kind == DISCONNECT:
                    raise ConnectionError(f"Disconnected: {data[:300]!r}")
        except (OSError, ConnectionError, ValueError) as failure:
            if not self.closing:
                self.ended = failure

    def require_present(self):
        """Wait until the server has put the player into the world, and fail if it has left."""
        if not self.joined.wait(JOIN_TIMEOUT_SECONDS) or self.ended:
            raise ConnectionError(f"The stand-in player is not on the server: {self.ended}")

    def close(self):
        """Leave the server. The connection only ends once the reader has let go of it too."""
        self.closing = True
        with suppress(OSError):
            self.socket.shutdown(socket.SHUT_RDWR)
        if self.thread:
            self.thread.join(JOIN_TIMEOUT_SECONDS)
        self.stream.close()
        self.socket.close()
