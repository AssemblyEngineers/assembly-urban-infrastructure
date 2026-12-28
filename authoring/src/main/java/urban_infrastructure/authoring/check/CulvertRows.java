package urban_infrastructure.authoring.check;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The rows of a culvert, asked of the blocks as they are once the plan is applied.
final class CulvertRows {
  static final List<CheckRow> ROWS =
      List.of(
          new CheckRow(
              "clear_space_open",
              "The clear space of the barrel is open from one end to the other.",
              CulvertRows::shut),
          new CheckRow(
              "invert_level",
              "The barrel has a floor under each column, which does not step up along the flow.",
              CulvertRows::uneven),
          new CheckRow(
              "water_runs",
              "Under the water's level the barrel is one run from end to end, which water stands"
                  + " in or can run into.",
              CulvertRows::dry),
          new CheckRow(
              "water_off_fill",
              "Water in the barrel touches only the lining, other water and the channel.",
              CulvertRows::touching));

  private CulvertRows() {}

  private static CheckCulvert culvert(CheckCells cells) {
    return cells.members().culvert().orElseThrow();
  }

  /// The block of a cell once the plan is applied, or none where the snapshot lacks it.
  private static boolean finished(CheckCells cells, Position at, Predicate<BlockState> is) {
    var set = cells.set().get(at);
    if (set != null) {
      return is.test(set.state());
    }
    if (cells.request().flooded().contains(at)) {
      return false;
    }
    return cells.removed().contains(at) || cells.block(at).filter(is).isPresent();
  }

  private static boolean open(CheckCells cells, Position at) {
    if (cells.request().flooded().contains(at)) {
      return true;
    }
    return finished(cells, at, state -> CheckCells.air(state) || CheckCells.holdsWater(state));
  }

  private static boolean water(CheckCells cells, Position at) {
    if (cells.request().flooded().contains(at) || culvert(cells).planned().test(at)) {
      return true;
    }
    var set = cells.set().get(at);
    if (set != null) {
      return CheckCells.holdsWater(set.state());
    }
    return !cells.removed().contains(at)
        && cells.block(at).filter(CheckCells::holdsWater).isPresent();
  }

  private static List<Position> shut(CheckCells cells) {
    CheckCulvert culvert = culvert(cells);
    var failing = new ArrayList<Position>();
    // Where a water_body is going to be dug, Earthworks empties the ground that stands now.
    Set<Position> reached =
        reached(
            culvert.start(), culvert.clear(), at -> culvert.planned().test(at) || open(cells, at));
    culvert.clear().stream().filter(at -> !reached.contains(at)).forEach(failing::add);
    return failing;
  }

  private static List<Position> uneven(CheckCells cells) {
    CheckCulvert culvert = culvert(cells);
    var failing = new ArrayList<Position>();
    for (Position at : culvert.floor()) {
      if (finished(cells, at, state -> CheckCells.air(state) || CheckCells.holdsWater(state))) {
        failing.add(at);
      }
    }
    List<Position> stations = culvert.stations();
    long flow = Long.signum(stations.getFirst().y() - stations.getLast().y());
    for (int i = 1; i < stations.size(); i++) {
      long step = stations.get(i).y() - stations.get(i - 1).y();
      if (step != 0 && (flow == 0 || Long.signum(step) == flow)) {
        failing.add(stations.get(i));
      }
    }
    return failing;
  }

  /// The wet cells that water from the upstream end does not reach, running sideways and down
  /// through cells that hold water or are empty for it to run into. Where the bed steps down, water
  /// a block deep passes to the lower cells through the air over them.
  private static List<Position> dry(CheckCells cells) {
    CheckCulvert culvert = culvert(cells);
    List<Position> stations = culvert.stations();
    boolean backwards = stations.getLast().y() > stations.getFirst().y();
    var reached = new HashSet<Position>();
    var next = new ArrayDeque<Position>();
    for (Position at : backwards ? culvert.end() : culvert.start()) {
      if (culvert.wet().contains(at) && runs(cells, at) && reached.add(at)) {
        next.add(at);
      }
    }
    while (!next.isEmpty()) {
      Position from = next.remove();
      for (Position at : CheckCells.faces(from)) {
        if (at.y() <= from.y()
            && culvert.clear().contains(at)
            && runs(cells, at)
            && reached.add(at)) {
          next.add(at);
        }
      }
    }
    var failing = new ArrayList<Position>();
    culvert.wet().stream().filter(at -> !reached.contains(at)).forEach(failing::add);
    return failing;
  }

  private static boolean runs(CheckCells cells, Position at) {
    return culvert(cells).planned().test(at) || open(cells, at);
  }

  private static List<Position> touching(CheckCells cells) {
    CheckCulvert culvert = culvert(cells);
    var failing = new ArrayList<Position>();
    for (Position at : culvert.wet()) {
      var sides = new ArrayList<>(CheckCells.beside(at));
      sides.add(CheckCells.up(at, -1));
      for (Position side : sides) {
        if (!cells.set().containsKey(side)
            && !culvert.wet().contains(side)
            && !culvert.beyond().contains(side)
            && !(culvert.clear().contains(side) && open(cells, side))
            && !water(cells, side)) {
          failing.add(side);
        }
      }
    }
    return failing;
  }

  /// The cells of `within` that pass, reached face to face from those of `from`.
  private static Set<Position> reached(
      Set<Position> from, Set<Position> within, Predicate<Position> passes) {
    var reached = new HashSet<Position>();
    var next = new ArrayDeque<Position>();
    for (Position at : from) {
      if (within.contains(at) && passes.test(at) && reached.add(at)) {
        next.add(at);
      }
    }
    while (!next.isEmpty()) {
      for (Position at : CheckCells.faces(next.remove())) {
        if (within.contains(at) && passes.test(at) && reached.add(at)) {
          next.add(at);
        }
      }
    }
    return reached;
  }
}
