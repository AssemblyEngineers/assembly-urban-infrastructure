"""Write a capture as the region files of a 1.20.1 world that no server has opened yet.

This is the only way the gate sets a world's blocks without `ae`. It builds bytes and nothing
else: the sandbox puts them into a volume before the server's first start, and refuses to after.
Chunks the capture does not hold are absent, so the server generates them.
"""

from dataclasses import dataclass
import io
import struct
import tarfile
import zlib

from fixture_capture import HEIGHT, MIN_Y
from gate_capture import compress, expand

DATA_VERSION = 3465
SECTION = 4096
BIOME_CELLS = 64
PLAINS = "minecraft:plains"
SERVER_UID = 1000


@dataclass(frozen=True)
class Byte:
    value: int


@dataclass(frozen=True)
class Int:
    value: int


@dataclass(frozen=True)
class Long:
    value: int


@dataclass(frozen=True)
class LongArray:
    values: tuple


def _tag(value):
    kinds = {Byte: 1, Int: 3, Long: 4, str: 8, list: 9, dict: 10, LongArray: 12}
    return kinds[type(value)]


def _string(text):
    encoded = text.encode()
    return struct.pack(">H", len(encoded)) + encoded


def _payload(value):
    if isinstance(value, Byte):
        return struct.pack(">b", value.value)
    if isinstance(value, Int):
        return struct.pack(">i", value.value)
    if isinstance(value, Long):
        return struct.pack(">q", value.value)
    if isinstance(value, str):
        return _string(value)
    if isinstance(value, LongArray):
        return struct.pack(f">i{len(value.values)}q", len(value.values), *value.values)
    if isinstance(value, list):
        kind = _tag(value[0]) if value else 0
        return struct.pack(">bi", kind, len(value)) + b"".join(map(_payload, value))

    entries = (bytes([_tag(item)]) + _string(name) + _payload(item) for name, item in value.items())
    return b"".join(entries) + b"\0"


def nbt(root):
    """The bytes of a compound as the root tag of a file, with an empty name."""
    return bytes([_tag(root)]) + _string("") + _payload(root)


def _packed(indices, bits):
    """Indices packed from the low bits of each long up, none split across two longs."""
    per_long = 64 // bits
    longs = []
    for start in range(0, len(indices), per_long):
        word = 0
        for place, index in enumerate(indices[start : start + per_long]):
            word |= index << (bits * place)
        longs.append(word - (1 << 64) if word >= 1 << 63 else word)
    return LongArray(tuple(longs))


def _container(values, entry, least_bits):
    """A paletted container of one section. A palette of one holds no data."""
    palette, runs = compress(values)
    container = {"palette": [entry(value) for value in palette]}
    if len(palette) > 1:
        bits = max(least_bits, (len(palette) - 1).bit_length())
        container["data"] = _packed(expand(range(len(palette)), runs), bits)
    return container


def _block_entry(state):
    block, properties = state
    entry = {"Name": block}
    if properties:
        entry["Properties"] = dict(properties)
    return entry


def _cells(chunk):
    for content in chunk["palette"]:
        if "payload" in content:
            raise ValueError(f"The save writer cannot place a block entity: {content['block']}")
    palette = [
        (content["block"], tuple(sorted(content["properties"].items())))
        for content in chunk["palette"]
    ]
    cells = expand(palette, chunk["runs"])
    if len(cells) != 16 * 16 * HEIGHT:
        raise ValueError(f"Chunk {chunk['chunk']} of the capture is incomplete")
    return cells


def _biomes(chunk):
    count = HEIGHT // 16 * BIOME_CELLS
    if "biomes" not in chunk:
        return [PLAINS] * count
    biomes = expand(chunk["biomes"]["palette"], chunk["biomes"]["runs"])
    if len(biomes) != count:
        raise ValueError(f"Chunk {chunk['chunk']} of the capture has incomplete biomes")
    return biomes


def chunk_record(chunk):
    """One `ok` capture chunk as the compound the game saves for it, at full status and unlit."""
    if chunk["status"] != "ok":
        raise ValueError(f"Chunk {chunk['chunk']} of the capture is {chunk['status']}")
    cx, cz = chunk["chunk"]
    cells, biomes = _cells(chunk), _biomes(chunk)

    sections = []
    for number in range(HEIGHT // 16):
        blocks = cells[number * SECTION : (number + 1) * SECTION]
        climate = biomes[number * BIOME_CELLS : (number + 1) * BIOME_CELLS]
        sections.append({
            "Y": Byte(MIN_Y // 16 + number),
            "block_states": _container(blocks, _block_entry, 4),
            "biomes": _container(climate, str, 1),
        })
    return {
        "DataVersion": Int(DATA_VERSION),
        "xPos": Int(cx),
        "yPos": Int(MIN_Y // 16),
        "zPos": Int(cz),
        "Status": "minecraft:full",
        "LastUpdate": Long(0),
        "InhabitedTime": Long(0),
        "sections": sections,
        "block_entities": [],
        "block_ticks": [],
        "fluid_ticks": [],
        "structures": {"References": {}, "starts": {}},
        "isLightOn": Byte(0),
    }


def region_file(records):
    """An Anvil region file from `{(cx, cz): compound}`, whose chunks all belong to one region."""
    locations = bytearray(SECTION)
    body = bytearray()
    for (cx, cz), record in sorted(records.items()):
        data = zlib.compress(nbt(record))
        entry = struct.pack(">IB", len(data) + 1, 2) + data
        sectors = -(-len(entry) // SECTION)
        if sectors > 255:
            raise ValueError(f"Chunk {cx}, {cz} is too large for a region file")

        offset = 2 + len(body) // SECTION
        place = 4 * ((cx % 32) + 32 * (cz % 32))
        locations[place : place + 4] = struct.pack(">I", offset << 8 | sectors)
        body += entry.ljust(sectors * SECTION, b"\0")
    return bytes(locations) + bytes(SECTION) + bytes(body)


def region_files(snapshot):
    """Each region file of the capture, by its name."""
    regions = {}
    for chunk in snapshot["chunks"]:
        cx, cz = chunk["chunk"]
        name = f"r.{cx >> 5}.{cz >> 5}.mca"
        regions.setdefault(name, {})[cx, cz] = chunk_record(chunk)
    return {name: region_file(records) for name, records in sorted(regions.items())}


def world_archive(snapshot):
    """A tar of `world/region/` for the server's data directory, owned by the server's user."""
    files = region_files(snapshot)
    output = io.BytesIO()
    with tarfile.open(fileobj=output, mode="w") as archive:
        for directory in ("world", "world/region"):
            entry = tarfile.TarInfo(directory)
            entry.type, entry.mode = tarfile.DIRTYPE, 0o755
            entry.uid = entry.gid = SERVER_UID
            archive.addfile(entry)

        for name, data in files.items():
            entry = tarfile.TarInfo("world/region/" + name)
            entry.size, entry.mode = len(data), 0o644
            entry.uid = entry.gid = SERVER_UID
            archive.addfile(entry, io.BytesIO(data))
    return output.getvalue()
