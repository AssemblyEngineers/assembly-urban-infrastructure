package urban_infrastructure.authoring.check;

import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
/// Its deck is at y 10 from x 0 to 10 and from z 0 to 2, on a beam under the middle. An abutment
/// stands at each end and a pier at x 5 with a leg on each side and a cap. A road runs under it at
/// x 3 and a water lies under x 7.
final class HandBuilt {
  static final Name ARCH = new Name("arch");

  private static final Role BODY = role("body", SpatialClass.BODY);
  private static final Role SURFACE = role("surface", SpatialClass.SURFACE);

  static final Part DECK = part(SURFACE, "t900", "minecraft:smooth_stone");
  static final Part BEAM = part(BODY, "t800", "minecraft:stone_bricks");
  static final Part PIER = part(BODY, "t600", "minecraft:stone_bricks");
  static final Part ABUTMENT = part(BODY, "t500", "minecraft:stone_bricks");

  private final Map<Position, Part> cells = new LinkedHashMap<>();
  private final Map<Position, BlockState> removals = new LinkedHashMap<>();
  private final Map<Position, BlockState> blocks = new HashMap<>();
  private final Set<Position> own = new HashSet<>();
  private final Set<Position> carried = new HashSet<>();
  private final List<Box> keep = new ArrayList<>();
  private final List<Box> protections = new ArrayList<>();
  private final List<CheckClearance> roads = new ArrayList<>();
  private final List<CheckClearance> water = new ArrayList<>();
  private Box declared = box(-1, -5, -2, 11, 20, 4);

  private HandBuilt() {}

  static HandBuilt bridge() {
    var bridge = new HandBuilt();
    bridge.set(0, 10, 0, 10, 10, 2, DECK);
    bridge.set(0, 9, 1, 10, 9, 1, BEAM);
    bridge.set(0, 1, 0, 0, 9, 2, ABUTMENT);
    bridge.set(10, 1, 0, 10, 9, 2, ABUTMENT);
    // The odd stations of a layout end their tags in one more character.
    Part pier = part(BODY, "t600x", "minecraft:stone_bricks");
    bridge.set(5, 1, 0, 5, 8, 0, pier);
    bridge.set(5, 1, 2, 5, 8, 2, pier);
    bridge.set(5, 8, 1, 5, 8, 1, pier);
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
    removals.put(new Position(x, y, z), state(expected));
    return this;
  }

  /// Puts a block in the world.
  HandBuilt world(long x, long y, long z, String block) {
    blocks.put(new Position(x, y, z), state(block));
    return this;
  }

  HandBuilt owns(long x, long y, long z) {
    own.add(new Position(x, y, z));
    return this;
  }

  HandBuilt carries(long x, long y, long z) {
    carried.add(new Position(x, y, z));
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

    var world = new CheckWorld(snapshot(), NATURAL::contains, ROCK::contains, -64);
    return StructureCheck.run(
        new CheckRequest(
            CheckKind.BRIDGE,
            new KeepOut(ARCH, keep, protections),
            lowered,
            removed,
            declared,
            world,
            roads,
            water,
            carried,
            own));
  }

  private static final Set<String> ROCK = Set.of("minecraft:stone");
  private static final Set<String> NATURAL = Set.of("minecraft:stone", "minecraft:dirt");

  /// The bridge as a solver saves it and a lowerer reads it.
  private Solved solved() {
    var saved = new ArrayList<SolvedCell>();
    cells.forEach((at, part) -> saved.add(new SolvedCell(at, null, part)));
    removals.forEach((at, expected) -> saved.add(new SolvedCell(at, expected, null)));
    var digest = ByteBuffer.wrap(new byte[32]).asReadOnlyBuffer();
    var inputs = new SolvedInputs(new Name("bridge"), digest);
    try {
      ByteBuffer file = SolvedWriter.write(1, inputs, null, null, saved);
      return Solved.read(file, List.of(BODY, SURFACE), inputs, null);
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
  }

  /// Stone up to y 0 and air above it, down to the bottom of the world at y -64.
  private SnapshotWorld snapshot() {
    return (SnapshotWorld)
        Proxy.newProxyInstance(
            SnapshotWorld.class.getClassLoader(),
            new Class<?>[] {SnapshotWorld.class},
            (_, method, arguments) -> {
              if (!method.getName().equals("blockState")) {
                throw new AssertionError(method.getName());
              }
              var at = new Position((int) arguments[0], (int) arguments[1], (int) arguments[2]);
              if (at.y() < -64) {
                throw new IllegalStateException("not captured");
              }
              return blocks.getOrDefault(
                  at, state(at.y() <= 0 ? "minecraft:stone" : "minecraft:air"));
            });
  }

  static Set<Position> surface(long x, long y) {
    return Set.copyOf(cellsOf(box(x, y, 0, x, y, 2)));
  }

  static Box box(long x, long y, long z, long toX, long toY, long toZ) {
    return new Box(new Position(x, y, z), new Position(toX, toY, toZ));
  }

  private static List<Position> cellsOf(Box box) {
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

  private static Role role(String name, SpatialClass spatial) {
    return new Role(new RoleName("urban_infrastructure:" + name), spatial, Scope.UNSCOPED);
  }

  private static Part part(Role role, String tag, String block) {
    return Part.of(role, tag, state(block));
  }

  static BlockState state(String block) {
    return new BlockState(block, Map.of());
  }
}
