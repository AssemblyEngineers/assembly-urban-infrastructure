"""Runs beside the demo server: writes down where each player is, and what they click and say.

Each line of `/record/walk.jsonl` is one JSON object with the time in seconds since 1970. Positions
come once a second while someone is on. Clicks and chat are read from the server's log.
"""

import json
import os
from pathlib import Path
import re
import socket
import struct
import time

RECORD = Path("/record/walk.jsonl")
LOG = Path("/data/logs/latest.log")
CHAT = re.compile(r"\]: (?:\[Not Secure\] )?<([A-Za-z0-9_]{1,16})> (.*)")
CLICK = re.compile(r"\]: \[([A-Za-z0-9_]{1,16}): Triggered \[demo\] \(set value to (\d+)\)\]")
# The tour adds the number of the stop.
ANSWERS = {1: "looks good", 2: "something's off"}
NUMBER = re.compile(r"-?\d+(?:\.\d+)?(?:E-?\d+)?")


class Console:
    """One RCON connection, kept open."""

    def __init__(self):
        self.socket = socket.create_connection(("minecraft", 25575), timeout=10)
        self._send(3, os.environ["RCON_PASSWORD"])
        if self._read()[0] == -1:
            raise PermissionError("The server refused the RCON password")

    def _send(self, kind, body):
        packet = struct.pack("<ii", 1, kind) + body.encode() + b"\0\0"
        self.socket.sendall(struct.pack("<i", len(packet)) + packet)

    def _exactly(self, count):
        data = b""
        while len(data) < count:
            part = self.socket.recv(count - len(data))
            if not part:
                raise ConnectionError("The server closed the RCON connection")
            data += part
        return data

    def _read(self):
        (length,) = struct.unpack("<i", self._exactly(4))
        packet = self._exactly(length)
        return struct.unpack("<i", packet[:4])[0], packet[8:-2].decode(errors="replace")

    def run(self, command):
        self._send(2, command)
        return self._read()[1]


def values(console, player, path):
    """The numbers of one of the player's NBT values."""
    answer = console.run(f"data get entity {player} {path}")
    return [round(float(one), 1) for one in NUMBER.findall(answer.partition("data: ")[2])]


def players(console):
    names = console.run("list").partition("online:")[2]
    return [name.strip() for name in names.split(",") if name.strip()]


def whereabouts(console, player):
    stop = re.search(r" has (\d+) ", console.run(f"scoreboard players get {player} demo_stop"))
    return {
        "player": player,
        "stop": int(stop[1]) if stop else None,
        "at": values(console, player, "Pos"),
        "look": values(console, player, "Rotation"),
    }


def write(kind, entry):
    line = {"time": round(time.time(), 1), "kind": kind, "version": os.environ["VERSION"], **entry}
    with RECORD.open("a", encoding="utf-8") as output:
        output.write(json.dumps(line, ensure_ascii=False) + "\n")


def said(line):
    """What a line of the log says a player told us, as an entry and None where it says nothing.

    An answer names its own stop. Chat goes with the plot the player is in."""
    chat = CHAT.search(line)
    if chat:
        return {"player": chat[1], "kind": "chat", "words": chat[2]}
    click = CLICK.search(line)
    answer, stop = divmod(int(click[2]), 1000) if click else (0, 0)
    if answer in ANSWERS:
        return {"player": click[1], "kind": "answer", "words": ANSWERS[answer], "stop": stop}
    return None


class Tail:
    """The complete lines a file has gained since it was last read, over the log's daily change."""

    def __init__(self, path):
        self.path = path
        self.inode = None
        self.offset = 0
        if path.exists():
            stat = path.stat()
            self.inode, self.offset = stat.st_ino, stat.st_size

    def lines(self):
        if not self.path.exists():
            return []
        stat = self.path.stat()
        if stat.st_ino != self.inode or stat.st_size < self.offset:
            self.inode, self.offset = stat.st_ino, 0
        with self.path.open("rb") as source:
            source.seek(self.offset)
            data = source.read()
        complete = data[: data.rfind(b"\n") + 1]
        self.offset += len(complete)
        return complete.decode(errors="replace").splitlines()


def main():
    tail, console, last = Tail(LOG), None, {}
    while True:
        try:
            console = console or Console()
            for player in players(console):
                last[player] = whereabouts(console, player)
                write("place", last[player])
        except (OSError, struct.error) as error:
            print("no answer from the server:", error, flush=True)
            console = None
        for line in tail.lines():
            found = said(line)
            if found:
                write(found["kind"], {**last.get(found["player"], {}), **found})
        time.sleep(1)


if __name__ == "__main__":
    main()
