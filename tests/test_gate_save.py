"""Read the save writer's region files back with a reader that shares none of its code."""

import io
import struct
import tarfile
import unittest
import zlib

from gate_capture import SOURCE, block_state, flat_capture
from gate_save import chunk_record, region_files, world_archive


def read_nbt(data):
    """The root compound of an NBT file, as dicts, lists, ints and strings."""
    stream = io.BytesIO(data)

    def number(form):
        return struct.unpack(">" + form, stream.read(struct.calcsize(form)))[0]

    def text():
        return stream.read(number("H")).decode()

    def payload(kind):
        if kind in (1, 3, 4):
            return number({1: "b", 3: "i", 4: "q"}[kind])
        if kind == 8:
            return text()
        if kind == 12:
            return [number("q") for _ in range(number("i"))]
        if kind == 9:
            item, count = number("b"), number("i")
            return [payload(item) for _ in range(count)]
        assert kind == 10, f"Unexpected tag {kind}"
        compound = {}
        while (child := number("b")) != 0:
            name = text()
            compound[name] = payload(child)
        return compound

    root = number("b")
    text()
    value = payload(root)
    assert not stream.read(), "Bytes after the root tag"
    return value


def read_region(data):
    """Each chunk of a region file, by its place `(x, z)` in the region."""
    chunks = {}
    for z in range(32):
        for x in range(32):
            location = struct.unpack_from(">I", data, 4 * (x + 32 * z))[0]
            if not location:
                continue
            offset, sectors = (location >> 8) * 4096, (location & 255) * 4096
            length, compression = struct.unpack_from(">IB", data, offset)
            assert compression == 2 and length + 4 <= sectors
            chunks[x, z] = read_nbt(zlib.decompress(data[offset + 5 : offset + 4 + length]))
    return chunks


def unpack(container, size, least_bits):
    """The palette entry of each place in a paletted container."""
    palette = container["palette"]
    if len(palette) == 1:
        return palette * size
    bits = max(least_bits, (len(palette) - 1).bit_length())
    per_long = 64 // bits
    values = []
    for place in range(size):
        word = container["data"][place // per_long] % (1 << 64)
        values.append(palette[word >> (bits * (place % per_long)) & ((1 << bits) - 1)])
    return values


def block_at(chunk, x, y, z):
    section = next(one for one in chunk["sections"] if one["Y"] == y // 16)
    entry = unpack(section["block_states"], 4096, 4)[(y % 16) * 256 + (z % 16) * 16 + x % 16]
    return block_state(entry["Name"], **entry.get("Properties", {}))


class SaveWriterTest(unittest.TestCase):
    def test_every_filled_cell_reads_back_with_its_block_and_properties(self):
        fence = block_state("minecraft:oak_fence", waterlogged="true", north="false")
        fills = [
            (((0, -64, 0), (0, -64, 0)), SOURCE),
            (((15, 319, 15), (15, 319, 15)), fence),
        ]
        # Enough kinds of block in one section to need five bits, which do not divide a long.
        wool = [
            block_state(f"minecraft:{color}_wool")
            for color in (
                "white orange magenta light_blue yellow lime pink gray light_gray cyan purple blue "
                "brown green red black"
            ).split()
        ]
        fills += [(((x, 0, 3), (x, 0, 3)), state) for x, state in enumerate(wool)]
        fills += [(((3, 1, 3), (3, 1, 3)), fence)]

        files = region_files(flat_capture(0, 0, 1, 1, fills))

        self.assertEqual(["r.0.0.mca"], list(files))
        chunk = read_region(files["r.0.0.mca"])[0, 0]
        header = tuple(chunk[name] for name in ("DataVersion", "xPos", "yPos", "zPos"))
        self.assertEqual((3465, 0, -4, 0), header)
        self.assertEqual("minecraft:full", chunk["Status"])
        self.assertEqual(SOURCE, block_at(chunk, 0, -64, 0))
        self.assertEqual(fence, block_at(chunk, 15, 319, 15))
        self.assertEqual(fence, block_at(chunk, 3, 1, 3))
        for x, state in enumerate(wool):
            self.assertEqual(state, block_at(chunk, x, 0, 3))
        self.assertEqual(block_state("minecraft:bedrock"), block_at(chunk, 1, -64, 1))
        self.assertEqual(block_state("minecraft:dirt"), block_at(chunk, 1, -61, 1))
        self.assertEqual(block_state("minecraft:air"), block_at(chunk, 1, -60, 1))

    def test_chunks_go_to_their_own_region_and_place(self):
        files = region_files(flat_capture(-1, 31, 2, 2))

        self.assertEqual(["r.-1.0.mca", "r.-1.1.mca", "r.0.0.mca", "r.0.1.mca"], sorted(files))
        for name, place, position in (
            ("r.-1.0.mca", (31, 31), (-1, 31)),
            ("r.0.1.mca", (0, 0), (0, 32)),
        ):
            with self.subTest(name=name):
                chunks = read_region(files[name])
                self.assertEqual([place], list(chunks))
                self.assertEqual(position, (chunks[place]["xPos"], chunks[place]["zPos"]))
                self.assertEqual(0, len(files[name]) % 4096)

    def test_the_capture_biomes_are_kept_by_section(self):
        snapshot = flat_capture(0, 0, 1, 1)
        snapshot["chunks"][0]["biomes"] = {
            "palette": ["minecraft:plains", "minecraft:river"],
            "runs": [0, 64, 1, 23 * 64],
        }

        sections = chunk_record(snapshot["chunks"][0])["sections"]

        self.assertEqual(["minecraft:plains"], sections[0]["biomes"]["palette"])
        self.assertEqual(["minecraft:river"], sections[1]["biomes"]["palette"])

    def test_refuses_what_it_cannot_place_faithfully(self):
        chest = flat_capture(0, 0, 1, 1)
        chest["chunks"][0]["palette"][0] = {**block_state("minecraft:chest"), "payload": "CgAAAA=="}
        unsafe = flat_capture(0, 0, 1, 1)
        unsafe["chunks"][0]["status"] = "unsafe"
        short = flat_capture(0, 0, 1, 1)
        short["chunks"][0]["runs"][-1] -= 1

        refused = ((chest, "block entity"), (unsafe, "unsafe"), (short, "incomplete"))
        for snapshot, message in refused:
            with self.subTest(message=message), self.assertRaisesRegex(ValueError, message):
                region_files(snapshot)

    def test_the_archive_holds_only_region_files_owned_by_the_server_user(self):
        archive = tarfile.open(fileobj=io.BytesIO(world_archive(flat_capture(0, 0, 1, 1))))

        self.assertEqual(["world", "world/region", "world/region/r.0.0.mca"], archive.getnames())
        self.assertEqual({(1000, 1000)}, {(one.uid, one.gid) for one in archive.getmembers()})


if __name__ == "__main__":
    unittest.main()
