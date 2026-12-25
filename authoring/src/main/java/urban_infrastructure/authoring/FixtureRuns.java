package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;

/// The runs of the role that `link` names, each from the top of one part to the top of the next on
/// its side. No run passes a skipped spot.
final class FixtureRuns {
  /// The blocks between two parts for each block that a run between them sags.
  private static final int SPAN_PER_SAG = 16;

  private static final int MOST_SAG = 3;

  private final FixtureWorld world;
  private final FixtureLimits limits;
  private final Set<Position> parts;

  private FixtureRuns(FixtureWorld world, FixtureLimits limits, Set<Position> parts) {
    this.world = world;
    this.limits = limits;
    this.parts = parts;
  }

  /// One run.
  ///
  /// @param from the place of its first part
  /// @param to the place of its second part
  /// @param cells its blocks, none where it is left out or the two parts touch
  /// @param skip why it is left out, empty when it is not
  record Run(
      FixturePlacement.Place from,
      FixturePlacement.Place to,
      Set<Position> cells,
      Optional<FixtureSkip> skip) {}

  /// The runs between the neighboring places of each side.
  ///
  /// @param places the places in the order of their stations
  /// @param parts the cells of every part, which a run keeps out of
  /// @param pouring the spots whose runs to leave out, as they would pour water out
  static List<Run> join(
      List<FixturePlacement.Place> places,
      FixtureWorld world,
      FixtureLimits limits,
      Set<Position> parts,
      Set<FixtureSpots.Spot> pouring) {
    var joiner = new FixtureRuns(world, limits, parts);
    var runs = new ArrayList<Run>();
    for (int side : places.stream().map(place -> place.spot().side()).distinct().toList()) {
      List<FixturePlacement.Place> row =
          places.stream().filter(place -> place.spot().side() == side).toList();
      for (int i = 1; i < row.size(); i++) {
        FixturePlacement.Place from = row.get(i - 1);
        FixturePlacement.Place to = row.get(i);
        if (from.skip().isEmpty() && to.skip().isEmpty()) {
          Run run = joiner.join(from, to);
          boolean pours = run.skip().isEmpty() && pouring.contains(from.spot());
          runs.add(pours ? new Run(from, to, Set.of(), Optional.of(FixtureSkip.WOULD_POUR)) : run);
        }
      }
    }
    return runs;
  }

  /// The sagging run, or the straight one where the sagging one meets something.
  private Run join(FixturePlacement.Place from, FixturePlacement.Place to) {
    Position start = top(from, to.spot().at());
    Position end = top(to, start);
    int sag = Math.min(MOST_SAG, (to.spot().station() - from.spot().station()) / SPAN_PER_SAG);

    Set<Position> cells = path(from, to, start, end, sag);
    // With no column between them, two parts at one height touch and need no run.
    if (cells.isEmpty() && start.y() != end.y()) {
      return new Run(from, to, cells, Optional.of(FixtureSkip.NO_GAP));
    }
    Optional<FixtureSkip> skip = unfit(cells);
    if (skip.isPresent() && sag > 0) {
      cells = path(from, to, start, end, 0);
      skip = unfit(cells);
    }
    return new Run(from, to, skip.isPresent() ? Set.of() : cells, skip);
  }

  /// The highest cell of a part, the nearest to another cell of several.
  private static Position top(FixturePlacement.Place place, Position toward) {
    return place.cells().keySet().stream()
        .max(
            Comparator.comparingLong(Position::y)
                .thenComparing(at -> -apart(at, toward))
                .thenComparing(Position::x, Comparator.reverseOrder())
                .thenComparing(Position::z, Comparator.reverseOrder()))
        .orElseThrow();
  }

  private static long apart(Position at, Position other) {
    long x = at.x() - other.x();
    long z = at.z() - other.z();
    return x * x + z * z;
  }

  /// The cells from the side of one part to the side of the other. Each column of the straight way
  /// between the two tops has a height, and where it differs from the one before, the column holds
  /// the cells between, so that the run's cells share faces.
  private static Set<Position> path(
      FixturePlacement.Place from,
      FixturePlacement.Place to,
      Position start,
      Position end,
      int sag) {
    List<Position> columns = columns(start, end);
    int leaves = 0;
    while (leaves + 1 < columns.size()
        && from.cells().containsKey(at(columns.get(leaves + 1), start.y()))) {
      leaves++;
    }
    int meets = leaves;
    while (!to.cells().containsKey(at(columns.get(meets), end.y()))) {
      meets++;
    }

    var cells = new LinkedHashSet<Position>();
    long steps = meets - leaves;
    long before = start.y();
    for (long step = 1; step < steps; step++) {
      long height = height(start.y(), end.y(), sag, step, steps);
      Position column = columns.get((int) (leaves + step));
      for (long y = Math.min(before, height); y <= Math.max(before, height); y++) {
        cells.add(at(column, y));
      }
      before = height;
    }
    return cells;
  }

  /// The height at a step of a run. The first and the last column are at the heights of the parts
  /// they meet, and between them a line from one to the other hangs like a parabola.
  private static long height(long start, long end, int sag, long step, long steps) {
    if (step == steps - 1) {
      return end;
    }
    if (step == 1) {
      return start;
    }
    long square = steps * steps;
    long scaled = start * square + (end - start) * step * steps - 4 * sag * step * (steps - step);
    return Math.floorDiv(2 * scaled + square, 2 * square);
  }

  /// The columns of the straight way between two cells, each sharing a side with the next.
  private static List<Position> columns(Position start, Position end) {
    long alongX = Math.abs(end.x() - start.x());
    long alongZ = Math.abs(end.z() - start.z());
    long x = start.x();
    long z = start.z();
    var columns = new ArrayList<Position>();
    columns.add(new Position(x, 0, z));
    long stepsX = 0;
    long stepsZ = 0;
    while (stepsX < alongX || stepsZ < alongZ) {
      if ((1 + 2 * stepsX) * alongZ < (1 + 2 * stepsZ) * alongX) {
        x += Long.signum(end.x() - start.x());
        stepsX++;
      } else {
        z += Long.signum(end.z() - start.z());
        stepsZ++;
      }
      columns.add(new Position(x, 0, z));
    }
    return columns;
  }

  private static Position at(Position column, long y) {
    return new Position(column.x(), y, column.z());
  }

  /// Why a run cannot pass through these cells, or nothing when it can. It passes through air only,
  /// so that it clears the ground.
  private Optional<FixtureSkip> unfit(Set<Position> cells) {
    Optional<FixtureSkip> first = Optional.empty();
    for (Position at : cells) {
      Optional<FixtureSkip> reason = limits.kept(at);
      if (reason.isEmpty() && (parts.contains(at) || world.holds(at) != FixtureWorld.Holds.AIR)) {
        reason = Optional.of(FixtureSkip.MEETS_BLOCK);
      }
      if (reason.isPresent() && (first.isEmpty() || reason.get().compareTo(first.get()) < 0)) {
        first = reason;
      }
    }
    return first;
  }
}
