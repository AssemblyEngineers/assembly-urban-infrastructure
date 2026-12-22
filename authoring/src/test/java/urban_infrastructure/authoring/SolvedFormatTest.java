package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.CRC32;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Firmness;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.SolvedSupport;

/// Holds the writer and the engine part's reader to the example files and to `docs/formats.md`.
final class SolvedFormatTest {
  private static final Path DOCUMENT = Path.of("docs/formats.md");

  private static Path example(int version) {
    return Path.of("tests/formats/aeui-v" + version + ".hex");
  }

  private static byte[] bytes(ByteBuffer buffer) {
    var content = new byte[buffer.remaining()];
    buffer.duplicate().get(content);
    return content;
  }

  private static byte[] hex(String text) {
    return HexFormat.of().parseHex(text.replaceAll("\\s", ""));
  }

  private static Solved read(byte[] file) throws LoweringRefusal {
    return read(file, SolvedExample.inputs());
  }

  private static Solved read(byte[] file, SolvedInputs inputs) throws LoweringRefusal {
    return Solved.read(
        ByteBuffer.wrap(file).asReadOnlyBuffer(),
        SolvedExample.ROLES,
        inputs,
        SolvedExample.formation());
  }

  private static String refusal(byte[] file) {
    return assertThrows(LoweringRefusal.class, () -> read(file)).getMessage();
  }

  private static String refusal(SolvedInputs inputs) {
    byte[] file = bytes(SolvedExample.write());
    return assertThrows(LoweringRefusal.class, () -> read(file, inputs)).getMessage();
  }

  /// Replaces the checksum by the right one, so that a test reaches what the change broke.
  private static byte[] sealed(byte[] file) {
    var checksum = new CRC32();
    checksum.update(file, 0, file.length - 4);
    ByteBuffer.wrap(file).putInt(file.length - 4, (int) checksum.getValue());
    return file;
  }

  @Test
  void writesTheBytesOfTheExampleOfItsVersion() throws IOException {
    byte[] written = bytes(SolvedExample.write());

    assertArrayEquals(
        hex(Files.readString(example(Solved.VERSION))),
        written,
        "The bytes of version "
            + Solved.VERSION
            + " are fixed. Give a changed format a new version and an example of its own.");
  }

  @Test
  void everyVersionHasAnExampleThatNamesIt() throws IOException {
    for (int version = 1; version <= Solved.VERSION; version++) {
      byte[] file = hex(Files.readString(example(version)));

      assertEquals(Solved.MAGIC, ByteBuffer.wrap(file).getInt());
      assertEquals(version, file[4]);
    }
  }

  /// The rows of the document's table, each its bytes and what they mean.
  private static List<String[]> rows() {
    try {
      String table = Files.readString(DOCUMENT).split("```text\n", -1)[1].split("\n```", -1)[0];
      return Arrays.stream(table.split("\n", -1)).map(row -> row.split(" {2,}", 2)).toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /// The place in the example of the first row that the document explains with this text.
  private static int offset(String explained) {
    int offset = 0;
    for (String[] row : rows()) {
      if (row[1].startsWith(explained)) return offset;
      offset += hex(row[0]).length;
    }
    throw new IllegalArgumentException("no row starts with " + explained);
  }

  /// The example with other bytes at a row, and the right checksum.
  private static byte[] withBytes(String explained, int skipped, byte... bytes) {
    byte[] file = bytes(SolvedExample.write());
    System.arraycopy(bytes, 0, file, offset(explained) + skipped, bytes.length);
    return sealed(file);
  }

  /// The example with another integer in a row.
  private static byte[] changed(String explained, int field, int value) {
    return withBytes(explained, 4 * field, ByteBuffer.allocate(4).putInt(value).array());
  }

  /// The example up to a row, then other bytes and the right checksum.
  private static byte[] cut(String explained, byte[]... parts) {
    var file = new ByteArrayOutputStream();
    file.write(bytes(SolvedExample.write()), 0, offset(explained));
    for (byte[] part : parts) {
      file.writeBytes(part);
    }
    file.writeBytes(new byte[4]);
    return sealed(file.toByteArray());
  }

  private static byte[] token(String text) {
    var token = new byte[text.length() + 1];
    token[0] = (byte) text.length();
    System.arraycopy(text.getBytes(StandardCharsets.US_ASCII), 0, token, 1, text.length());
    return token;
  }

  @Test
  void theDocumentExplainsEveryByteOfTheExample() throws IOException {
    var explained = new StringBuilder();
    for (String[] row : rows()) {
      explained.append(row[0]);
    }

    assertArrayEquals(hex(Files.readString(example(Solved.VERSION))), hex(explained.toString()));
  }

  @Test
  void readsBackWhatWasWritten() throws LoweringRefusal {
    Solved solved = read(bytes(SolvedExample.write()));

    SolvedLine line = solved.line();
    assertEquals(SolvedExample.REVISION, solved.revision());
    assertEquals(SolvedExample.line().sweep(), line.sweep());
    assertEquals(37, line.stations());
    assertEquals(4, line.first());
    assertEquals(34, line.last());

    assertEquals(
        List.of(Side.EAST, Side.SOUTH, Side.WEST, Side.NORTH),
        line.points(0).stream().map(SolvedSlotPoint::facing).toList());
    assertEquals(16, line.points(0).get(1).station());
    assertEquals(new Position(114, 72, -16), line.points(0).get(1).at());

    SolvedSupport moved = line.supports().get(1);
    assertEquals(SolvedSupport.RIGHT, moved.side());
    assertEquals(SolvedSupport.MOVED, moved.outcome());
    assertEquals("no_bearing", moved.reason());
    assertEquals(58, moved.base());
    SolvedSupport left = line.supports().get(2);
    assertEquals(SolvedSupport.SKIPPED, left.outcome());
    assertEquals(SolvedSupport.RIGHT, left.side());

    // The cells come sorted by x, then z, then y, whatever order they were given in.
    List<SolvedCell> cells = solved.cells();
    assertEquals(
        List.of(
            new Position(101, 69, -23),
            new Position(103, 66, -20),
            new Position(103, 60, -19),
            new Position(103, 61, -19)),
        cells.stream().map(SolvedCell::at).toList());
    assertEquals(SolvedExample.LAMP, cells.get(0).part());
    assertNull(cells.get(0).expected());
    assertEquals("minecraft:oak_leaves", cells.get(1).expected().block());
    assertNull(cells.get(1).part());
    assertEquals(SolvedExample.GROUND, cells.get(3).part());
    assertEquals(SolvedExample.BRICKS, cells.get(3).expected());
  }

  @Test
  void writingWhatWasReadGivesTheSameBytes() throws LoweringRefusal {
    byte[] file = bytes(SolvedExample.write());
    Solved solved = read(file);

    ByteBuffer again =
        SolvedWriter.write(
            solved.revision(),
            SolvedExample.inputs(),
            SolvedExample.formation(),
            solved.line(),
            solved.cells());

    assertArrayEquals(file, bytes(again));
  }

  @Test
  void theOrderCellsAndSupportsWereFoundInLeavesNoTrace() {
    SolvedLine line = SolvedExample.line();
    var backwards =
        new SolvedLine(
            37, 4, 34, line.sweep(), line.pointLists(), SolvedExample.supports().reversed());

    ByteBuffer file =
        SolvedWriter.write(
            SolvedExample.REVISION,
            SolvedExample.inputs(),
            SolvedExample.formation(),
            backwards,
            SolvedExample.cells().reversed());

    assertArrayEquals(bytes(SolvedExample.write()), bytes(file));
  }

  @Test
  void aStructureMayHaveNoLineAndNoFormation() throws LoweringRefusal {
    var inputs = new SolvedInputs(new Name("fixtures"), SolvedExample.digest(1));

    ByteBuffer file = SolvedWriter.write(1, inputs, null, null, SolvedExample.cells());

    Solved solved = Solved.read(file, SolvedExample.ROLES, inputs, null);
    assertNull(solved.line());
    assertEquals(4, solved.cells().size());
  }

  @Test
  void aCurvedLineKeepsItsRadii() throws LoweringRefusal {
    SolvedLine line = SolvedExample.curvedLine();

    ByteBuffer file = SolvedWriter.write(1, SolvedExample.inputs(), null, line, List.of());

    Solved solved = Solved.read(file, SolvedExample.ROLES, SolvedExample.inputs(), null);
    assertEquals(line.sweep(), solved.line().sweep());
    assertEquals(0, solved.line().first());
    assertEquals(line.stations() - 1, solved.line().last());
  }

  @Test
  void aSolutionMayReachEveryLimit() throws LoweringRefusal {
    // The numbers of the document, so that a changed constant fails here.
    int far = 33_554_432;
    int side = 4096;
    var line =
        SolvedExample.whole(
            new Form.Sweep(
                List.of(
                    new Anchor.At(new Position(far - 9, 2047, -far)),
                    new Anchor.At(new Position(far, 2047, -far))),
                List.of(0L, 0L),
                org.assemblyengine.extension.api.space.Path.Laying.WALKED,
                List.of(),
                List.of(),
                List.of(
                    new Key(
                        new Place.Station(9),
                        List.of(
                            new Section(-side, -side, side, SolvedExample.BEAM, Optional.empty()),
                            new Section(side, 0, SolvedExample.BEAM)))),
                List.of()));
    var cells =
        List.of(
            new SolvedCell(new Position(-far, -2048, far), null, SolvedExample.BEAM),
            new SolvedCell(new Position(far, 2047, -far), null, SolvedExample.BEAM));

    ByteBuffer file = SolvedWriter.write(1, SolvedExample.inputs(), null, line, cells);

    Solved solved = Solved.read(file, SolvedExample.ROLES, SolvedExample.inputs(), null);
    assertEquals(line.sweep(), solved.line().sweep());
    assertEquals(cells.get(1).at(), solved.cells().get(1).at());
  }

  // Inputs that have changed since the solve

  @Test
  void aChangeOfAnyOneInputMakesTheFileStale() {
    int inputs = SolvedExample.inputs().size();
    for (int changed = 0; changed < inputs; changed++) {
      assertEquals("stale_solution", refusal(inputsWith(changed)), "input " + changed);
    }
    assertEquals(
        "stale_solution",
        refusal(inputsOf(new SolvedInputs(new Name("bridge"), SolvedExample.digest(0x99)))));
    assertEquals(
        "stale_solution",
        refusal(inputsOf(new SolvedInputs(new Name("wall"), SolvedExample.digest(0x11)))));
  }

  /// The inputs of the example with another digest in one place.
  private static SolvedInputs inputsWith(int changed) {
    SolvedInputs example = SolvedExample.inputs();
    var inputs = new SolvedInputs(example.kind(), example.own());
    for (int i = 0; i < example.size(); i++) {
      ByteBuffer digest = i == changed ? SolvedExample.digest(0x99) : example.digest(i);
      inputs.with(example.member(i), example.index(i), digest);
    }
    return inputs;
  }

  /// The elements and files of the example added to inputs that differ in the structure itself.
  private static SolvedInputs inputsOf(SolvedInputs inputs) {
    SolvedInputs example = SolvedExample.inputs();
    for (int i = 0; i < example.size(); i++) {
      inputs.with(example.member(i), example.index(i), example.digest(i));
    }
    return inputs;
  }

  @Test
  void anInputAddedLeftOutOrMovedMakesTheFileStale() {
    var added = SolvedExample.inputs().with(new Name("crosses"), 2, SolvedExample.digest(0x77));
    var fewer =
        new SolvedInputs(new Name("bridge"), SolvedExample.digest(0x11))
            .with(new Name("type"), SolvedExample.digest(0x22));
    var renamed = inputsNaming(new Name("other"), 1);
    var moved = inputsNaming(new Name("type"), 2);

    for (var inputs : List.of(added, fewer, renamed, moved)) {
      assertEquals("stale_solution", refusal(inputs));
    }
  }

  /// The inputs of the example with another name for the first member and another place for the
  /// second crossing.
  private static SolvedInputs inputsNaming(Name type, int crossing) {
    return new SolvedInputs(new Name("bridge"), SolvedExample.digest(0x11))
        .with(type, SolvedExample.digest(0x22))
        .with(new Name("carries"), SolvedExample.digest(0x33))
        .with(new Name("crosses"), 0, SolvedExample.digest(0x44))
        .with(new Name("crosses"), crossing, SolvedExample.digest(0x55))
        .with(new Name("kit"), SolvedExample.digest(0x66));
  }

  @Test
  void aFormationOfAnotherSolveMakesTheFileStale() {
    ByteBuffer file = SolvedExample.write();
    byte[] other = bytes(SolvedExample.formation());
    other[8] = 1;

    for (var formation :
        new ByteBuffer[] {null, ByteBuffer.wrap(other), ByteBuffer.wrap(new byte[0])}) {
      var refusal =
          assertThrows(
              LoweringRefusal.class,
              () -> Solved.read(file, SolvedExample.ROLES, SolvedExample.inputs(), formation));
      assertEquals("stale_solution", refusal.getMessage());
    }
  }

  // Files that are damaged

  @Test
  void refusesAFileCutShortAnywhere() {
    byte[] file = bytes(SolvedExample.write());
    for (int length = 0; length < file.length; length++) {
      byte[] cut = Arrays.copyOf(file, length);
      assertTrue(refusal(cut).startsWith("Saved solution is damaged: "), "length " + length);
      if (length >= 8) assertThrows(LoweringRefusal.class, () -> read(sealed(cut)));
    }
  }

  /// A lowerer's unchecked exception stops the plan of the whole site, so whatever a byte is
  /// changed to, the reader either refuses the file or gives something that can be laid.
  @Test
  void neverFailsOnAChangedByte() {
    byte[] file = bytes(SolvedExample.write());
    for (int at = 0; at < file.length - 4; at++) {
      for (int value : new int[] {0, 1, 2, 5, 9, 0x2f, 0x7f, 0x80, 0xff}) {
        byte[] changed = file.clone();
        changed[at] = (byte) value;
        try {
          read(sealed(changed));
        } catch (LoweringRefusal expected) {
          assertTrue(!expected.getMessage().isEmpty());
        }
      }
    }
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          solver revision                | 0 |         0 | solver revision
          index in the member's list     | 0 |        -1 | input index
          height of the line             | 0 |     -2049 | height of the line
          height of the line             | 0 |      2048 | height of the line
          corners                        | 0 |         1 | fewer than two corners
          corner 0                       | 0 |  33554433 | x of a corner
          corner 0                       | 1 | -33554433 | z of a corner
          corner 0                       | 2 |         1 | radius is 1
          corner 1                       | 2 |        -1 | radius is -1
          corner 2                       | 0 |   1048700 | longer than 1048575 blocks
          stations of the line           | 0 |        38 | number of stations is 38
          stations of the line           | 0 |         0 | number of stations is 0
          first station of the structure | 0 |        -1 | structure's first station
          last station of the structure  | 0 |         3 | structure's last station
          last station of the structure  | 0 |        37 | structure's last station
          keys                           | 0 |         0 | no key
          key 0                          | 0 |         1 | at the start of the line
          key 1                          | 0 |         0 | station of a key is 0
          key 1                          | 0 |         3 | a key outside the structure
          key 3                          | 0 |        36 | the last key
          key 3                          | 0 |        37 | station of a key is 37
          across, up, to up              | 0 |      4097 | across of a section
          across, up, to up              | 1 |     -4097 | lowest cell of a section
          across, up, to up              | 2 |        -3 | highest cell of a section
          across, up, to up              | 2 |      4097 | highest cell of a section
          across, up, to up              | 3 |         6 | part of a section
          across, up, to up              | 4 |        -2 | name of a section
          slot 0                         | 1 |      4097 | across of a slot
          slot 0                         | 2 |     -4097 | height of a slot
          slot 0                         | 3 |         0 | spacing of a slot
          slot 0                         | 3 |         3 | but every is 3
          slot 0                         | 4 |         2 | no key has the section a slot follows
          station, x, z, y               | 0 |         0 | station of a point
          station, x, z, y               | 0 |        40 | station of a point
          station, x, z, y               | 3 |      2048 | y of a point
          from, name, across, up         | 0 |         2 | no key has the section of a brace's end
          from, name, across, up         | 1 |      4097 | across of a brace's end
          step, every, start             | 0 |  -1048577 | step of a brace
          step, every, start             | 1 |         0 | spacing of a brace
          step, every, start             | 2 |         3 | first station of a brace
          step, every, start             | 2 |        35 | first station of a brace
          support 0                      | 0 |        -1 | entry of a support
          support 0                      | 2 |         3 | planned station
          support 0                      | 2 |        35 | planned station
          support 1                      | 2 |         9 | out of order or repeated
          support 3                      | 0 |         0 | out of order or repeated
          stations from, to              | 0 |         3 | first station of a support
          stations from, to              | 1 |        35 | last station of a support
          stations from, to              | 2 |     -4097 | left side of a support
          stations from, to              | 3 |        -4 | right side of a support
          stations from, to              | 4 |     -2049 | base of a support
          stations from, to              | 5 |        59 | top of a support
          cell 0                         | 0 | -33554433 | x of a cell
          cell 0                         | 2 |     -2049 | y of a cell
          cell 0                         | 4 |        -1 | neither expects a block
          cell 2                         | 1 |       -21 | out of order or repeated
          cell 3                         | 2 |        60 | out of order or repeated
          support 3                      | 1 |         3 | nothing uses the name 4
          slot 0                         | 0 |         3 | before anything uses 2
          """)
  void refusesAFieldThatBreaksItsRule(String row, int field, int value, String message) {
    String refusal = refusal(changed(row, field, value));

    assertTrue(refusal.startsWith("Saved solution is damaged: "), refusal);
    assertTrue(refusal.contains(message), refusal);
  }

  @Test
  void refusesAByteThatBreaksItsRule() {
    var cases =
        Map.of(
            "formation, 1 for yes", 2,
            "part 0, spatial class", 6,
            "line, 1 for yes", 2,
            "facing: 1", 4,
            "side: 1", 3,
            "outcome", 3);
    cases.forEach((row, value) ->
        assertTrue(refusal(withBytes(row, 0, value.byteValue())).contains("which is not from")));

    // The left leg becomes a second right one.
    assertTrue(refusal(withBytes("side: 1", 0, (byte) 2)).contains("out of order or repeated"));
  }

  @Test
  void aTableHoldsAValueOnce() {
    assertTrue(refusal(withBytes("name 4", 0, token("chord"))).contains("a name comes twice"));

    byte[] one = {0, 0, 0, 1};
    byte[] two = {0, 0, 0, 2};
    byte[] none = new byte[4];
    byte[] part = {0, 1, 'a', 0, 0, 0, 0};
    byte[] states = cut("names", none, two, token("a"), none, token("a"), none);
    byte[] parts = cut("names", none, one, token("a"), none, two, part, part);
    assertTrue(refusal(states).contains("a block state comes twice"));
    assertTrue(refusal(parts).contains("a part comes twice"));
  }

  @Test
  void blockPropertiesAreInOrder() {
    assertTrue(refusal(withBytes("property: 4", 0, token("aaaa"))).contains("out of order"));
    assertTrue(refusal(withBytes("property: 4", 0, token("face"))).contains("out of order"));
  }

  @Test
  void aTableAndABlockStateHaveLimits() {
    byte[] room = new byte[400_000];
    byte[] names = cut("names", new byte[] {0, 1, 0, 1}, room);
    byte[] properties =
        cut(
            "names",
            new byte[4],
            new byte[] {0, 0, 0, 1},
            token("a"),
            new byte[] {0, 0, 0, 65},
            room);

    assertTrue(refusal(names).contains("which is not from 0 to 65536"));
    assertTrue(refusal(properties).contains("which is not from 0 to 64"));
  }

  /// A refusal takes 200 characters and fails on more, and a token has up to 255.
  @Test
  void refusesADamagedTokenOfAnyLength() {
    byte[] noName = token("0".repeat(255));
    byte[] property = token("a".repeat(255));
    byte[] one = {0, 0, 0, 1};
    byte[] two = {0, 0, 0, 2};

    for (byte[] file :
        List.of(
            cut("kind", noName),
            cut("member", noName),
            cut("names", one, noName),
            cut(
                "names",
                new byte[4],
                one,
                property,
                two,
                property,
                property,
                property,
                property))) {
      assertTrue(refusal(file).startsWith("Saved solution is damaged: "));
    }
  }

  @Test
  void refusesAFileOverTheLimitUnread() {
    String refusal = refusal(new byte[Solved.MAX_BYTES + 1]);

    assertTrue(refusal.contains("it holds 16777217 bytes, more than 16777216"), refusal);
  }

  @Test
  void refusesAChangedByteByTheChecksum() {
    byte[] file = bytes(SolvedExample.write());
    file[60] ^= 1;

    assertEquals("Saved solution is damaged: the checksum does not match.", refusal(file));
  }

  @Test
  void refusesAnotherVersionAndSaysWhatToDo() {
    byte[] file = bytes(SolvedExample.write());
    file[4] = 2;

    assertEquals(
        "Saved solution has format version 2, and this component reads version 1. Solve the"
            + " structure again, or install the component that solved it.",
        refusal(sealed(file)));
  }

  @Test
  void refusesDataAfterTheLastCell() {
    byte[] file = bytes(SolvedExample.write());

    assertTrue(refusal(sealed(Arrays.copyOf(file, file.length + 1))).contains("more data"));
  }

  // Solutions the format cannot hold

  private static String unwritable(SolvedLine line, List<SolvedCell> cells) {
    return assertThrows(
            IllegalArgumentException.class,
            () -> SolvedWriter.write(1, SolvedExample.inputs(), null, line, cells))
        .getMessage();
  }

  @Test
  void refusesToWriteACellTwice() {
    var cell = new SolvedCell(new Position(1, 2, 3), null, SolvedExample.BEAM);

    assertTrue(unwritable(null, List.of(cell, cell)).contains("1 2 3 is out of order or repeated"));
  }

  @Test
  void refusesToWriteWhatTheLowererCouldNotLay() {
    var nothing = new SolvedCell(new Position(1, 2, 3), null, null);
    var far = new SolvedCell(new Position(33_554_433, 2, 3), null, SolvedExample.BEAM);
    var firm = Part.earth(SolvedExample.ROLES[5], "a0", SolvedExample.STONE, Firmness.FIRM);
    var data =
        new Part(
            SolvedExample.ROLES[0], "b0", SolvedExample.STONE, Optional.empty(), Optional.of("{}"));
    Role otherBody = SolvedExample.role("other", SolvedExample.ROLES[0].spatialClass());

    assertTrue(unwritable(null, List.of(nothing)).contains("neither expects"));
    assertTrue(unwritable(null, List.of(far)).contains("x of a cell"));
    for (Part part : List.of(firm, data)) {
      assertTrue(
          unwritable(null, List.of(new SolvedCell(new Position(1, 2, 3), null, part)))
              .startsWith("This cannot be saved"));
    }
    assertTrue(
        unwritable(
                null,
                List.of(
                    new SolvedCell(new Position(1, 2, 3), null, SolvedExample.BEAM),
                    new SolvedCell(
                        new Position(2, 2, 3),
                        null,
                        Part.of(otherBody, "b0", SolvedExample.STONE))))
            .contains("a class has one role"));
  }

  @Test
  void refusesToWriteALineWithAnotherNumberOfStations() {
    SolvedLine line = SolvedExample.line();
    var wrong = new SolvedLine(38, 4, 34, line.sweep(), line.pointLists(), line.supports());

    assertTrue(unwritable(wrong, List.of()).contains("the line has 37 stations, not 38"));
  }

  @Test
  void refusesToWriteALineTheFormatLeavesNoRoomFor() {
    Form.Sweep sweep = SolvedExample.curvedLine().sweep();
    var walked = org.assemblyengine.extension.api.space.Path.Laying.WALKED;
    var segmented = org.assemblyengine.extension.api.space.Path.Laying.SEGMENTED;
    List<Section> beam = sweep.keys().getFirst().sections();
    List<Key> halfway = List.of(new Key(new Place.Fraction(new Rational(1, 2)), beam));
    List<Anchor> climbing = new ArrayList<>(sweep.path());
    climbing.set(2, new Anchor.At(new Position(30, 71, 30)));
    var loose = List.of(new Slot(new Name("lamps"), 0, 0, 1));

    var rules = new LinkedHashMap<String, Form.Sweep>();
    rules.put("a line is walked", sweep(sweep.path(), segmented, List.of(), sweep.keys()));
    rules.put("a line has keys", sweep(sweep.path(), walked, beam, List.of()));
    rules.put("a line has one height", sweep(climbing, walked, List.of(), sweep.keys()));
    rules.put("a key is at a station", sweep(sweep.path(), walked, List.of(), halfway));
    rules.forEach((rule, broken) -> {
      var line = new SolvedLine(61, 0, 60, broken, List.of(), List.of());
      String message = unwritable(line, List.of());
      assertTrue(message.contains(rule), message);
    });

    var slotted =
        new Form.Sweep(
            sweep.path(), sweep.radii(), walked, List.of(), loose, sweep.keys(), List.of());
    int stations = SolvedExample.curvedLine().stations();
    var noPoints = new SolvedLine(stations, 0, 1, slotted, List.of(), List.of());
    var follows = new SolvedLine(stations, 0, stations - 1, slotted, List.of(List.of()), List.of());
    assertTrue(unwritable(noPoints, List.of()).contains("each slot has a list of points"));
    assertTrue(unwritable(follows, List.of()).contains("a slot follows no section"));
  }

  @Test
  void refusesToWriteTwoSlotsWithOneName() {
    SolvedLine line = SolvedExample.line();
    Form.Sweep sweep = line.sweep();
    Slot slot = sweep.slots().getFirst();
    var twice =
        new Form.Sweep(
            sweep.path(),
            sweep.radii(),
            sweep.laying(),
            List.of(),
            List.of(slot, slot),
            sweep.keys(),
            sweep.braces());
    var points = List.of(line.points(0), line.points(0));

    String message =
        unwritable(new SolvedLine(37, 4, 34, twice, points, line.supports()), List.of());

    assertTrue(message.contains("two slots have one name"), message);
  }

  private static Form.Sweep sweep(
      List<Anchor> path,
      org.assemblyengine.extension.api.space.Path.Laying laying,
      List<Section> profile,
      List<Key> keys) {
    return new Form.Sweep(path, List.of(0L, 0L, 0L), laying, profile, List.of(), keys, List.of());
  }

  @Test
  void stopsBeforeAFileGrowsPastItsLimit() {
    var cells = new ArrayList<SolvedCell>();
    var part = Part.of(SolvedExample.ROLES[0], "b0", new BlockState("minecraft:stone", Map.of()));
    for (int i = 0; i <= Solved.MAX_BYTES / 20; i++) {
      cells.add(new SolvedCell(new Position(i, 0, 0), null, part));
    }

    var stop =
        assertThrows(
            SolvedWriter.TooLarge.class,
            () -> SolvedWriter.write(1, SolvedExample.inputs(), null, null, cells));

    assertTrue(stop.getMessage().contains("at most 16777216"), stop.getMessage());
  }
}
