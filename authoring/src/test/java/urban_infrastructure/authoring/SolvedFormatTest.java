package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.CRC32;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.lowering.Firmness;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SolvedLine;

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

  @Test
  void theDocumentExplainsEveryByteOfTheExample() throws IOException {
    String document = Files.readString(DOCUMENT);
    String table = document.split("```text\n", -1)[1].split("\n```", -1)[0];

    var explained = new StringBuilder();
    for (String row : table.split("\n", -1)) {
      explained.append(row.split(" {2,}", 2)[0]);
    }

    assertArrayEquals(hex(Files.readString(example(Solved.VERSION))), hex(explained.toString()));
  }

  @Test
  void readsBackWhatWasWritten() throws LoweringRefusal {
    Solved solved = read(bytes(SolvedExample.write()));

    SolvedLine line = solved.line();
    assertEquals(SolvedExample.REVISION, solved.revision());
    assertEquals(SolvedExample.line().sweep(), line.sweep());
    assertEquals(12, line.hostStation());
    assertEquals(new Position(104, 72, -22), line.points(0).get(1).at());
    assertEquals("no_bearing", line.supports().get(1).reason());
    assertEquals(58, line.supports().get(1).base());

    // The cells come sorted by x, then z, then y, whatever order they were given in.
    List<SolvedCell> cells = solved.cells();
    assertEquals(new Position(101, 69, -23), cells.get(0).at());
    assertNull(cells.get(0).expected());
    assertEquals(SolvedExample.GROUND, cells.get(1).part());
    assertEquals(SolvedExample.BRICKS, cells.get(1).expected());
    assertNull(cells.get(2).part());
    assertEquals("minecraft:oak_leaves", cells.get(2).expected().block());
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
  void theOrderCellsWereFoundInLeavesNoTrace() {
    var reversed = new ArrayList<>(SolvedExample.cells());
    Collections.reverse(reversed);

    ByteBuffer file =
        SolvedWriter.write(
            SolvedExample.REVISION,
            SolvedExample.inputs(),
            SolvedExample.formation(),
            SolvedExample.line(),
            reversed);

    assertArrayEquals(bytes(SolvedExample.write()), bytes(file));
  }

  @Test
  void aStructureMayHaveNoLineAndNoFormation() throws LoweringRefusal {
    var inputs = new SolvedInputs(new Name("fixtures"), SolvedExample.digest(1));

    ByteBuffer file = SolvedWriter.write(1, inputs, null, null, SolvedExample.cells());

    Solved solved = Solved.read(file, SolvedExample.ROLES, inputs, null);
    assertNull(solved.line());
    assertEquals(3, solved.cells().size());
  }

  @Test
  void aCurvedLineKeepsItsRadii() throws LoweringRefusal {
    SolvedLine line = SolvedExample.curvedLine();

    ByteBuffer file = SolvedWriter.write(1, SolvedExample.inputs(), null, line, List.of());

    Solved solved = Solved.read(file, SolvedExample.ROLES, SolvedExample.inputs(), null);
    assertEquals(line.sweep(), solved.line().sweep());
    assertEquals(SolvedLine.NO_HOST, solved.line().hostStation());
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
    var renamed =
        new SolvedInputs(new Name("bridge"), SolvedExample.digest(0x11))
            .with(new Name("other"), SolvedExample.digest(0x22))
            .with(new Name("carries"), SolvedExample.digest(0x33))
            .with(new Name("crosses"), 0, SolvedExample.digest(0x44))
            .with(new Name("crosses"), 2, SolvedExample.digest(0x55))
            .with(new Name("kit"), SolvedExample.digest(0x66));

    for (var inputs : List.of(added, fewer, renamed)) {
      assertEquals("stale_solution", refusal(inputs));
    }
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
    var far = new SolvedCell(new Position(40_000_000, 2, 3), null, SolvedExample.BEAM);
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
    var wrong = new SolvedLine(12, 11, line.sweep(), line.pointLists(), line.supports());

    assertTrue(unwritable(wrong, List.of()).contains("the line has 10 stations, not 11"));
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
