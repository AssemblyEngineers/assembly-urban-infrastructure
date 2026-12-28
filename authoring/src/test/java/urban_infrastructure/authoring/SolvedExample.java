package urban_infrastructure.authoring;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.RoleName;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Firmness;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.SolvedSupport;

/// The solution in `tests/formats/aeui-v6.hex`: a bridge on the middle of a road that turns three
/// times, with a pair of legs of which one was moved and one left out, a lamp slot, a slot with no
/// place left, lanes, and a former pier's cells that are given back. It uses every section, every
/// class and every facing of the format, and stands for no real design: a bridge saves no lanes of
/// its own. Its drawing section has heights, supports, a road, water and faces that the structure
/// above does not work out: it shows their layout and nothing else. One cell of open water, which
/// no bridge has, makes the file one of version 6. Without it the solution is that of
/// `tests/formats/aeui-v5.hex`.
final class SolvedExample {
  static final int REVISION = 3;

  /// One role of each class, in the order the format numbers the classes.
  static final List<Role> ROLES =
      List.of(
          role("body", SpatialClass.BODY),
          role("surface", SpatialClass.SURFACE),
          role("edge", SpatialClass.EDGE),
          role("overlay", SpatialClass.OVERLAY),
          role("fixture", SpatialClass.FIXTURE),
          role("ground", SpatialClass.EARTH),
          role("waterway", SpatialClass.ENVELOPE));

  static final BlockState STONE = state("minecraft:stone");
  static final BlockState BRICKS = state("minecraft:stone_bricks");
  static final BlockState STAIRS =
      new BlockState("minecraft:stone_brick_stairs", Map.of("half", "top", "facing", "north"));

  static final Part BEAM = Part.of(ROLES.get(0), "b0", BRICKS);
  static final Part DECK = Part.of(ROLES.get(1), "a1", STONE);
  static final Part RAIL = Part.of(ROLES.get(2), "c0", STAIRS);
  static final Part STRIPE = Part.of(ROLES.get(3), "d0", state("minecraft:white_carpet"));
  static final Part LAMP = Part.of(ROLES.get(4), "e0", state("minecraft:lantern"));
  static final Part GROUND = Part.earth(ROLES.get(5), "a0", STONE, Firmness.YIELDING);
  static final Part WATER = Part.of(ROLES.get(6), "water", state("minecraft:air"));

  private static final Name CHORD = new Name("chord");
  static final Name RAILING = new Name("railing");

  private SolvedExample() {}

  static Role role(String name, SpatialClass spatialClass) {
    return new Role(new RoleName("urban_infrastructure:" + name), spatialClass, Scope.UNSCOPED);
  }

  private static BlockState state(String block) {
    return new BlockState(block, Map.of());
  }

  static ByteBuffer digest(int octet) {
    var bytes = new byte[32];
    Arrays.fill(bytes, (byte) octet);
    return ByteBuffer.wrap(bytes).asReadOnlyBuffer();
  }

  static SolvedInputs inputs() {
    return new SolvedInputs(new Name("bridge"), digest(0x11))
        .with(new Name("type"), digest(0x22))
        .with(new Name("carries"), digest(0x33))
        .with(new Name("crosses"), 0, digest(0x44))
        .with(new Name("crosses"), 1, digest(0x55))
        .with(new Name("kit"), digest(0x66));
  }

  static ByteBuffer formation() {
    return ByteBuffer.wrap(new byte[] {'A', 'E', 'F', 'M', 1, 0, 0, 0, 0}).asReadOnlyBuffer();
  }

  /// The lanes, in another order than the file has them: three runs, two of them in one row with a
  /// gap.
  static Set<Position> lanes() {
    var lanes = new LinkedHashSet<Position>();
    addRow(lanes, -19, 107, 111);
    addRow(lanes, -21, 101, 111);
    addRow(lanes, -19, 101, 105);
    return lanes;
  }

  private static void addRow(Set<Position> columns, int z, int first, int last) {
    for (int x = last; x >= first; x--) {
      columns.add(at(x, z));
    }
  }

  /// The line of the road: 37 stations, of which the bridge covers those from 4 to 34.
  static SolvedLine line() {
    List<Anchor> path = path(at(100, -20), at(112, -20), at(112, -10), at(104, -10), at(104, -16));
    var sweep =
        new Form.Sweep(
            path,
            List.of(0L, 2L, 0L, 0L, 0L),
            Path.Laying.WALKED,
            List.of(),
            List.of(
                new Slot(new Name("lamps"), 0, 1, 8, Optional.of(RAILING)),
                new Slot(new Name("signs"), 0, 1, 8)),
            keys(),
            List.of(
                new Brace(
                    new Brace.End(CHORD),
                    new Brace.End(RAILING, 0, -1),
                    -3,
                    4,
                    7,
                    new Brace.Parts(BEAM, RAIL, DECK, BEAM)),
                new Brace(
                    new Brace.End(RAILING, -2, 0),
                    new Brace.End(CHORD, 0, 3),
                    0,
                    8,
                    6,
                    new Brace.Parts(BEAM, BEAM, BEAM, BEAM),
                    Optional.of(new Brace.Parts(DECK, RAIL, RAIL, BEAM)))));
    var points =
        List.of(
            new SolvedSlotPoint(8, new Position(108, 72, -22), Side.EAST),
            new SolvedSlotPoint(16, new Position(114, 72, -16), Side.SOUTH),
            new SolvedSlotPoint(24, new Position(110, 72, -8), Side.WEST),
            new SolvedSlotPoint(32, new Position(102, 72, -12), Side.NORTH));
    var line = new SolvedLine(37, 4, 34, sweep, List.of(points, List.of()), supports());
    return SolvedWriter.withLanes(line, lanes());
  }

  private static List<Key> keys() {
    var chord = new Section(0, -2, -1, BEAM, Optional.of(CHORD));
    var deck = new Section(0, 0, DECK);
    var stripe = new Section(0, 1, STRIPE);
    var left = new Section(-2, 1, 1, RAIL, Optional.of(RAILING));
    var right = new Section(2, 1, 1, RAIL, Optional.empty());
    return List.of(key(0), key(4, chord, deck, stripe, left, right), key(33, chord, deck), key(35));
  }

  private static Key key(int station, Section... sections) {
    return new Key(new Place.Station(station), List.of(sections));
  }

  static List<SolvedSupport> supports() {
    return List.of(
        SolvedSupport.standing(
            0,
            "pier",
            10,
            SolvedSupport.LEFT,
            "",
            new int[] {10, 11},
            new int[] {-3, -2},
            new int[] {60, 67}),
        SolvedSupport.standing(
            0,
            "pier",
            10,
            SolvedSupport.RIGHT,
            "no_bearing",
            new int[] {9, 10},
            new int[] {2, 3},
            new int[] {58, 67}),
        SolvedSupport.skipped(0, "pier", 22, SolvedSupport.LEFT, "over_road"),
        SolvedSupport.skipped(0, "pier", 22, SolvedSupport.RIGHT, "over_road"),
        SolvedSupport.standing(
            1,
            "tower",
            6,
            SolvedSupport.CENTER,
            "",
            new int[] {5, 7},
            new int[] {-1, 1},
            new int[] {59, 90}));
  }

  /// A line of its own that turns once, in an arc.
  static SolvedLine curvedLine() {
    var beam = new Section(0, 0, BEAM);
    var sweep =
        new Form.Sweep(
            path(at(0, 0), at(30, 0), at(30, 30)),
            List.of(0L, 12L, 0L),
            Path.Laying.WALKED,
            List.of(),
            List.of(),
            List.of(key(0, beam)),
            List.of());
    return whole(sweep);
  }

  /// A structure that covers the whole of its line.
  static SolvedLine whole(Form.Sweep sweep) {
    List<Position> corners =
        sweep.path().stream().map(anchor -> ((Anchor.At) anchor).position()).toList();
    int stations = new Path(corners, sweep.radii()).cells(0).size();
    return new SolvedLine(stations, 0, stations - 1, sweep, List.of(), List.of());
  }

  private static Position at(int x, int z) {
    return new Position(x, 70, z);
  }

  private static List<Anchor> path(Position... corners) {
    return Arrays.stream(corners).map(corner -> (Anchor) new Anchor.At(corner)).toList();
  }

  static List<SolvedCell> cells() {
    var cells = new ArrayList<>(dryCells());
    cells.add(new SolvedCell(new Position(105, 62, -19), null, WATER));
    return List.copyOf(cells);
  }

  /// The cells without the one of open water.
  static List<SolvedCell> dryCells() {
    return List.of(
        new SolvedCell(new Position(103, 61, -19), BRICKS, GROUND),
        new SolvedCell(new Position(103, 60, -19), BRICKS, null),
        new SolvedCell(
            new Position(103, 66, -20),
            new BlockState("minecraft:oak_leaves", Map.of("persistent", "false")),
            null),
        new SolvedCell(new Position(101, 69, -23), null, LAMP));
  }

  /// The boxes of the example, in the order the file has them. They stand for no real deck.
  static List<Box> carried() {
    return List.of(
        new Box(new Position(104, 70, -21), new Position(112, 70, -19)),
        new Box(new Position(104, 70, -11), new Position(104, 70, -9)),
        new Box(new Position(111, 70, -18), new Position(113, 70, -12)));
  }

  /// What the example draws, in another order than the file has it.
  static SolvedDrawing drawing() {
    Form.Sweep sweep = line().sweep();
    List<Position> corners =
        sweep.path().stream().map(anchor -> ((Anchor.At) anchor).position()).toList();
    return new SolvedDrawing(
        4,
        new Path(corners, sweep.radii())
            .cells(0).subList(4, 35).stream().map(Path.Cell::at).toList(),
        List.of(
            new SolvedDrawing.Track("soffit", heights(68, 31)),
            new SolvedDrawing.Track("ground", ground()),
            new SolvedDrawing.Track("deck_top", heights(70, 31))),
        List.of(
            mark(22, 22, 114, -10, SolvedSupport.LEFT, SolvedSupport.SKIPPED, "over_road", 0, 0),
            mark(22, 22, 110, -10, SolvedSupport.RIGHT, SolvedSupport.SKIPPED, "over_road", 0, 0),
            mark(10, 10, 110, -22, SolvedSupport.LEFT, SolvedSupport.PLACED, "", 60, 67),
            mark(9, 10, 109, -17, SolvedSupport.RIGHT, SolvedSupport.MOVED, "no_bearing", 58, 67),
            mark(6, 6, 106, -20, SolvedSupport.CENTER, SolvedSupport.PLACED, "", 59, 90)),
        List.of(
            new SolvedDrawing.Band("water", Optional.empty(), 12, 18, 61, 6, 6),
            new SolvedDrawing.Band("road", Optional.of(new Name("lane")), 20, 24, 60, 4, 7)),
        List.of(
            face(new Position(105, 68, -22), new Position(105, 68, -17)),
            face(new Position(102, 68, -14), new Position(107, 68, -14))));
  }

  private static List<OptionalLong> heights(long height, int count) {
    return Collections.nCopies(count, OptionalLong.of(height));
  }

  private static List<OptionalLong> ground() {
    var ground = new ArrayList<OptionalLong>();
    ground.addAll(heights(60, 8));
    ground.addAll(heights(61, 7));
    ground.addAll(heights(60, 14));
    ground.addAll(Collections.nCopies(2, OptionalLong.empty()));
    return ground;
  }

  private static SolvedDrawing.Mark mark(
      int station,
      int planned,
      long x,
      long z,
      int side,
      int outcome,
      String reason,
      long lowest,
      long highest) {
    return new SolvedDrawing.Mark(
        "support", station, planned, x, z, side, outcome, reason, lowest, highest);
  }

  private static SolvedDrawing.Line face(Position from, Position to) {
    return new SolvedDrawing.Line("face", List.of(from, to));
  }

  static ByteBuffer write() {
    return write(drawing());
  }

  /// The example with another drawing.
  static ByteBuffer write(SolvedDrawing drawing) {
    return SolvedWriter.write(REVISION, inputs(), formation(), line(), cells(), carried(), drawing);
  }

  /// The example without its open water.
  static ByteBuffer writeDry() {
    return SolvedWriter.write(
        REVISION, inputs(), formation(), line(), dryCells(), carried(), drawing());
  }
}
