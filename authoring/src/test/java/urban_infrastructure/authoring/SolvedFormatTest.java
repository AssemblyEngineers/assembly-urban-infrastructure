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
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.zip.CRC32;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.RoleName;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Firmness;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import urban_infrastructure.HostSlots;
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

  /// A structure without open water has the bytes that it had before version 6.
  @Test
  void writesAFileWithoutAPartOfTheEnvelopeClassAsBefore() throws Exception {
    byte[] before = hex(Files.readString(example(Solved.WITHOUT_ENVELOPE)));

    assertArrayEquals(before, bytes(SolvedExample.writeDry()));
    assertEquals(SolvedExample.dryCells().size(), read(before).cells().size());
  }

  @Test
  void aFileOfVersion5HasNoPartOfTheEnvelopeClass() {
    byte[] file = bytes(SolvedExample.write());
    file[4] = Solved.WITHOUT_ENVELOPE;

    assertTrue(refusal(sealed(file)).contains("the spatial class is 6, which is not from 0 to 5"));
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
    Form.Sweep written = SolvedExample.line().sweep();
    assertEquals(written.path(), line.sweep().path());
    assertEquals(written.radii(), line.sweep().radii());
    assertEquals(written.keys(), line.sweep().keys());
    assertEquals(written.braces(), line.sweep().braces());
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
    SolvedSupport left = line.supports().get(3);
    assertEquals(SolvedSupport.SKIPPED, left.outcome());
    assertEquals(SolvedSupport.RIGHT, left.side());

    // The cells come sorted by x, then z, then y, whatever order they were given in.
    List<SolvedCell> cells = solved.cells();
    assertEquals(
        List.of(
            new Position(101, 69, -23),
            new Position(103, 66, -20),
            new Position(103, 60, -19),
            new Position(103, 61, -19),
            new Position(105, 62, -19)),
        cells.stream().map(SolvedCell::at).toList());
    assertEquals(SolvedExample.LAMP, cells.get(0).part());
    assertNull(cells.get(0).expected());
    assertEquals("minecraft:oak_leaves", cells.get(1).expected().block());
    assertNull(cells.get(1).part());
    assertEquals(SolvedExample.GROUND, cells.get(3).part());
    assertEquals(SolvedExample.BRICKS, cells.get(3).expected());
    assertEquals(SolvedExample.WATER, cells.get(4).part());
    assertNull(cells.get(4).expected());
    assertEquals(SolvedExample.carried(), solved.carried());

    // The slot with no place left has its name, and the lowerer lays the other one alone.
    assertEquals(written.slots(), line.slots());
    assertEquals(List.of(written.slots().getFirst()), line.sweep().slots());
    assertEquals(List.of(), line.points(1));
    assertEquals(
        Optional.of(
            List.of(run(101, 111, 70, -21), run(101, 105, 70, -19), run(107, 111, 70, -19))),
        line.lanes());
  }

  private static Box run(int first, int last, int y, int z) {
    return new Box(new Position(first, y, z), new Position(last, y, z));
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
            solved.cells(),
            solved.carried(),
            SolvedExample.drawing());

    assertArrayEquals(file, bytes(again));
  }

  @Test
  void theOrderCellsSupportsAndBoxesWereFoundInLeavesNoTrace() {
    SolvedLine line = SolvedExample.line();
    var lanes = new ArrayList<Position>(SolvedExample.lanes());
    Collections.reverse(lanes);
    var backwards =
        SolvedWriter.withLanes(
            new SolvedLine(
                37, 4, 34, line.sweep(), line.pointLists(), SolvedExample.supports().reversed()),
            new LinkedHashSet<>(lanes));

    ByteBuffer file =
        SolvedWriter.write(
            SolvedExample.REVISION,
            SolvedExample.inputs(),
            SolvedExample.formation(),
            backwards,
            SolvedExample.cells().reversed(),
            SolvedExample.carried().reversed(),
            reversed(SolvedExample.drawing()));

    assertArrayEquals(bytes(SolvedExample.write()), bytes(file));
  }

  @Test
  void aStructureMayHaveNoLineAndNoFormation() throws LoweringRefusal {
    var inputs = new SolvedInputs(new Name("fixtures"), SolvedExample.digest(1));

    ByteBuffer file = SolvedWriter.write(1, inputs, null, null, SolvedExample.cells());

    Solved solved = Solved.read(file, SolvedExample.ROLES, inputs, null);
    assertNull(solved.line());
    assertEquals(SolvedExample.cells().size(), solved.cells().size());
  }

  @Test
  void aCurvedLineKeepsItsRadii() throws LoweringRefusal {
    SolvedLine line = SolvedExample.curvedLine();

    ByteBuffer file =
        SolvedWriter.write(1, SolvedExample.inputs(), null, line, List.of(), List.of());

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
    var whole = List.of(new Box(new Position(-far, -2048, -far), new Position(far, 2047, far)));

    var lanes = Set.of(new Position(-far, -2048, -far), new Position(far, 2047, far));
    SolvedLine laned = SolvedWriter.withLanes(line, lanes);

    ByteBuffer file = SolvedWriter.write(1, SolvedExample.inputs(), null, laned, cells, whole);

    Solved solved = Solved.read(file, SolvedExample.ROLES, SolvedExample.inputs(), null);
    assertEquals(line.sweep(), solved.line().sweep());
    assertEquals(laned.lanes(), solved.line().lanes());
    assertEquals(cells.get(1).at(), solved.cells().get(1).at());
    assertEquals(whole, solved.carried());
  }

  /// A second component has a role of its own for every class.
  private static ArrayList<Role> callerRoles() {
    var roles = new ArrayList<Role>();
    for (Role role : SolvedExample.ROLES) {
      roles.add(
          new Role(
              new RoleName("caller:" + role.spatialClass().text()),
              role.spatialClass(),
              Scope.UNSCOPED,
              role.runningWater()));
    }
    return roles;
  }

  @Test
  void readsTheSameSweepAndLooseCellsInAnotherComponentsRoles() throws LoweringRefusal {
    var site = BridgeSite.straight("std_piers", 40).valley(40);
    var file = site.solved().data();
    var roles = callerRoles();
    var expectedRoles = List.copyOf(roles);

    var original = HostSlots.read(file);
    var projected = HostSlots.read(file, roles);
    roles.clear();
    var expected = (Lowered) BridgeSite.lower(original.forms());
    var actual = (Lowered) BridgeSite.lower(projected.forms());

    assertTrue(expected.cells().size() > original.cells().size());
    assertEquals(expected.cells().keySet(), actual.cells().keySet());
    assertEquals(original.cleared(), projected.cleared());
    assertEquals(original.waterway(), projected.waterway());
    assertEquals(original.slots(), projected.slots());
    for (var entry : expected.cells().entrySet()) {
      var cell = actual.cells().get(entry.getKey());
      assertEquals(entry.getValue().state(), cell.state());
      var part = cell.part().orElseThrow();
      assertEquals(
          entry.getValue().part().orElseThrow().role().spatialClass(), part.role().spatialClass());
      assertTrue(expectedRoles.contains(part.role()));
    }
  }

  @Test
  void readsIndividualWaterwayCellsWithoutAnEnvelopeRole() throws LoweringRefusal {
    var file = SolvedExample.write();
    var roles = callerRoles();
    roles.remove(6);

    var host = HostSlots.read(file, roles);

    assertEquals(List.of(new Position(105, 62, -19)), host.waterway());
    assertEquals(HostSlots.read(file, callerRoles()).forms(), host.forms());
    assertEquals(HostSlots.read(file, callerRoles()).line().sweep(), host.line().sweep());
    assertTrue(host.cells().stream().noneMatch(cell -> host.waterway().contains(cell.at())));
  }

  @Test
  void refusesAHostWithNoRoleForItsGround() {
    var roles = callerRoles();
    roles.remove(5);

    var missing =
        assertThrows(LoweringRefusal.class, () -> HostSlots.read(SolvedExample.write(), roles));

    assertEquals(
        "The saved solution has a part of class earth, and the caller gives no role for it.",
        missing.getMessage());
  }

  @Test
  void refusesTwoHostRolesOfOneClass() {
    var roles = callerRoles();
    roles.add(SolvedExample.role("other", SpatialClass.SURFACE));

    assertThrows(IllegalStateException.class, () -> HostSlots.read(SolvedExample.write(), roles));
  }

  @Test
  void needsTheCallersEnvelopeRoleForASweptSection() throws LoweringRefusal {
    var line = SolvedExample.curvedLine().sweep();
    var keys =
        List.of(new Key(new Place.Station(0), List.of(new Section(0, 0, SolvedExample.WATER))));
    var sweep =
        new Form.Sweep(
            line.path(), line.radii(), line.laying(), List.of(), List.of(), keys, List.of());
    var file =
        SolvedWriter.write(
            1,
            new SolvedInputs(new Name("bridge"), SolvedExample.digest(1)),
            null,
            SolvedExample.whole(sweep),
            List.of());
    var roles = callerRoles();

    var host = HostSlots.read(file, roles);
    var lowered = (Lowered) BridgeSite.lower(host.forms());

    assertTrue(!lowered.cells().isEmpty());
    for (var cell : lowered.cells().values()) {
      assertEquals(roles.get(6), cell.part().orElseThrow().role());
    }
    refusesSweepWithoutEnvelope(file);
  }

  @Test
  void needsTheCallersEnvelopeRoleForBracePartsAndJoints() throws LoweringRefusal {
    var line = SolvedExample.line().sweep();
    var brace = line.braces().getFirst();
    var water =
        new Brace.Parts(
            SolvedExample.BEAM, SolvedExample.BEAM, SolvedExample.BEAM, SolvedExample.WATER);
    for (boolean joint : List.of(false, true)) {
      var changed =
          new Brace(
              brace.from(),
              brace.to(),
              brace.step(),
              brace.every(),
              brace.start(),
              joint ? brace.parts() : water,
              joint ? Optional.of(water) : Optional.empty());
      var sweep =
          new Form.Sweep(
              line.path(),
              line.radii(),
              line.laying(),
              List.of(),
              List.of(),
              line.keys(),
              List.of(changed));
      var file =
          SolvedWriter.write(
              1,
              new SolvedInputs(new Name("bridge"), SolvedExample.digest(1)),
              null,
              SolvedExample.whole(sweep),
              List.of());
      var roles = callerRoles();

      var actual = HostSlots.read(file, roles).line().sweep().braces().getFirst();

      assertEquals(
          roles.get(6), (joint ? actual.joints().orElseThrow() : actual.parts()).steep().role());
      refusesSweepWithoutEnvelope(file);
    }
  }

  private static void refusesSweepWithoutEnvelope(ByteBuffer file) {
    var roles = callerRoles();
    roles.remove(6);

    var missing = assertThrows(LoweringRefusal.class, () -> HostSlots.read(file, roles));

    assertEquals(
        "The saved solution has a part of class envelope, and the caller gives no role for it.",
        missing.getMessage());
  }

  // The roles a kind gives the reader

  @Test
  void takesTheRolesInAnyOrderAndPlacesEachByItsClass() throws LoweringRefusal {
    var turned = new ArrayList<Role>(SolvedExample.ROLES);
    Collections.reverse(turned);
    ByteBuffer file = SolvedExample.write();

    Solved solved = readWith(file, turned);

    Solved inOrder = readWith(file, SolvedExample.ROLES);
    assertEquals(inOrder.line().sweep(), solved.line().sweep());
    assertEquals(
        inOrder.cells().stream().map(SolvedCell::part).toList(),
        solved.cells().stream().map(SolvedCell::part).toList());
  }

  @Test
  void refusesTwoRolesOfOneClassAndNamesBoth() {
    var roles = new ArrayList<Role>(SolvedExample.ROLES);
    roles.add(SolvedExample.role("other", SpatialClass.SURFACE));

    var mistake =
        assertThrows(IllegalStateException.class, () -> readWith(SolvedExample.write(), roles));

    assertEquals(
        "two roles of one class: urban_infrastructure:surface and urban_infrastructure:other",
        mistake.getMessage());
  }

  @Test
  void refusesOpenWaterForAKindThatOwnsNoRoleForIt() {
    var roles = new ArrayList<Role>(SolvedExample.ROLES);
    roles.remove(6);

    var refusal = assertThrows(LoweringRefusal.class, () -> readWith(SolvedExample.write(), roles));

    assertTrue(refusal.getMessage().startsWith("The Saved solution has a part of class 6,"));
  }

  private static Solved readWith(ByteBuffer file, List<Role> roles) throws LoweringRefusal {
    return Solved.read(file, roles, SolvedExample.inputs(), SolvedExample.formation());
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

    ByteBuffer without =
        SolvedWriter.write(1, SolvedExample.inputs(), null, null, List.of(), List.of());
    assertEquals("stale_solution", refusal(bytes(without)));
  }

  // Files that are no file of this version, or a damaged one

  @Test
  void refusesAFileCutShortAnywhere() {
    byte[] file = bytes(SolvedExample.write());
    for (int length = 0; length < file.length; length++) {
      byte[] cut = Arrays.copyOf(file, length);
      assertEquals("stale_solution", refusal(cut), "length " + length);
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
          slot 1                         | 4 |         2 | no key has the section a slot follows
          slot 1                         | 4 |        -2 | section a slot follows is -2
          station, x, z, y               | 0 |         0 | station of a point
          station, x, z, y               | 0 |        40 | station of a point
          station, x, z, y: 16           | 0 |         8 | station of a point
          station, x, z, y               | 3 |      2048 | y of a point
          from, name, across, up         | 0 |         2 | no key has the section of a brace's end
          from, name, across, up         | 1 |      4097 | across of a brace's end
          step, every, start             | 0 |  -1048577 | step of a brace
          step, every, start             | 0 |   1048577 | step of a brace
          step, every, start             | 1 |         0 | spacing of a brace
          step, every, start             | 2 |         3 | first station of a brace
          step, every, start             | 2 |        35 | first station of a brace
          support 0                      | 0 |        -1 | entry of a support
          support 0                      | 2 |         3 | planned station
          support 0                      | 2 |        35 | planned station
          support 1                      | 2 |         9 | out of order or repeated
          support 4                      | 0 |         0 | out of order or repeated
          stations from, to              | 0 |         3 | first station of a support
          stations from, to              | 1 |        35 | last station of a support
          stations from, to              | 2 |     -4097 | left side of a support
          stations from, to              | 3 |        -4 | right side of a support
          stations from, to              | 3 |      4097 | right side of a support
          stations from, to              | 4 |     -2049 | base of a support
          stations from, to              | 5 |        59 | top of a support
          joints flat, gentle, diagonal  | 0 |        99 | flat joint of a brace
          cell 0                         | 0 | -33554433 | x of a cell
          cell 0                         | 2 |     -2049 | y of a cell
          cell 0                         | 4 |        -1 | neither expects a block
          cell 2                         | 1 |       -21 | out of order or repeated
          cell 3                         | 2 |        60 | out of order or repeated
          box 0                          | 0 | -33554433 | x of a carried box
          box 0                          | 1 |  33554433 | z of a carried box
          box 0                          | 2 |      2048 | y of a carried box
          box 0                          | 3 |       103 | a carried box ends before it begins
          box 0                          | 4 |       -22 | a carried box ends before it begins
          box 0                          | 5 |        69 | a carried box ends before it begins
          box 1                          | 0 |       103 | a carried box is out of order or repeated
          box 2                          | 0 |       104 | a carried box is out of order or repeated
          carried boxes                  | 0 |       100 | number of carried boxes is 100
          carried boxes                  | 0 |        -1 | number of carried boxes is -1
          carried boxes                  | 0 |         2 | has 1079 bytes and says 1055
          support 4                      | 1 |         4 | nothing uses the name 5
          slot 0                         | 0 |         3 | before anything uses 2
          lanes:                         | 0 |        -1 | number of lanes is -1
          lanes:                         | 0 |    100000 | number of lanes is 100000
          lane 0                         | 0 | -33554433 | z of a lane
          lane 0                         | 1 | -33554433 | first x of a lane
          lane 0                         | 2 |  33554433 | last x of a lane
          lane 0                         | 3 |     -2049 | y of a lane
          lane 0                         | 3 |      2048 | y of a lane
          lane 0                         | 2 |       100 | a lane ends before it begins
          lane 1                         | 0 |       -22 | a lane is out of order
          lane 2                         | 1 |       100 | a lane is out of order
          lane 2                         | 1 |       101 | two lanes share a column
          lane 2                         | 1 |       105 | two lanes share a column
          lane 2                         | 1 |       106 | two lanes that touch have one height
          """)
  void refusesAFieldThatBreaksItsRule(String row, int field, int value, String message) {
    String refusal = refusal(changed(row, field, value));

    assertTrue(refusal.startsWith("Saved solution is damaged: "), refusal);
    assertTrue(refusal.contains(message), refusal);
    assertTrue(refusal.endsWith(" Delete it and solve again."), refusal);
  }

  @Test
  void refusesAByteThatBreaksItsRule() {
    var cases =
        Map.of(
            "formation, 1 for yes", 2,
            "part 0, spatial class", 7,
            "line, 1 for yes", 2,
            "lanes, 1 for yes", 2,
            "facing: 1", 4,
            "side: 1", 3,
            "outcome", 3,
            "joints, 1 for yes", 2);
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
    byte[] room = new byte[500_000];
    byte[] tooMany = {0, 1, 0, 1};
    byte[] none = new byte[4];
    byte[] properties =
        cut(
            "names",
            new byte[4],
            new byte[] {0, 0, 0, 1},
            token("a"),
            new byte[] {0, 0, 0, 65},
            room);

    for (byte[] table :
        List.of(
            cut("names", tooMany, room),
            cut("names", none, tooMany, room),
            cut("names", none, none, tooMany, room))) {
      assertTrue(refusal(table).contains("which is not from 0 to 65536"));
    }
    assertTrue(refusal(properties).contains("which is not from 0 to 64"));
  }

  @Test
  void aTableHoldsNothingThatIsNotUsed() {
    byte[] one = {0, 0, 0, 1};
    byte[] none = new byte[4];
    byte[] part = {0, 1, 'a', 0, 0, 0, 0};
    byte[] noLine = new byte[1];
    byte[] state = cut("names", none, one, token("a"), none, none, noLine, none, none, none);
    byte[] unusedPart =
        cut("names", none, one, token("a"), none, one, part, noLine, none, none, none);

    assertTrue(refusal(state).contains("nothing uses the block state 0"));
    assertTrue(refusal(unusedPart).contains("nothing uses the part 0"));
  }

  @Test
  void aTokenHasOnlyItsAlphabet() {
    for (String row : List.of("block 1", "property: 6", "value: 5", "tag", "reason")) {
      for (char other : " ,;@AZ[`{\u007f".toCharArray()) {
        String refusal = refusal(withBytes(row, 1, (byte) other));
        assertTrue(refusal.contains("a character it may not have"), row + ": " + refusal);
      }
    }

    byte[] all = token("abcdefghijklmnopqrstuvwxyz0123456789_:./-");
    byte[] none = new byte[4];
    byte[] file =
        cut("names", none, new byte[] {0, 0, 0, 1}, all, none, none, new byte[1], none, none, none);
    assertTrue(refusal(file).contains("nothing uses the block state 0"));
  }

  @Test
  void refusesAPartOfAClassTheKindNeverUses() {
    var roles = new ArrayList<Role>(SolvedExample.ROLES);
    roles.remove(4);

    var refusal =
        assertThrows(
            LoweringRefusal.class,
            () ->
                Solved.read(
                    SolvedExample.write(),
                    roles,
                    SolvedExample.inputs(),
                    SolvedExample.formation()));

    assertEquals(
        "The Saved solution has a part of class 4, and this kind owns no role of that class. Its"
            + " component has to give Solved.read one.",
        refusal.getMessage());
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

  /// The Engine runs no solver on the site while a lowerer refuses in words of its own, so a file
  /// that only a new solve can replace is refused as a stale one.
  @Test
  void bytesThatAreNoFileOfThisVersionAreSolvedAgain() {
    byte[] merged = bytes(SolvedExample.write());
    merged[60] ^= 1;
    byte[] otherMagic = bytes(SolvedExample.write());
    otherMagic[3] = 'X';
    byte[] newer = bytes(SolvedExample.write());
    newer[4] = Solved.VERSION + 1;
    // Without a look at its size, this one would be refused for the data after its last cell.
    byte[] tooLarge = Arrays.copyOf(bytes(SolvedExample.write()), Solved.MAX_BYTES + 1);

    for (byte[] file : List.of(merged, sealed(otherMagic), sealed(newer), sealed(tooLarge))) {
      assertEquals("stale_solution", refusal(file));
    }
  }

  @Test
  void aFileOfAnEarlierVersionIsSolvedAgain() throws IOException {
    for (int version = 1; version < Solved.WITHOUT_ENVELOPE; version++) {
      assertEquals("stale_solution", refusal(hex(Files.readString(example(version)))));
    }
  }

  @Test
  void refusesAByteAfterTheLengthOfTheDrawing() {
    byte[] file = bytes(SolvedExample.write());

    String message = refusal(sealed(Arrays.copyOf(file, file.length + 1)));

    assertTrue(message.contains("the drawing section has"), message);
  }

  // The drawing section

  @Test
  void refusesASectionWithAByteAfterItsLastList() {
    byte[] longer = ByteBuffer.allocate(4).putInt(1056).array();

    String message = refusal(cut("length of the drawing section", new byte[1], longer));

    assertTrue(message.contains("the drawing section is not as long as it says"), message);
  }

  /// A mark of a kind that the reader does not know is passed over whole, so what it holds is not
  /// held to the rules of a support.
  @Test
  void doesNotReadWhatAMarkOfAnUnknownKindHolds() throws LoweringRefusal {
    byte[] file = withBytes("string 3", 1, "suppert".getBytes(StandardCharsets.US_ASCII));
    int side = offset("station, planned station, x, z: 6, 6") + 16;
    file[side] = 3;

    Solved solved = read(sealed(file));

    assertEquals(SolvedExample.cells().size(), solved.cells().size());
  }

  private static SolvedDrawing reversed(SolvedDrawing drawing) {
    return new SolvedDrawing(
        drawing.first(),
        drawing.stations(),
        drawing.tracks().reversed(),
        drawing.marks().reversed(),
        drawing.bands().reversed(),
        drawing.lines().reversed());
  }

  /// The number of bytes in the example before the length of its drawing section.
  private static int drawingEnd() {
    return offset("length of the drawing section");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          length of the drawing section | 0 | 1054 | has 1055 bytes and says 1054
          length of the drawing section | 0 | 1056 | has 1055 bytes and says 1056
          length of the drawing section | 0 | -1 | has 1055 bytes and says -1
          strings of the drawing | 0 | 65537 | strings of the drawing
          first station: | 0 | 3 | stations of the drawing are not those of the structure
          first station: | 0 | -1 | first station of the drawing is -1
          stations: 31 | 0 | 30 | stations of the drawing are not those of the structure
          stations 4 to 7 | 0 | 33554433 | x of a station is 33554433
          stations 4 to 7 | 1 | -33554433 | z of a station is -33554433
          tracks: 3 | 0 | 17 | tracks
          kind: string 0, deck_top | 0 | 10 | kind of a track is 10
          kind: string 1, ground | 0 | 0 | two tracks have one kind
          length: 124 | 0 | 128 | a track is not as long as it says
          length: 124 | 0 | 100000 | length of a track is 100000
          heights of stations 4 to 11: 70 | 0 | 2048 | a height of a track is 2048
          heights of stations 4 to 11: 70 | 0 | -2049 | a height of a track is -2049
          marks: 5 | 0 | 65537 | marks
          mark 0, kind | 0 | -1 | kind of a mark is -1
          station, planned station, x, z: 6, 6 | 0 | 3 | station of a mark is 3
          station, planned station, x, z: 6, 6 | 1 | 35 | planned station of a mark is 35
          station, planned station, x, z: 6, 6 | 2 | 33554433 | x of a mark is 33554433
          reason: none | 0 | 4 | has a reason exactly when
          reason: string 4, no_bearing | 0 | -1 | has a reason exactly when
          reason: string 4, no_bearing | 0 | 10 | reason of a mark is 10
          lowest and highest block: 59 | 0 | -2049 | lowest block of a mark is -2049
          lowest and highest block: 59 | 1 | 58 | highest block of a mark is 58
          bands: 2 | 0 | 4097 | bands
          name: string 7, lane | 0 | 10 | name of a band is 10
          first and last station: 20, 24 | 0 | 35 | first station of a band is 35
          first and last station: 20, 24 | 1 | 19 | last station of a band is 19
          height of its surface: 60 | 0 | 2048 | surface of a band is 2048
          clear height asked and found: 4, 7 | 0 | 4096 | clear height asked is 4096
          clear height asked and found: 4, 7 | 1 | -1 | clear height found is -1
          lines: 2 | 0 | 4097 | lines
          positions: 2 | 0 | 1 | number of positions of a line is 1
          positions: 2 | 0 | 4097 | number of positions of a line is 4097
          x, z, y: 102, -14, 68 | 0 | 33554434 | x of a position is 33554434
          x, z, y: 102, -14, 68 | 2 | 2049 | y of a position is 2049
          """)
  void refusesADrawingThatIsWrong(String row, int field, int value, String says) {
    String message = refusal(changed(row, field, value));

    assertTrue(message.contains(says), message);
  }

  /// The side and the outcome of a mark are the two bytes after its four integers.
  @ParameterizedTest
  @CsvSource({"16, side of a mark", "17, outcome of a mark"})
  void refusesAMarkOfNoSideOrOutcome(int field, String says) {
    byte[] file = withBytes("station, planned station, x, z: 6, 6", field, (byte) 3);

    String message = refusal(file);

    assertTrue(message.contains(says), message);
  }

  @Test
  void refusesAWordThatComesTwiceInTheDrawing() {
    // "road" takes the place of "lane", which has as many characters.
    byte[] road = "road".getBytes(StandardCharsets.US_ASCII);

    String message = refusal(withBytes("string 7", 1, road));

    assertTrue(message.contains("a string of the drawing comes twice"), message);
  }

  @Test
  void takesTheCornersThatReachOnePastTheRangeOfABlock() throws LoweringRefusal {
    read(changed("x, z, y: 102, -14, 68", 0, 33_554_433));
    read(changed("x, z, y: 102, -14, 68", 2, 2048));
  }

  /// A letter of a kind's name is changed, so that the reader does not know it.
  @ParameterizedTest
  @CsvSource({"string 3, suppert", "string 6, raid", "string 9, fade"})
  void passesOverAnEntryOfAKindItDoesNotKnow(String row, String unknown) throws LoweringRefusal {
    byte[] name = unknown.getBytes(StandardCharsets.US_ASCII);

    Solved solved = read(withBytes(row, 1, name));

    assertEquals(SolvedExample.cells().size(), solved.cells().size());
  }

  @Test
  void aStructureWithNothingToDrawHasASectionOfNoBytes() throws LoweringRefusal {
    byte[] drawn = bytes(SolvedExample.write());
    byte[] file = bytes(SolvedExample.write(SolvedDrawing.NONE));

    assertEquals(drawingEnd() - 1055 + 8, file.length);
    assertEquals(0, ByteBuffer.wrap(file).getInt(file.length - 8));
    assertArrayEquals(Arrays.copyOf(drawn, file.length - 8), Arrays.copyOf(file, file.length - 8));
    assertEquals(SolvedExample.cells().size(), read(file).cells().size());
  }

  /// A section of seven empty lists, which should have no bytes instead.
  @Test
  void refusesASectionThatHoldsNothing() {
    var section = ByteBuffer.allocate(28 + 4).putInt(24, 0).putInt(28, 28);
    var inputs = new SolvedInputs(new Name("fixtures"), SolvedExample.digest(1));
    byte[] bare = bytes(SolvedWriter.write(1, inputs, null, null, List.of()));
    var file = Arrays.copyOf(bare, bare.length - 8 + 28 + 4 + 4);
    System.arraycopy(section.array(), 0, file, bare.length - 8, 32);

    var refused =
        assertThrows(
            LoweringRefusal.class,
            () -> Solved.read(ByteBuffer.wrap(sealed(file)), SolvedExample.ROLES, inputs, null));

    assertTrue(refused.getMessage().contains("holds nothing"), refused.getMessage());
  }

  @Test
  void refusesToWriteADrawingThatTheReaderWouldRefuse() {
    SolvedDrawing drawing = SolvedExample.drawing();
    var shifted =
        new SolvedDrawing(
            5,
            drawing.stations(),
            drawing.tracks(),
            drawing.marks(),
            drawing.bands(),
            drawing.lines());

    var refused = assertThrows(IllegalArgumentException.class, () -> SolvedExample.write(shifted));

    assertTrue(refused.getMessage().contains("not those of the structure"));
  }

  @Test
  void refusesToWriteATrackWithoutAHeightForEachStation() {
    var refused =
        assertThrows(
            IllegalArgumentException.class,
            () -> SolvedExample.write(withTracks(List.of(track("ground", 30)))));

    assertTrue(refused.getMessage().contains("a height for each station"));
  }

  // The drawing never stops a solve

  @Test
  void leavesOutTheTracksPastTheLimit() {
    var tracks = new ArrayList<SolvedDrawing.Track>();
    for (int i = 0; i <= Solved.MAX_TRACKS; i++) {
      tracks.add(track("t" + (char) ('a' + i), 31));
    }

    assertEquals(Solved.MAX_TRACKS, DrawnSolve.of(written(withTracks(tracks))).tracks().size());
  }

  @Test
  void keepsTheBandsWithTheLeastRoomToSpare() {
    SolvedDrawing drawing = SolvedExample.drawing();
    var bands = new ArrayList<SolvedDrawing.Band>();
    for (int i = 0; i < Solved.MAX_BANDS; i++) {
      bands.add(new SolvedDrawing.Band("water", Optional.empty(), 4, 4, 61, 6, 9));
    }
    var tight = new SolvedDrawing.Band("water", Optional.empty(), 34, 34, 61, 6, 6);
    bands.add(tight);

    List<SolvedDrawing.Band> kept =
        DrawnSolve.of(written(withLists(drawing, drawing.marks(), bands, drawing.lines()))).bands();

    assertEquals(Solved.MAX_BANDS, kept.size());
    assertEquals(tight, kept.getLast());
  }

  @Test
  void keepsTheSupportsThatWereMovedOrLeftOut() {
    SolvedDrawing drawing = SolvedExample.drawing();
    var marks = new ArrayList<SolvedDrawing.Mark>();
    for (int i = 0; i < Solved.MAX_MARKS; i++) {
      marks.add(new SolvedDrawing.Mark("support", 6, 6, i, 0, 0, SolvedSupport.PLACED, "", 59, 90));
    }
    marks.add(
        new SolvedDrawing.Mark("support", 34, 33, 0, 0, 0, SolvedSupport.MOVED, "keep", 59, 90));
    marks.add(
        new SolvedDrawing.Mark("support", 34, 34, 0, 0, 0, SolvedSupport.SKIPPED, "keep", 0, 0));

    List<SolvedDrawing.Mark> kept =
        DrawnSolve.of(written(withLists(drawing, marks, drawing.bands(), drawing.lines()))).marks();

    assertEquals(Solved.MAX_MARKS, kept.size());
    assertEquals(
        marks.subList(Solved.MAX_MARKS, marks.size()), kept.subList(kept.size() - 2, kept.size()));
  }

  @Test
  void leavesOutTheLinesPastTheLimitAndOneTooLongToHold() {
    SolvedDrawing drawing = SolvedExample.drawing();
    var lines = new ArrayList<SolvedDrawing.Line>();
    lines.add(lineOf(Solved.MAX_POSITIONS + 1, 0));
    for (int i = 1; i <= Solved.MAX_LINES + 1; i++) {
      lines.add(lineOf(2, i));
    }

    List<SolvedDrawing.Line> kept =
        DrawnSolve.of(written(withLists(drawing, drawing.marks(), drawing.bands(), lines))).lines();

    assertEquals(lines.subList(1, Solved.MAX_LINES + 1), kept);
  }

  @Test
  void keepsTheKindsOfLineThatTellTheMostWhereThereAreTooMany() {
    SolvedDrawing drawing = SolvedExample.drawing();
    List<Position> upright = List.of(new Position(0, 60, 0), new Position(0, 61, 0));
    var lines = new ArrayList<SolvedDrawing.Line>();
    for (int i = 0; i < Solved.MAX_LINES; i++) {
      lines.add(new SolvedDrawing.Line("fixture", upright));
    }
    lines.add(new SolvedDrawing.Line("rib", upright));
    lines.add(new SolvedDrawing.Line("protection", upright));

    List<SolvedDrawing.Line> kept =
        DrawnSolve.of(written(withLists(drawing, drawing.marks(), drawing.bands(), lines))).lines();

    assertEquals(Solved.MAX_LINES, kept.size());
    assertEquals(
        List.of("protection", "rib"),
        kept.stream().map(SolvedDrawing.Line::kind).filter(k -> !k.equals("fixture")).toList());
  }

  @Test
  void leavesOutADrawingThatWouldMakeTheFileTooLarge() {
    SolvedDrawing drawing = SolvedExample.drawing();
    var lines = new ArrayList<SolvedDrawing.Line>();
    for (int i = 0; i < 400; i++) {
      lines.add(lineOf(Solved.MAX_POSITIONS, i));
    }

    ByteBuffer file = written(withLists(drawing, drawing.marks(), drawing.bands(), lines));

    assertEquals(SolvedDrawing.NONE, DrawnSolve.of(file));
  }

  private static SolvedDrawing.Line lineOf(int positions, long x) {
    var at = new ArrayList<Position>(positions);
    for (int i = 0; i < positions; i++) {
      at.add(new Position(x, 68, i));
    }
    return new SolvedDrawing.Line("face", at);
  }

  private static ByteBuffer written(SolvedDrawing drawing) {
    return SolvedExample.write(drawing);
  }

  private static SolvedDrawing withLists(
      SolvedDrawing drawing,
      List<SolvedDrawing.Mark> marks,
      List<SolvedDrawing.Band> bands,
      List<SolvedDrawing.Line> lines) {
    return new SolvedDrawing(
        drawing.first(), drawing.stations(), drawing.tracks(), marks, bands, lines);
  }

  private static SolvedDrawing.Track track(String kind, int count) {
    return new SolvedDrawing.Track(kind, Collections.nCopies(count, OptionalLong.empty()));
  }

  private static SolvedDrawing withTracks(List<SolvedDrawing.Track> tracks) {
    SolvedDrawing drawing = SolvedExample.drawing();
    return new SolvedDrawing(
        drawing.first(),
        drawing.stations(),
        tracks,
        drawing.marks(),
        drawing.bands(),
        drawing.lines());
  }

  // Carried boxes

  @Test
  void boxesInOneColumnOfCellsAreOrderedByHeightAndThenByWhereTheyEnd() throws LoweringRefusal {
    var low = new Box(new Position(1, 2, 3), new Position(1, 2, 3));
    var tall = new Box(new Position(1, 2, 3), new Position(1, 4, 3));
    var deep = new Box(new Position(1, 2, 3), new Position(1, 2, 4));
    var wide = new Box(new Position(1, 2, 3), new Position(2, 2, 3));
    var above = new Box(new Position(1, 3, 3), new Position(1, 3, 3));
    var boxes = List.of(above, wide, deep, tall, low);

    ByteBuffer file = SolvedWriter.write(1, SolvedExample.inputs(), null, null, List.of(), boxes);

    Solved solved = Solved.read(file, SolvedExample.ROLES, SolvedExample.inputs(), null);
    assertEquals(List.of(low, tall, deep, wide, above), solved.carried());
  }

  @Test
  void refusesToWriteABoxTwice() {
    var box = new Box(new Position(1, 2, 3), new Position(4, 2, 3));

    String message = unwritableBoxes(SolvedExample.inputs(), List.of(box, box));

    assertTrue(message.contains("a carried box is out of order or repeated"), message);
  }

  @Test
  void theMethodWithoutBoxesRefusesAStructureThatCarriesAnElement() {
    String message =
        assertThrows(
                IllegalArgumentException.class,
                () -> SolvedWriter.write(1, SolvedExample.inputs(), null, null, List.of()))
            .getMessage();

    assertTrue(message.contains("cells, carried) with the boxes"), message);
  }

  @Test
  void onlyAStructureThatCarriesAnElementHasBoxes() {
    var alone =
        new SolvedInputs(new Name("bridge"), SolvedExample.digest(1))
            .with(new Name("crosses"), SolvedExample.digest(2));
    var box = new Box(new Position(1, 2, 3), new Position(4, 2, 3));

    String message = unwritableBoxes(alone, List.of(box));

    assertTrue(message.contains("carried boxes and no carried element"), message);
  }

  private static String unwritableBoxes(SolvedInputs inputs, List<Box> boxes) {
    return assertThrows(
            IllegalArgumentException.class,
            () -> SolvedWriter.write(1, inputs, null, null, List.of(), boxes))
        .getMessage();
  }

  // Slots with no place left, and lanes

  /// A road that lost its whole width to a crossing lays nothing, and keeps its names.
  @Test
  void aLineMayHaveNoSectionAtAll() throws LoweringRefusal {
    Form.Sweep curve = SolvedExample.curvedLine().sweep();
    var lamps = new Slot(new Name("lamps"), 0, 1, 8);
    var sweep =
        new Form.Sweep(
            curve.path(),
            curve.radii(),
            curve.laying(),
            List.of(),
            List.of(lamps),
            List.of(new Key(new Place.Station(0), List.of())),
            List.of());
    int stations = SolvedExample.curvedLine().stations();
    var line = new SolvedLine(stations, 0, stations - 1, sweep, List.of(List.of()), List.of());

    byte[] file = written(SolvedWriter.withLanes(line, Set.of()));

    HostSlots host = HostSlots.read(ByteBuffer.wrap(file).asReadOnlyBuffer());
    assertEquals(List.of(lamps), host.slots());
    assertEquals(List.of(), host.points(0));
    assertEquals(Optional.of(List.of()), host.lanes());
    Solved solved =
        Solved.read(ByteBuffer.wrap(file), SolvedExample.ROLES, SolvedExample.inputs(), null);
    assertEquals(List.of(), solved.line().sweep().slots());
    assertEquals(List.of(), solved.line().sweep().keys().getFirst().sections());
  }

  /// An element that reads a host lowers none of its open water: a cell that the host digs for it
  /// is a cell the host clears, and a cell that the host only found empty is not there.
  @Test
  void anElementThatReadsAHostSeesNoOpenWater() throws LoweringRefusal {
    var dug = new Position(105, 61, -19);
    var cells = new ArrayList<>(SolvedExample.cells());
    cells.add(new SolvedCell(dug, SolvedExample.BRICKS, SolvedExample.WATER));
    ByteBuffer file =
        SolvedWriter.write(
            SolvedExample.REVISION,
            SolvedExample.inputs(),
            SolvedExample.formation(),
            SolvedExample.line(),
            cells,
            SolvedExample.carried(),
            SolvedExample.drawing());

    var told = new HashMap<Position, SolvedCell>();
    HostSlots.read(file).cells().forEach(cell -> told.put(cell.at(), cell));

    var expected = new HashSet<>(SolvedExample.dryCells().stream().map(SolvedCell::at).toList());
    expected.add(dug);
    assertEquals(expected, told.keySet());
    assertNull(told.get(dug).part());
    assertEquals(SolvedExample.BRICKS, told.get(dug).expected());
  }

  @Test
  void aLineSaysNothingOfLanesUnlessItIsGivenThem() throws LoweringRefusal {
    SolvedLine line = SolvedExample.curvedLine();

    byte[] silent = written(line);
    byte[] none = written(SolvedWriter.withLanes(line, Set.of()));

    assertEquals(Optional.empty(), HostSlots.read(ByteBuffer.wrap(silent)).lanes());
    assertEquals(Optional.of(List.of()), HostSlots.read(ByteBuffer.wrap(none)).lanes());
    // The flag and an empty list, which takes four bytes.
    assertEquals(silent.length + 4, none.length);
  }

  @Test
  void theColumnsOfTheLanesBecomeRunsAlongX() throws LoweringRefusal {
    var columns = new LinkedHashSet<Position>();
    for (int x : new int[] {3, 1, 2}) {
      columns.add(new Position(x, 70, 0));
    }
    for (int x : new int[] {7, 5, 4}) {
      columns.add(new Position(x, 71, 0));
    }
    columns.add(new Position(0, 70, -1));

    byte[] file = written(SolvedWriter.withLanes(SolvedExample.curvedLine(), columns));

    assertEquals(
        Optional.of(
            List.of(run(0, 0, 70, -1), run(1, 3, 70, 0), run(4, 5, 71, 0), run(7, 7, 71, 0))),
        HostSlots.read(ByteBuffer.wrap(file)).lanes());
  }

  @Test
  void refusesToWriteAColumnOfTheLanesAtTwoHeights() {
    var columns = Set.of(new Position(1, 70, 2), new Position(1, 71, 2));

    var refused =
        assertThrows(
            IllegalArgumentException.class,
            () -> SolvedWriter.withLanes(SolvedExample.curvedLine(), columns));

    assertEquals(
        "This cannot be saved: a column of the lanes has one height.", refused.getMessage());
  }

  /// Runs that a caller makes itself are held to the rules of the format.
  @Test
  void refusesToWriteRunsOfLanesThatBreakTheFormat() {
    var deep = new Box(new Position(1, 70, 0), new Position(2, 70, 1));
    var tall = new Box(new Position(1, 70, 0), new Position(2, 71, 0));
    var broken = new LinkedHashMap<String, List<Box>>();
    broken.put("a run of a lane is one row at one height", List.of(deep));
    broken.put("two lanes share a column", List.of(run(1, 4, 70, 0), run(4, 6, 70, 0)));
    broken.put("a lane is out of order", List.of(run(1, 2, 70, 1), run(1, 2, 70, 0)));
    broken.put("two lanes that touch have one height", List.of(run(1, 2, 70, 0), run(3, 4, 70, 0)));

    broken.forEach(
        (rule, runs) -> assertTrue(unwritable(laned(runs), List.of()).contains(rule), rule));
    assertTrue(unwritable(laned(List.of(tall)), List.of()).contains("one row at one height"));
  }

  @Test
  void refusesToWriteASweepWithOtherSlotsThanTheLine() {
    SolvedLine line = SolvedExample.line();
    var other =
        new SolvedLine(
            line.stations(),
            line.first(),
            line.last(),
            line.sweep(),
            List.of(line.slots().getLast()),
            List.of(List.of()),
            line.supports(),
            line.lanes());

    var bare =
        new SolvedLine(
            line.stations(),
            line.first(),
            line.last(),
            line.sweep(),
            List.of(),
            List.of(),
            line.supports(),
            line.lanes());
    var none =
        new SolvedLine(
            line.stations(),
            line.first(),
            line.last(),
            line.sweep(),
            List.of(line.slots().getFirst()),
            List.of(line.points(0)),
            line.supports(),
            line.lanes());

    assertTrue(
        unwritable(other, List.of()).contains("the sweep has the slots that follow a section"));
    assertTrue(
        unwritable(bare, List.of()).contains("the sweep has the slots that follow a section"));
    assertTrue(
        unwritable(none, List.of())
            .contains("the sweep has a slot that the line's slots leave out"));
  }

  private static SolvedLine laned(List<Box> runs) {
    SolvedLine line = SolvedExample.curvedLine();
    return new SolvedLine(
        line.stations(),
        line.first(),
        line.last(),
        line.sweep(),
        List.of(),
        List.of(),
        List.of(),
        Optional.of(runs));
  }

  private static byte[] written(SolvedLine line) {
    return bytes(SolvedWriter.write(1, SolvedExample.inputs(), null, line, List.of(), List.of()));
  }

  // Solutions the format cannot hold

  private static String unwritable(SolvedLine line, List<SolvedCell> cells) {
    return assertThrows(
            IllegalArgumentException.class,
            () -> SolvedWriter.write(1, SolvedExample.inputs(), null, line, cells, List.of()))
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
    var firm = Part.earth(SolvedExample.ROLES.get(5), "a0", SolvedExample.STONE, Firmness.FIRM);
    var data =
        new Part(
            SolvedExample.ROLES.get(0),
            "b0",
            SolvedExample.STONE,
            Optional.empty(),
            Optional.of("{}"));
    Role otherBody = SolvedExample.role("other", SolvedExample.ROLES.get(0).spatialClass());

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
    assertTrue(unwritable(noPoints, List.of()).contains("each slot has a list of points"));
  }

  /// A host that lays its deck cell by cell has no section for a slot to follow, and saves places
  /// that it worked out itself.
  @Test
  void aSlotThatFollowsNoSectionMayHavePoints() throws LoweringRefusal {
    Form.Sweep sweep = SolvedExample.curvedLine().sweep();
    var slot = new Slot(new Name("lamps"), 0, 1, 8);
    var bare =
        new Form.Sweep(
            sweep.path(),
            sweep.radii(),
            sweep.laying(),
            List.of(),
            List.of(slot),
            List.of(new Key(new Place.Station(0), List.of())),
            List.of());
    int stations = SolvedExample.curvedLine().stations();
    var points = List.of(new SolvedSlotPoint(8, corner(8, 0), Side.EAST));
    var line = new SolvedLine(stations, 0, stations - 1, bare, List.of(points), List.of());

    ByteBuffer file = ByteBuffer.wrap(written(line));
    SolvedLine read = Solved.read(file, SolvedExample.ROLES, SolvedExample.inputs(), null).line();

    assertEquals(List.of(slot), read.slots());
    assertEquals(List.of(), read.sweep().slots());
    assertEquals(8, read.points(0).getFirst().station());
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
    var part =
        Part.of(SolvedExample.ROLES.get(0), "b0", new BlockState("minecraft:stone", Map.of()));
    for (int i = 0; i <= Solved.MAX_BYTES / 20; i++) {
      cells.add(new SolvedCell(new Position(i, 0, 0), null, part));
    }

    var stop =
        assertThrows(
            SolvedWriter.TooLarge.class,
            () -> SolvedWriter.write(1, SolvedExample.inputs(), null, null, cells, List.of()));

    assertTrue(stop.getMessage().contains("at most 16777216"), stop.getMessage());
  }

  /// A line with one column of a beam at some stations and nothing at the others.
  static SolvedLine beamed(List<Position> corners, long radius, int first, int last, long across) {
    List<Long> radii = new ArrayList<>(Collections.nCopies(corners.size(), radius));
    radii.set(0, 0L);
    radii.set(corners.size() - 1, 0L);
    int stations = new org.assemblyengine.extension.api.space.Path(corners, radii).cells(0).size();
    List<Section> beam = List.of(new Section(across, 0, SolvedExample.BEAM));
    var sweep =
        new Form.Sweep(
            corners.stream().map(corner -> (Anchor) new Anchor.At(corner)).toList(),
            radii,
            org.assemblyengine.extension.api.space.Path.Laying.WALKED,
            List.of(),
            List.of(),
            List.of(
                new Key(new Place.Station(0), List.of()),
                new Key(new Place.Station(first), beam),
                new Key(new Place.Station(last + 1), List.of())),
            List.of());
    return new SolvedLine(stations, first, last, sweep, List.of(), List.of());
  }

  private static Position corner(int x, int z) {
    return new Position(x, 70, z);
  }

  /// The Engine lays a column along the whole line, so a bend that the structure does not reach can
  /// still refuse it.
  @Test
  void stopsWhereAColumnCannotBeLaidBesideABend() {
    List<Position> corners =
        List.of(
            corner(0, 0),
            corner(100, 0),
            corner(100, -100),
            corner(300, -100),
            corner(300, -94),
            corner(200, -94));

    SolvedWriter.write(
        1, SolvedExample.inputs(), null, beamed(corners, 0, 10, 50, 2), List.of(), List.of());
    var stop =
        assertThrows(
            SolvedWriter.Unlayable.class,
            () ->
                SolvedWriter.write(
                    1,
                    SolvedExample.inputs(),
                    null,
                    beamed(corners, 0, 10, 50, 7),
                    List.of(),
                    List.of()));

    assertEquals(corner(300, -100), stop.bend());
    assertEquals(
        "The structure reaches 7 to the right of its line, where the line cannot be laid past its"
            + " bend at X 300, Z -100. Give the bend another radius or the structure another"
            + " width.",
        stop.getMessage());
  }

  /// Between two arcs of one radius the line cannot be laid at that offset, and can farther out.
  @Test
  void asksForEachColumnAndNotOnlyTheOutermost() {
    List<Position> hairpin = List.of(corner(0, 0), corner(200, 0), corner(200, 12), corner(0, 12));

    for (int across : new int[] {5, 7}) {
      SolvedLine line = beamed(hairpin, 6, 50, 100, across);
      SolvedWriter.write(1, SolvedExample.inputs(), null, line, List.of(), List.of());
    }
    assertThrows(
        SolvedWriter.Unlayable.class,
        () ->
            SolvedWriter.write(
                1,
                SolvedExample.inputs(),
                null,
                beamed(hairpin, 6, 50, 100, 6),
                List.of(),
                List.of()));
  }

  @Test
  void refusesToWriteSectionsAfterTheStructure() {
    SolvedLine line = SolvedExample.line();
    List<Key> keys = line.sweep().keys();
    List<Section> deck = keys.get(2).sections();

    for (int station : new int[] {34, 35}) {
      var late = new ArrayList<Key>(keys.subList(0, 3));
      late.add(new Key(new Place.Station(station), deck));
      assertTrue(unwritable(withKeys(line, late), List.of()).contains("key"));
    }
  }

  private static SolvedLine withKeys(SolvedLine line, List<Key> keys) {
    Form.Sweep sweep = line.sweep();
    var changed =
        new Form.Sweep(
            sweep.path(),
            sweep.radii(),
            sweep.laying(),
            List.of(),
            sweep.slots(),
            keys,
            sweep.braces());
    return new SolvedLine(
        line.stations(), line.first(), line.last(), changed, line.pointLists(), line.supports());
  }

  @Test
  void refusesToWriteASlotPointAfterTheStructure() {
    SolvedLine line = SolvedExample.line();
    Form.Sweep sweep = line.sweep();
    var slot = new Slot(new Name("lamps"), 0, 1, 1, Optional.of(SolvedExample.RAILING));
    var close =
        new Form.Sweep(
            sweep.path(),
            sweep.radii(),
            sweep.laying(),
            List.of(),
            List.of(slot),
            sweep.keys(),
            sweep.braces());
    var after = List.of(List.of(new SolvedSlotPoint(35, corner(104, -15), Side.NORTH)));

    String message = unwritable(new SolvedLine(37, 4, 34, close, after, List.of()), List.of());

    assertTrue(message.contains("station of a point is 35"), message);
  }

  @Test
  void refusesToWriteANumberOfMoreThanFourBytes() {
    var far = new SolvedCell(new Position(4_294_967_301L, 2, 3), null, SolvedExample.BEAM);

    assertTrue(unwritable(null, List.of(far)).contains("takes more than four bytes"));
  }

  @Test
  void refusesToWriteADigestOfAnotherLength() {
    var inputs = new SolvedInputs(new Name("bridge"), ByteBuffer.wrap(new byte[31]));

    var refused =
        assertThrows(
            IllegalArgumentException.class,
            () -> SolvedWriter.write(1, inputs, null, null, List.of()));

    assertTrue(refused.getMessage().contains("a digest has 32 bytes, not 31"));
  }

  static ByteBuffer writeParts(int count) {
    var cells = new ArrayList<SolvedCell>();
    for (int i = 0; i < count; i++) {
      var part = Part.of(SolvedExample.ROLES.get(0), "b" + i, SolvedExample.STONE);
      cells.add(new SolvedCell(new Position(i, 0, 0), null, part));
    }
    return SolvedWriter.write(1, SolvedExample.inputs(), null, null, cells, List.of());
  }

  @Test
  void aTableMayBeFullAndNoFuller() {
    writeParts(65_536);

    var stop = assertThrows(SolvedWriter.TooLarge.class, () -> writeParts(65_537));
    assertEquals(
        "The solution takes 65537 parts, and a solved file holds at most 65536. Split the"
            + " structure into two shorter ones.",
        stop.getMessage());
  }

  @Test
  void aLineMayReachItsLengthAndNoFarther() {
    SolvedLine longest = beamed(List.of(corner(0, 0), corner(1_048_575, 0)), 0, 1, 9, 0);
    SolvedLine longer = beamed(List.of(corner(0, 0), corner(1_048_576, 0)), 0, 1, 9, 0);

    SolvedWriter.write(1, SolvedExample.inputs(), null, longest, List.of(), List.of());
    var stop =
        assertThrows(
            SolvedWriter.TooLarge.class,
            () ->
                SolvedWriter.write(1, SolvedExample.inputs(), null, longer, List.of(), List.of()));

    assertTrue(stop.getMessage().startsWith("The line is 1048576 blocks long"));
  }
}
