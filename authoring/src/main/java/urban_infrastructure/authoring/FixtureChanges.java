package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.GroundHistory;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.lowering.Firmness;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureRoles;

/// What fixtures change beside setting their cells: the plants that would be left in pieces or on
/// nothing, the ground given back where the element stood before and no longer does, and the
/// natural blocks that rested on what goes.
///
/// @param cells the cells to clear and to give back, ordered by x, then z, then y
/// @param cleared the cells that the plan clears of plants and natural blocks
/// @param flooded the cells that the plan would empty and the game would fill
/// @param unsupported the blocks that are not the element's and that would lose what holds them as
///   its parts go, the first of them by x, then z, then y in front. They stay, and the plan judges
///   them
/// @param cover the cells of the [snow and plants][GroundCover] that go with what the plan writes
record FixtureChanges(
    List<SolvedCell> cells,
    Set<Position> cleared,
    Set<Position> flooded,
    List<Position> unsupported,
    Set<Position> cover) {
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
      Problem problem,
      FixtureWorld world,
      StructureRecord record,
      Map<Position, BlockState> set,
      Set<Position> water) {
    Map<Position, BlockState> plants = uprooted(world, set.keySet());
    var standing = new TreeMap<Position, BlockState>(ORDER);
    plants.forEach((at, plant) -> standing.put(at, record.now(at).orElse(plant)));
    set.forEach(record::write);
    plants.forEach((at, plant) -> {
      // Half of a plant of two blocks is taken by writing air, and so is a cell where a block of
      // the element's own stands in the plant's place. Any other plant only goes.
      boolean written =
          TwoBlockPlants.DRY.contains(plant.block())
              || !requireNonNull(standing.get(at)).block().equals(plant.block());
      if (written) {
        record.write(at, AIR);
      } else {
        record.remove(at);
      }
    });
    GroundHistory.Changes changes = record.finish();

    var cells = new TreeMap<Position, SolvedCell>(ORDER);
    standing.forEach((at, there) -> cells.put(at, new SolvedCell(at, there, null)));
    var cleared = new HashSet<>(plants.keySet());
    for (GroundHistory.Restoration back : changes.restorations()) {
      // The host builds over a cell of its own, and air given back to air is nothing to write.
      if (world.host().containsKey(back.cell())
          || air(back.original()) && air(back.predecessor())) {
        continue;
      }
      Part ground =
          air(back.original())
              ? null
              : Part.earth(StructureRoles.GROUND, "ground", back.original(), Firmness.YIELDING);
      cells.put(back.cell(), new SolvedCell(back.cell(), back.predecessor(), ground));
    }
    leaveOutDrownedPlants(cells, water);
    var flooded = new HashSet<Position>();
    // Plants go before the Engine is asked, so that it sees them gone, and again after for those on
    // what rested on them.
    var cover = new HashSet<Position>();
    takeCover(problem, world, record, cells, cover, flooded, set, water);
    List<Position> unsupported =
        takeWhatRestsOnWhatGoes(problem, world, record, cells, cleared, set, water);
    takeCover(problem, world, record, cells, cover, flooded, set, water);
    cleared.addAll(cover);
    StructureChanges.flood(cells, flooded, water);
    return new FixtureChanges(List.copyOf(cells.values()), cleared, flooded, unsupported, cover);
  }

  /// Takes the [plants][GroundCover] on what the element takes or replaces, but for those in the
  /// boxes that it may not touch. What the host builds or clears is the host's to see to.
  private static void takeCover(
      Problem problem,
      FixtureWorld world,
      StructureRecord record,
      Map<Position, SolvedCell> cells,
      Set<Position> cover,
      Set<Position> flooded,
      Map<Position, BlockState> set,
      Set<Position> water) {
    GroundCover.take(
        problem,
        set,
        cells,
        water,
        at -> world.host().containsKey(at) || world.cleared().contains(at),
        KeepOut.read(problem),
        record::owns,
        cover,
        flooded);
  }

  /// Takes the natural blocks that rest on what the element takes away and on nothing else, such as
  /// snow on a lamp that moves, by the rule of a structure's [pieces][LeftOnNothing]. The host's
  /// blocks stand, and what the host empties is its own to see to, so only a piece that touches a
  /// cell that the element gives up is its concern.
  ///
  /// @return the cells of the blocks that stay
  private static List<Position> takeWhatRestsOnWhatGoes(
      Problem problem,
      FixtureWorld world,
      StructureRecord record,
      Map<Position, SolvedCell> cells,
      Set<Position> cleared,
      Map<Position, BlockState> set,
      Set<Position> water) {
    var going = new LinkedHashSet<Position>();
    var put = new HashMap<Position, BlockState>(world.host());
    put.putAll(set);
    cells.forEach((at, cell) -> {
      if (cell.part() == null) {
        going.add(at);
      } else {
        put.put(at, cell.part().content());
      }
    });
    // An element that changes no cell has no piece of its own, so nothing is asked.
    if (cells.isEmpty()) {
      return List.of();
    }

    var gone = new ArrayList<Position>(going);
    gone.addAll(world.cleared());
    List<LeftOnNothing.Piece> pieces =
        LeftOnNothing.pieces(
            problem,
            gone,
            put,
            water,
            at -> !set.containsKey(at) && !world.host().containsKey(at),
            at -> LeftOnNothing.writeOff(record, cells, at),
            at -> goingWithItsSupport(problem, world, at));
    // A cell that gets ground back is given up too, whether or not that ground can stay there.
    going.addAll(cells.keySet());

    var staying = new ArrayList<Position>();
    for (LeftOnNothing.Piece piece : pieces) {
      if (!piece.touches(going)) {
        continue;
      }
      piece
          .taken()
          .forEach((at, there) -> {
            cells.put(at, new SolvedCell(at, there, null));
            cleared.add(at);
          });
      staying.addAll(piece.kept());
    }
    staying.sort(ORDER);
    return staying;
  }

  /// The block at a cell that the plan leaves on nothing, to take with it, or none where it is not
  /// one that fixtures may take.
  private static Optional<BlockState> goingWithItsSupport(
      Problem problem, FixtureWorld world, Position at) {
    BlockState there = StructureBlocks.block(problem.world(), at).orElseThrow();
    boolean natural = FixtureWorld.replaceable(world.ground()).test(there.block());
    return natural ? Optional.of(there) : Optional.empty();
  }

  /// The cells that the plan changes, as water finds them: a plant that it would wash away keeps it
  /// out of no cell.
  List<SolvedCell> asWaterFindsThem() {
    return cells.stream().map(cell -> plant(cell) ? emptied(cell) : cell).toList();
  }

  /// Puts no plant where the game would fill its cell, and no half of a tall one without the other.
  private static void leaveOutDrownedPlants(Map<Position, SolvedCell> cells, Set<Position> water) {
    for (Position at : water) {
      SolvedCell drowned = cells.get(at);
      if (drowned == null || !plant(drowned)) {
        continue;
      }
      cells.put(at, emptied(drowned));
      String block = requireNonNull(drowned.part()).content().block();
      if (!TwoBlockPlants.DRY.contains(block)) {
        continue;
      }
      for (long y : new long[] {at.y() - 1, at.y() + 1}) {
        var other = new Position(at.x(), y, at.z());
        SolvedCell half = cells.get(other);
        if (half != null
            && plant(half)
            && requireNonNull(half.part()).content().block().equals(block)) {
          cells.put(other, emptied(half));
        }
      }
    }
  }

  private static boolean plant(SolvedCell cell) {
    return cell.part() != null && StructureWater.washesAway(cell.part().content().block());
  }

  private static SolvedCell emptied(SolvedCell cell) {
    return new SolvedCell(cell.at(), cell.expected(), null);
  }

  private static boolean air(BlockState state) {
    return SupportBlocks.AIR.contains(state.block());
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
