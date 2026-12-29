package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.SolvedCell;

/// The blocks of a laid weir and what it says of the water around them. [WeirPlan] lays a weir
/// between two waters and [WeirDamPlan] one in a dam. Columns are positions at height 0.
final class WeirLaid {
  static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::y)
          .thenComparingLong(Position::x)
          .thenComparingLong(Position::z);

  /// The blocks of a column from `bottom` to `top`.
  record Run(long bottom, long top) {}

  /// The blocks that the weir sets.
  final Map<Position, Part> cells = new TreeMap<>(ORDER);

  /// The cells that it keeps empty.
  final TreeSet<Position> emptied = new TreeSet<>(ORDER);

  /// The cells that water may be in once it is built, the crest's among them.
  final TreeSet<Position> path = new TreeSet<>(ORDER);

  /// The last cells of the waterway over the first sources of a dug channel. Water stops here,
  /// beyond the walls of the drop, so these cells need no walls of their own.
  final TreeSet<Position> outlet = new TreeSet<>(ORDER);

  /// The water cells of the crest, over its sill.
  final TreeSet<Position> crest = new TreeSet<>(ORDER);

  /// The unbroken run of blocks in each column of its walls, sill and floor.
  final Map<Position, Run> solid = new LinkedHashMap<>();

  /// The height at which each of its columns is held against an earthwork, only where it stands on
  /// ground.
  final Map<Position, Long> held = new LinkedHashMap<>();

  /// The blocks of each column that seal water against an earthwork.
  final Map<Position, Run> sealed = new LinkedHashMap<>();

  /// The cells of the upper water just above the weir, which the check follows.
  final TreeSet<Position> upstream = new TreeSet<>(ORDER);

  /// The columns that the check follows the upper water through.
  final TreeSet<Position> around = new TreeSet<>(ORDER);

  /// Those of `around` that lie past the crest.
  final TreeSet<Position> downstream = new TreeSet<>(ORDER);

  /// The cell before the opening of a dam, where no water_body is named and no source of the world
  /// feeds the opening at the crest's level. Null otherwise.
  @Nullable Position dry;

  /// Whether a dam that the weir is the spillway of fills a cell once it is built.
  Predicate<Position> dam = _ -> false;

  /// The way from the upper water to the lower one, along x or z.
  @SuppressWarnings("NullAway.Init") // Set by the plan that lays it.
  Side forward;

  /// The two corners of the line that the solved file holds.
  @SuppressWarnings("NullAway.Init") // Set by the plan that lays it.
  List<Position> corners;

  /// The y below which the check follows no water.
  long depth;

  /// The y of the highest block of the walls.
  long top;

  /// The blocks of water across the crest.
  long width;

  /// How many blocks long the crest is.
  long crestLength;

  /// The blocks of floor past the foot of the fall, before the lower water.
  long landing;

  /// How many steps that floor takes down, none where it is level or there is none.
  long steps;

  /// Fills a column from `bottom` to `top` with a part, its highest block with `cap`.
  void solid(Position column, long bottom, long top, Part part, Part cap) {
    for (long y = bottom; y <= top; y++) {
      cells.put(new Position(column.x(), y, column.z()), y == top ? cap : part);
    }
    if (bottom <= top) {
      solid.put(column, new Run(bottom, top));
    }
  }

  void empty(Position column, long from, long to) {
    for (long y = from; y <= to; y++) {
      emptied.add(new Position(column.x(), y, column.z()));
    }
  }

  void water(Position column, long from, long to) {
    for (long y = from; y <= to; y++) {
      path.add(new Position(column.x(), y, column.z()));
    }
  }

  /// The cells of the weir's blocks, as its solved file holds them.
  List<SolvedCell> solved() {
    var solved = new ArrayList<SolvedCell>();
    cells.forEach((at, part) -> solved.add(new SolvedCell(at, null, part)));
    return solved;
  }

  /// The box around everything the weir sets and keeps empty.
  List<Position> extent() {
    var all = new ArrayList<Position>(cells.keySet());
    all.addAll(emptied);
    return all;
  }
}
