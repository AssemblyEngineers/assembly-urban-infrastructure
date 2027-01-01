package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.check.EndWater;

/// A head wall of a lock or a weir: a wall across it, taken out from its side walls until the water
/// that stands against it cannot get past its end, as at the end of a wall that holds water.
final class HeadWall {
  /// The farthest a head wall runs out from the side walls to be tied in.
  private static final long REACH = 64;

  /// How many columns past the end of a head wall the water is followed, as past a wall's end.
  private static final int PAST = 4;

  /// Sets the wall in the column at these coordinates of the shape, where there is none yet.
  @FunctionalInterface
  interface Walls {
    void wall(long u, long v);
  }

  /// What the structure that the head wall belongs to says of it.
  ///
  /// @param walls how it sets a column of wall
  /// @param bottom the y of the lowest block of a column of its wall
  /// @param set whether it holds water back at a cell with a block of its own
  /// @param tight whether water gets no further at a cell that it does not set
  /// @param untied the stop for a head wall that cannot be tied in, from where that shows and the
  ///   cells that water gets past through
  record Host(
      Walls walls,
      ToLongFunction<Position> bottom,
      Predicate<Position> set,
      Predicate<Position> tight,
      BiFunction<String, List<Position>, Refusal> untied) {}

  /// Where the head wall stands and the water that it holds.
  ///
  /// @param plane the u of its outer row
  /// @param inward 1 or -1, the way along u in which its further rows lie
  /// @param rows its thickness along u
  /// @param level the y of the surface of its water
  /// @param covered whether the named body of its water covers a column, false where none is named
  record Run(long plane, long inward, long rows, long level, Predicate<Position> covered) {}

  private HeadWall() {}

  /// Lays the head wall on one side, -1 for the left and 1 for the right.
  ///
  /// @throws Refusal as [Host#untied] gives, where the water still gets past at the farthest
  static void tieIn(Host host, LockShape shape, Box site, Run run, int side) {
    long edge = shape.wallLeft(run.plane());
    for (long row = 0; row < run.rows(); row++) {
      long u = run.plane() + run.inward() * row;
      edge = side < 0 ? Math.min(edge, shape.wallLeft(u)) : Math.max(edge, shape.wallRight(u));
    }
    for (long row = 0; row < run.rows(); row++) {
      long u = run.plane() + run.inward() * row;
      long from = side < 0 ? shape.wallLeft(u) : shape.wallRight(u);
      for (long v = from; v != edge; v += side) {
        host.walls().wall(u, v + side);
      }
    }
    for (long reached = 0; reached <= REACH; reached++) {
      List<Position> open = untied(host, shape, run, side, edge);
      if (open.isEmpty()) {
        return;
      }
      if (reached == REACH) {
        throw host.untied().apply(REACH + " blocks out", open);
      }
      edge += side;
      for (long row = 0; row < run.rows(); row++) {
        Position next = shape.column(run.plane() + run.inward() * row, edge);
        if (!HostLine.contains(site, new Position(next.x(), site.min().y(), next.z()))) {
          throw host.untied().apply("at the edge of the assembly", open);
        }
      }
      for (long row = 0; row < run.rows(); row++) {
        host.walls().wall(run.plane() + run.inward() * row, edge);
      }
    }
  }

  /// The cells past the end of a head wall through which water gets past it, none where it is tied.
  /// A head wall is also not at its end while its water still lies before the next column.
  private static List<Position> untied(Host host, LockShape shape, Run run, int side, long edge) {
    Position before = shape.column(run.plane() - run.inward(), edge + side);
    if (run.covered().test(before)) {
      return List.of(new Position(before.x(), run.level(), before.z()));
    }
    var inside = new TreeSet<Position>(LockPlan.ORDER);
    var past = new LinkedHashMap<Position, Integer>();
    var front = new TreeSet<Position>(LockPlan.ORDER);
    var back = new TreeSet<Position>(LockPlan.ORDER);
    long bottom = Long.MAX_VALUE;
    for (long row = 0; row < run.rows(); row++) {
      long u = run.plane() + run.inward() * row;
      Position end = shape.column(u, edge);
      inside.add(end);
      bottom = Math.min(bottom, host.bottom().applyAsLong(end));
      for (int step = 1; step <= PAST; step++) {
        Position column = shape.column(u, edge + (long) side * step);
        past.put(column, step);
        if (row == 0) {
          front.add(column);
        }
        if (row == run.rows() - 1) {
          back.add(column);
        }
      }
    }
    return EndWater.around(
        new EndWater.End(inside, past, front, back),
        bottom,
        run.level(),
        host.set()::test,
        host.tight()::test);
  }
}
