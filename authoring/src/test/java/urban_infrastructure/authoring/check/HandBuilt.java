package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.RoleName;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.authoring.KeepOut;
import urban_infrastructure.authoring.SolvedWriter;

/// A small bridge written by hand as a solved file of single cells, over stone up to y 0 with air
/// above it, which every row passes. A test changes one thing and checks what the rows make of it.
///
/// Its deck is at y 10 from x 0 to 10 and from z 0 to 2, on a beam under the middle, and it has to
/// cover a station at each x along z 1. An abutment stands at each end and a pier at x 5 with a leg
/// on each side and a cap across them. A road runs under it at x 3 and a water lies under x 7.
final class HandBuilt {
  static final Name ARCH = new Name("arch");

  private static final Role BODY = role("body", SpatialClass.BODY);
  private static final Role SURFACE = role("surface", SpatialClass.SURFACE);
  private static final Role EDGE = role("edge", SpatialClass.EDGE);

  static final Part DECK = part(SURFACE, "t900", "minecraft:smooth_stone");
  static final Part BEAM = part(BODY, "t800", "minecraft:stone_bricks");
  static final Part PIER = part(BODY, "t600", "minecraft:stone_bricks");
  static final Part CAP = part(BODY, "t600c", "minecraft:stone_bricks");
  static final Part ABUTMENT = part(BODY, "t500", "minecraft:stone_bricks");
  static final Part BRACE = part(BODY, "t400", "minecraft:stone_bricks");

  private final Map<Position, Part> cells = new LinkedHashMap<>();
  private final Map<Position, BlockState> removals = new LinkedHashMap<>();
  private final Map<Position, BlockState> blocks = new HashMap<>();
  private final Set<Position> own = new HashSet<>();
  private final Set<Position> builtByOthers = new HashSet<>();
  private final Set<Position> carried = new HashSet<>();
  private final Set<Position> stretch = new HashSet<>();
  private final Set<Position> grounded = new HashSet<>();
  private final Set<Position> columns = new HashSet<>();
  private final Set<Position> uncaptured = new HashSet<>();
  private final Set<Position> cleared = new HashSet<>();
  private final Set<Position> beside = new HashSet<>();
  private final Set<Position> flooded = new HashSet<>();
  private final List<Box> keep = new ArrayList<>();
  private final List<Box> protections = new ArrayList<>();
  private final List<CheckClearance> roads = new ArrayList<>();
  private final List<CheckClearance> water = new ArrayList<>();
  private final List<CheckMembers.Guide> guides = new ArrayList<>();
  private final List<CheckMembers.Brace> braces = new ArrayList<>();
  private final List<CheckMembers.Support> supports = new ArrayList<>();
  private long clearOverDeck = CheckMembers.Asked.DEFAULT.clearOverDeck();
  private boolean floating;
  private CheckMembers.Bearing abutments = CheckMembers.Bearing.ROCK;
  private long maxStep = 1;
  private final Set<Position> gaps = new HashSet<>();
  private Box declared = box(-1, -5, -2, 11, 20, 4);
  private long bottom = -64;
  private CheckKind kind = CheckKind.BRIDGE;
  private CheckMembers.Wall wall;

  private HandBuilt() {}

  /// The same bridge with nothing set, cleared or asked of it but what a test adds.
  static HandBuilt nothing() {
    return new HandBuilt();
  }

  static HandBuilt bridge() {
    var bridge = new HandBuilt();
    bridge.set(0, 10, 0, 10, 10, 2, DECK);
    bridge.set(0, 9, 1, 10, 9, 1, BEAM);
    bridge.set(0, 1, 0, 0, 9, 2, ABUTMENT);
    bridge.set(10, 1, 0, 10, 9, 2, ABUTMENT);
    // The odd stations of a layout end their tags in one more character.
    Part pier = part(BODY, "t600x", "minecraft:stone_bricks");
    bridge.set(5, 1, 0, 5, 7, 0, pier);
    bridge.set(5, 1, 2, 5, 7, 2, pier);
    bridge.set(5, 8, 0, 5, 8, 2, part(BODY, "t600cx", "minecraft:stone_bricks"));
    for (long x = 0; x <= 10; x++) {
      bridge.covers(x, 10, 1);
    }
    bridge.roads.add(new CheckClearance(surface(3, 4), 4));
    bridge.water.add(new CheckClearance(surface(7, 4), 4));
    return bridge;
  }

  HandBuilt set(long x, long y, long z, Part part) {
    cells.put(new Position(x, y, z), part);
    return this;
  }

  HandBuilt set(long x, long y, long z, long toX, long toY, long toZ, Part part) {
    for (Position at : cellsOf(box(x, y, z, toX, toY, toZ))) {
      cells.put(at, part);
    }
    return this;
  }

  HandBuilt without(long x, long y, long z) {
    cells.remove(new Position(x, y, z));
    return this;
  }

  HandBuilt removes(long x, long y, long z, String expected) {
    return removes(x, y, z, state(expected));
  }

  HandBuilt removes(long x, long y, long z, BlockState expected) {
    removals.put(new Position(x, y, z), expected);
    return this;
  }

  /// Clears a tree or a plant beside the structure, which the world holds.
  HandBuilt fells(long x, long y, long z, String expected) {
    beside.add(new Position(x, y, z));
    return world(x, y, z, expected).removes(x, y, z, expected);
  }

  /// Leaves water in place of the half a plant that the world holds.
  HandBuilt floods(long x, long y, long z, String expected) {
    flooded.add(new Position(x, y, z));
    return world(x, y, z, expected).removes(x, y, z, expected);
  }

  /// Puts a block in the world.
  HandBuilt world(long x, long y, long z, String block) {
    return world(x, y, z, state(block));
  }

  HandBuilt world(long x, long y, long z, BlockState block) {
    blocks.put(new Position(x, y, z), block);
    return this;
  }

  /// Puts a block in the world that another element built.
  HandBuilt builtByAnother(long x, long y, long z, String block) {
    builtByOthers.add(new Position(x, y, z));
    return world(x, y, z, block);
  }

  HandBuilt owns(long x, long y, long z) {
    own.add(new Position(x, y, z));
    return this;
  }

  /// Carries a block of a deck along the structure's stretch.
  HandBuilt carries(long x, long y, long z) {
    stretch.add(new Position(x, y, z));
    return carriesBeyond(x, y, z);
  }

  /// Carries a block of the deck that lies beyond the structure's stretch.
  HandBuilt carriesBeyond(long x, long y, long z) {
    carried.add(new Position(x, y, z));
    return this;
  }

  /// Stands a block of the carried deck on the ground, as the formation of its element says.
  HandBuilt grounds(long x, long y, long z) {
    grounded.add(new Position(x, y, z));
    return this;
  }

  /// Adds a station whose column the deck has to cover.
  HandBuilt covers(long x, long y, long z) {
    return covers(x, y, z, true);
  }

  /// The same, or takes it away, as for a station in a gap.
  HandBuilt covers(long x, long y, long z, boolean asked) {
    var at = new Position(x, y, z);
    if (asked) {
      columns.add(at);
    } else {
      columns.remove(at);
    }
    return this;
  }

  HandBuilt clearOverDeck(long blocks) {
    clearOverDeck = blocks;
    return this;
  }

  HandBuilt floating() {
    floating = true;
    return this;
  }

  HandBuilt abutmentsOn(CheckMembers.Bearing bearing) {
    abutments = bearing;
    return this;
  }

  /// Runs the rows of a wall, held to what is asked of one.
  HandBuilt asks(CheckMembers.Wall asked) {
    kind = CheckKind.WALL;
    wall = asked;
    return this;
  }

  /// The same, of a wall that holds water.
  HandBuilt holds(CheckMembers.Wall asked, CheckMembers.Seal seal) {
    kind = CheckKind.HOLDING_WALL;
    wall = asked.sealed(seal);
    return this;
  }

  HandBuilt maxStep(long blocks) {
    maxStep = blocks;
    return this;
  }

  /// Says that a gap takes a column, so no deck may be in it.
  HandBuilt gap(long x, long z) {
    gaps.add(new Position(x, 0, z));
    return this;
  }

  /// Leaves a block out of the snapshot.
  HandBuilt lacks(long x, long y, long z) {
    uncaptured.add(new Position(x, y, z));
    return this;
  }

  /// Clears a cell as the lowering gives it, without a part.
  HandBuilt clears(long x, long y, long z) {
    cleared.add(new Position(x, y, z));
    return this;
  }

  HandBuilt bottomAt(long y) {
    bottom = y;
    return this;
  }

  HandBuilt keeps(Box box) {
    keep.add(box);
    return this;
  }

  HandBuilt protects(Box box) {
    protections.add(box);
    return this;
  }

  HandBuilt road(Set<Position> surface, long clear) {
    roads.add(new CheckClearance(surface, clear));
    return this;
  }

  HandBuilt water(Set<Position> surface, long clear) {
    water.add(new CheckClearance(surface, clear));
    return this;
  }

  HandBuilt declares(Box box) {
    declared = box;
    return this;
  }

  /// Says that a guide was built of some blocks and joins some things.
  HandBuilt guide(Set<Position> blocks, boolean beside, List<Set<Position>> meets) {
    guides.add(new CheckMembers.Guide(blocks, meets, List.of(), beside));
    return this;
  }

  /// Says that a guide beside the deck was built of some blocks, and where it crosses the deck.
  HandBuilt crossing(Set<Position> blocks, CheckMembers.Crossing... crossings) {
    guides.add(new CheckMembers.Guide(blocks, List.of(), List.of(), true, List.of(crossings)));
    return this;
  }

  /// Says that a guide joins some things, and carries on into some other guides.
  HandBuilt joined(Set<Position> blocks, List<Set<Position>> meets, List<Set<Position>> partners) {
    guides.add(new CheckMembers.Guide(blocks, meets, partners, false));
    return this;
  }

  /// Says that a line of a brace was built, from one thing to another.
  HandBuilt brace(List<Position> blocks, Set<Position> first, Set<Position> last) {
    return brace(blocks, first, last, Set.of(), false);
  }

  /// The same with its joints and whether it stands beside the deck.
  HandBuilt brace(
      List<Position> blocks,
      Set<Position> first,
      Set<Position> last,
      Set<Position> joints,
      boolean beside) {
    braces.add(new CheckMembers.Brace(blocks, first, last, joints, beside));
    return this;
  }

  /// The same for a line whose record writes a clear height of its own.
  HandBuilt brace(
      List<Position> blocks,
      Set<Position> first,
      Set<Position> last,
      Set<Position> joints,
      boolean beside,
      long clear) {
    braces.add(new CheckMembers.Brace(blocks, first, last, joints, beside, OptionalLong.of(clear)));
    return this;
  }

  /// Says that a leg was built of some part on some bearing, in the columns given.
  HandBuilt leg(
      Set<Position> blocks,
      List<Position> heads,
      int station,
      boolean fixed,
      String part,
      CheckMembers.Bearing bearing) {
    Position at = new Position(station, 10, 1);
    supports.add(
        new CheckMembers.Support(
            blocks, blocks, heads, at, station, station, fixed, false, part, 0, bearing));
    return this;
  }

  /// Says that a leg of the second entry that ends in the air was built, which reaches down to a
  /// height.
  HandBuilt hanging(Set<Position> blocks, int station, long foot) {
    Position at = new Position(station, 10, 1);
    supports.add(
        new CheckMembers.Support(
            blocks,
            blocks,
            List.of(),
            at,
            station,
            station,
            false,
            false,
            "",
            1,
            CheckMembers.Bearing.NONE,
            OptionalLong.of(foot)));
    return this;
  }

  /// Says that a leg of a support was built, or left out where it has neither blocks nor heads.
  HandBuilt support(
      Set<Position> blocks, List<Position> heads, int station, boolean fixed, boolean beside) {
    Position at = new Position(station, 10, 1);
    supports.add(
        new CheckMembers.Support(blocks, blocks, heads, at, station, station, fixed, beside));
    return this;
  }

  /// Says that a leg of the first entry was built in the blocks given, which stands as a rectangle
  /// of a size in the columns of those blocks and heads, up to the highest of them.
  HandBuilt sized(Set<Position> blocks, List<Position> heads, long wide, long thick) {
    var columns = new HashSet<Position>();
    long top = Long.MIN_VALUE;
    for (Position block : Stream.concat(blocks.stream(), heads.stream()).toList()) {
      columns.add(new Position(block.x(), 0, block.z()));
      top = Math.max(top, block.y());
    }
    var rectangle = new CheckMembers.Rectangle((int) wide, (int) thick, columns, top);
    return rectangled(blocks, blocks, heads, rectangle, OptionalLong.empty());
  }

  /// Says that a leg of the first entry was built that has to be whole in a rectangle.
  ///
  /// @param blocks those of its column and footing
  /// @param column those of its column alone
  HandBuilt rectangled(
      Set<Position> blocks,
      Set<Position> column,
      List<Position> heads,
      CheckMembers.Rectangle rectangle,
      OptionalLong foot) {
    Position at = new Position(8, 10, 1);
    supports.add(
        new CheckMembers.Support(
            blocks,
            column,
            heads,
            at,
            8,
            8,
            false,
            false,
            "",
            0,
            CheckMembers.Bearing.ROCK,
            foot,
            Optional.of(rectangle)));
    return this;
  }

  CheckReport check() {
    Solved solved = solved();
    var lowered = new HashMap<Position, LoweredCell>();
    var removed = new HashSet<Position>();
    for (SolvedCell cell : solved.cells()) {
      if (cell.part() == null) {
        removed.add(cell.at());
      } else {
        lowered.put(cell.at(), new LoweredCell(cell.part().content(), Optional.of(cell.part())));
      }
    }

    for (Position at : cleared) {
      lowered.put(at, new LoweredCell(state("minecraft:air"), Optional.empty()));
    }

    var world =
        new CheckWorld(
            snapshot(), NATURAL::contains, ROCK::contains, bottom, FIRM::contains, builtByOthers);
    return StructureCheck.run(
        new CheckRequest(
            kind,
            new KeepOut(ARCH, keep, protections),
            lowered,
            removed,
            declared,
            world,
            roads,
            water,
            columns,
            carried,
            stretch,
            own,
            beside,
            flooded,
            Set.of(),
            gaps,
            Optional.empty(),
            grounded),
        new CheckMembers(
            guides,
            braces,
            supports,
            new CheckMembers.Asked(clearOverDeck, floating, abutments, maxStep),
            Optional.ofNullable(wall)));
  }

  private static final Set<String> ROCK = Set.of("minecraft:stone");

  private static final Set<String> FIRM = Set.of("minecraft:stone", "minecraft:dirt");

  /// As in Earthworks' table, air is natural. Water is added so that a row has to tell it apart.
  private static final Set<String> NATURAL =
      Set.of(
          "minecraft:air",
          "minecraft:water",
          "minecraft:stone",
          "minecraft:dirt",
          "minecraft:gravel",
          "minecraft:kelp",
          "minecraft:short_grass",
          "minecraft:oak_leaves",
          "minecraft:snow");

  /// The bridge as a solver saves it and a lowerer reads it.
  private Solved solved() {
    var saved = new ArrayList<SolvedCell>();
    cells.forEach((at, part) -> saved.add(new SolvedCell(at, null, part)));
    removals.forEach((at, expected) -> saved.add(new SolvedCell(at, expected, null)));
    var digest = ByteBuffer.wrap(new byte[32]).asReadOnlyBuffer();
    var inputs = new SolvedInputs(new Name("bridge"), digest);
    try {
      ByteBuffer file = SolvedWriter.write(1, inputs, null, null, saved);
      return Solved.read(file, List.of(BODY, SURFACE, EDGE), inputs, null);
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
  }

  /// Stone up to y 0 and air above it, down to the bottom of the world at y -64.
  SnapshotWorld snapshot() {
    return (SnapshotWorld)
        Proxy.newProxyInstance(
            SnapshotWorld.class.getClassLoader(),
            new Class<?>[] {SnapshotWorld.class},
            (_, method, arguments) -> {
              if (!method.getName().equals("blockState")) {
                throw new AssertionError(method.getName());
              }
              var at = new Position((int) arguments[0], (int) arguments[1], (int) arguments[2]);
              if (at.y() < -64 || uncaptured.contains(at)) {
                throw new IllegalStateException("not captured");
              }
              return blocks.getOrDefault(
                  at, state(at.y() <= 0 ? "minecraft:stone" : "minecraft:air"));
            });
  }

  static void assertSound(HandBuilt bridge) {
    assertEquals(Map.of(), failed(bridge.check()));
  }

  static void assertOnly(CheckReport report, String row, Position... cells) {
    assertEquals(Map.of(row, List.of(cells)), failed(report));
  }

  static Map<String, List<Position>> failed(CheckReport report) {
    var failed = new LinkedHashMap<String, List<Position>>();
    report.failures().forEach(failure -> failed.put(failure.row(), failure.cells()));
    return failed;
  }

  static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  static Set<Position> surface(long x, long y) {
    return Set.copyOf(cellsOf(box(x, y, 0, x, y, 2)));
  }

  static Box box(long x, long y, long z, long toX, long toY, long toZ) {
    return new Box(new Position(x, y, z), new Position(toX, toY, toZ));
  }

  static List<Position> cellsOf(Box box) {
    var cells = new ArrayList<Position>();
    for (long x = box.min().x(); x <= box.max().x(); x++) {
      for (long y = box.min().y(); y <= box.max().y(); y++) {
        for (long z = box.min().z(); z <= box.max().z(); z++) {
          cells.add(new Position(x, y, z));
        }
      }
    }
    return cells;
  }

  /// A parapet's part, of the class of a deck's edge, tagged like the pier.
  static Part edge() {
    return part(EDGE, "t600", "minecraft:stone_brick_wall");
  }

  static Role role(String name, SpatialClass spatial) {
    return new Role(new RoleName("urban_infrastructure:" + name), spatial, Scope.UNSCOPED);
  }

  static Part part(String tag) {
    return part(BODY, tag, "minecraft:stone_bricks");
  }

  static Part part(Role role, String tag, String block) {
    return Part.of(role, tag, state(block));
  }

  static BlockState state(String block) {
    return new BlockState(block, Map.of());
  }

  static BlockState waterlogged(String block) {
    return new BlockState(block, Map.of("waterlogged", "true"));
  }
}
