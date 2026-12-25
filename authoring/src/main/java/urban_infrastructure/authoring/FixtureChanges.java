package urban_infrastructure.authoring;

import earthworks.authoring.GroundHistory;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.assemblyengine.extension.api.lowering.Firmness;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.SolvedCell;

/// What fixtures change beside setting their cells: the plants that would be left in pieces or on
/// nothing, and the ground given back where the element stood before and no longer does.
///
/// @param cells the cells to clear and to give back, ordered by x, then z, then y
/// @param cleared the cells that the plan clears of plants
/// @param flooded the cells that the plan would empty and the game would fill
record FixtureChanges(List<SolvedCell> cells, Set<Position> cleared, Set<Position> flooded) {
  static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  /// Plans the changes, and tells the record every cell that this solve writes.
  ///
  /// @param set the blocks of the parts and the runs
  /// @param water the cells that the plan would empty and has to write as water
  /// @throws earthworks.authoring.Refusal when a cell may not be changed
  static FixtureChanges of(
      FixtureWorld world, BridgeRecord record, Map<Position, BlockState> set, Set<Position> water) {
    Map<Position, BlockState> plants = uprooted(world, set.keySet());
    set.forEach(record::write);
    plants.forEach((at, plant) -> {
      // Half of a plant of two blocks is taken by writing air. Any other plant only goes.
      if (TwoBlockPlants.DRY.contains(plant.block())) {
        record.write(at, AIR);
      } else {
        record.remove(at);
      }
    });
    GroundHistory.Changes changes = record.finish();

    var cells = new TreeMap<Position, SolvedCell>(ORDER);
    plants.forEach((at, plant) -> cells.put(at, new SolvedCell(at, plant, null)));
    var cleared = new HashSet<>(plants.keySet());
    for (GroundHistory.Restoration back : changes.restorations()) {
      // The host builds over a cell of its own.
      if (world.host().containsKey(back.cell())) {
        continue;
      }
      Part ground =
          SupportBlocks.AIR.contains(back.original().block())
              ? null
              : Part.earth(Bridge.GROUND, "ground", back.original(), Firmness.YIELDING);
      cells.put(back.cell(), new SolvedCell(back.cell(), back.predecessor(), ground));
    }
    var flooded = new HashSet<Position>();
    BridgeChanges.flood(cells, flooded, water);
    return new FixtureChanges(List.copyOf(cells.values()), cleared, flooded);
  }

  /// The cells that the plan takes a block from and sets no part in: those it empties, and those it
  /// leaves water in.
  Set<Position> removed() {
    var removed =
        cells.stream()
            .filter(cell -> cell.part() == null)
            .map(SolvedCell::at)
            .collect(Collectors.toSet());
    removed.addAll(flooded);
    return removed;
  }

  /// The plants that go with the cells that are set: a column that stands on one, the lower half of
  /// a plant whose upper half is taken, and whatever plant would be left with nothing to hold it,
  /// such as roots that hang under a block that is taken.
  static Map<Position, BlockState> uprooted(FixtureWorld world, Set<Position> set) {
    var plants = new TreeMap<Position, BlockState>(ORDER);
    for (Position at : set) {
      FixtureWorld.Holds holds = world.holds(at);
      if (holds != FixtureWorld.Holds.GROUND && holds != FixtureWorld.Holds.PLANT) {
        continue;
      }
      var above = new Position(at.x(), at.y() + 1, at.z());
      if (!set.contains(above) && world.holds(above) == FixtureWorld.Holds.PLANT) {
        BlockState plant = world.block(above).orElseThrow();
        for (var up = above;
            !set.contains(up) && is(world, up, plant.block());
            up = new Position(up.x(), up.y() + 1, up.z())) {
          plants.put(up, world.block(up).orElseThrow());
        }
      }
      var below = new Position(at.x(), at.y() - 1, at.z());
      String covered = world.block(at).map(BlockState::block).orElse("");
      if (TwoBlockPlants.DRY.contains(covered) && !set.contains(below)) {
        if (is(world, below, covered)) {
          plants.put(below, world.block(below).orElseThrow());
        }
      }
    }
    for (Position at : world.stranded().apply(set)) {
      if (world.holds(at) == FixtureWorld.Holds.PLANT) {
        plants.put(at, world.block(at).orElseThrow());
      }
    }
    return plants;
  }

  private static boolean is(FixtureWorld world, Position at, String block) {
    return !world.host().containsKey(at)
        && world.block(at).filter(there -> there.block().equals(block)).isPresent();
  }
}
