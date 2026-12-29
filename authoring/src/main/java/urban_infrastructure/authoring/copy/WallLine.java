package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// A straight run of the wall's highest blocks. A line can run either way along an axis, since the
/// higher ground must be on the left. On level ground the lower coordinate comes first.
record WallLine(
    boolean alongX,
    int direction,
    long first,
    long front,
    int thick,
    List<Integer> tops,
    boolean faces,
    boolean holds,
    boolean curved) {
  /// A column of uninterrupted built blocks, highest first.
  record Column(long low, long high) {}

  /// The strip of highest blocks that continues along a single offset.
  private record Strip(long first, long last, long across, long high) {
    long length() {
      return last - first + 1;
    }
  }

  /// The two edges of a row of the top, in world coordinates.
  private record Edges(long low, long high) implements Comparable<Edges> {
    @Override
    public int compareTo(Edges other) {
      int order = Long.compare(low, other.low);
      return order == 0 ? Long.compare(high, other.high) : order;
    }
  }

  /// Find the longest uninterrupted run along either axis. Use the most frequent edges of its rows,
  /// so that a return or a buttress at a few stations cannot widen the wall.
  static @Nullable WallLine find(BoxReader.Read read, Runnable watch) {
    var columns = columns(read.scene());
    WallLine x = along(read, columns, true, watch);
    WallLine z = along(read, columns, false, watch);
    if (x == null || z != null && z.length() > x.length()) {
      return z;
    }
    return x;
  }

  /// A coping overhang can be a single block with air under it. Keep it alongside the columns that
  /// stand on the ground, but never use it alone to establish a run.
  private static Map<Position, Column> columns(Scene scene) {
    var columns = Scene.<Column>byPosition();
    scene
        .built()
        .forEach((at, state) -> {
          var flat = new Position(at.x(), 0, at.z());
          Column old = columns.get(flat);
          long low = old != null && old.high + 1 == at.y() ? old.low : at.y();
          columns.put(flat, new Column(low, at.y()));
        });
    return columns;
  }

  private static @Nullable WallLine along(
      BoxReader.Read read, Map<Position, Column> columns, boolean x, Runnable watch) {
    var rows = new TreeMap<Long, TreeMap<Long, Column>>();
    columns.forEach((at, column) ->
        rows.computeIfAbsent(x ? at.x() : at.z(), key -> new TreeMap<>())
            .put(x ? at.z() : at.x(), column));
    Strip strip = crown(rows, watch);
    if (strip == null || strip.length() < Straight.LEAST_STRETCH) {
      return null;
    }

    var edges = new ArrayList<Edges>();
    var heights = new ArrayList<Integer>();
    int standing = 0;
    for (long u = strip.first; u <= strip.last; u++) {
      var row = requireNonNull(rows.get(u));
      long top = requireNonNull(row.get(strip.across)).high;
      heights.add(Math.toIntExact(top));
      long low = strip.across;
      long high = low;
      while (level(row, low - 1, top)) {
        low--;
      }
      while (level(row, high + 1, top)) {
        high++;
      }
      edges.add(new Edges(low, high));
      if (row.subMap(low, true, high, true).values().stream()
          .anyMatch(col -> col.high - col.low >= 2)) {
        standing++;
      }
    }
    Edges common = Tally.most(edges);
    if (standing * 2 <= heights.size() || common.high - common.low >= 49) {
      return null;
    }
    strip = trim(rows, strip, common, heights);
    return oriented(read, rows, strip, common, heights, x);
  }

  /// The footing can run past the end of the top and be a longer strip. Prefer a higher strip on
  /// the same leg where the body stands under it. Keep a deck that goes on at the same height so
  /// the continuity test can see the span.
  private static @Nullable Strip crown(TreeMap<Long, TreeMap<Long, Column>> rows, Runnable watch) {
    var strip = longest(rows, watch, false);
    if (strip == null || strip.length() < Straight.LEAST_STRETCH) {
      return strip;
    }
    var body = longest(rows, watch, true);
    if (body != null
        && body.length() >= Straight.LEAST_STRETCH
        && body.length() < strip.length()
        && body.high > strip.high
        && body.across != strip.across) {
      return body;
    }
    return strip;
  }

  /// At a corner the other leg can share the coping for several stations. Keep the straight body up
  /// to the first cross row that belongs to that leg.
  private static Strip trim(
      TreeMap<Long, TreeMap<Long, Column>> rows, Strip strip, Edges common, List<Integer> heights) {
    int width = Math.toIntExact(common.high - common.low + 1);
    int first = 0;
    int last = heights.size() - 1;
    while (last > first && wider(requireNonNull(rows.get(strip.first + last)), common, width)) {
      last--;
    }
    while (first < last && wider(requireNonNull(rows.get(strip.first + first)), common, width)) {
      first++;
    }
    if (last - first + 1 < Straight.LEAST_STRETCH) {
      return strip;
    }
    long high = heights.get(last);
    heights.subList(last + 1, heights.size()).clear();
    heights.subList(0, first).clear();
    return new Strip(strip.first + first, strip.first + last, strip.across, high);
  }

  /// A cross row that runs far beyond the coping on one side belongs to a turning leg.
  private static boolean wider(TreeMap<Long, Column> row, Edges common, int width) {
    if (!row.containsKey(common.low)) {
      return false;
    }
    long high = row.get(common.low).high;
    return row.values().stream().filter(col -> col.high == high).count() > width + 2
        && row.size() >= Straight.LEAST_STRETCH;
  }

  /// Follow one column at a time through neighboring rows, where the top can step one block.
  private static @Nullable Strip longest(
      TreeMap<Long, TreeMap<Long, Column>> rows, Runnable watch, boolean tall) {
    var runs = new TreeMap<Long, Strip>();
    Strip best = null;
    for (var row : rows.entrySet()) {
      watch.run();
      long u = row.getKey();
      for (var cell : row.getValue().entrySet()) {
        if (tall && cell.getValue().high - cell.getValue().low < 2) {
          continue;
        }
        long v = cell.getKey();
        long top = cell.getValue().high;
        Strip previous = runs.get(v);
        long first =
            previous != null && previous.last + 1 == u && Math.abs(previous.high - top) <= 1
                ? previous.first
                : u;
        var run = new Strip(first, u, v, top);
        runs.put(v, run);
        if (best == null
            || run.length() > best.length()
            || run.length() == best.length() && run.high > best.high) {
          best = run;
        }
      }
    }
    return best;
  }

  /// The same top is used to measure the overhang on both sides. The front is the edge of the body,
  /// so the overhang is taken off before we place the line.
  private static @Nullable WallLine oriented(
      BoxReader.Read read,
      TreeMap<Long, TreeMap<Long, Column>> rows,
      Strip strip,
      Edges edges,
      List<Integer> heights,
      boolean x) {
    int out = overhang(rows, strip, edges, heights);
    long low = edges.low + out;
    long high = edges.high - out;
    int thick = Math.toIntExact(high - low + 1);
    if (thick < 1 || thick > 33) {
      return null;
    }

    int highGround = 0;
    int highWater = 0;
    for (long u = strip.first; u <= strip.last; u++) {
      int top = heights.get(Math.toIntExact(u - strip.first));
      highGround +=
          Long.compare(
              surface(read, at(x, u, high + 1, top), false),
              surface(read, at(x, u, low - 1, top), false));
      var row = requireNonNull(rows.get(u));
      highWater +=
          Long.compare(
              surface(read, at(x, u, row.lastKey() + 1, top), true),
              surface(read, at(x, u, row.firstKey() - 1, top), true));
    }
    int side = -Integer.signum(highGround != 0 ? highGround : highWater);
    int direction = side == 0 ? 1 : x ? side : -side;
    long front = (x ? direction : -direction) > 0 ? high : low;
    boolean curved =
        strip.length() < rows.size()
            || rows.values().stream()
                .anyMatch(row ->
                    row.containsKey(strip.across)
                        && row.values().stream()
                                .filter(column -> column.high == row.get(strip.across).high)
                                .count()
                            > edges.high - edges.low + 1 + 2 * thick);
    return new WallLine(
        x,
        direction,
        direction > 0 ? strip.first : strip.last,
        front,
        thick,
        direction > 0 ? List.copyOf(heights) : List.copyOf(heights.reversed()),
        Math.abs(highGround) * 2 > heights.size(),
        Math.abs(highWater) * 2 > heights.size(),
        curved);
  }

  /// Measure the width of the highest row that has no body beneath it.
  private static int overhang(
      TreeMap<Long, TreeMap<Long, Column>> rows, Strip strip, Edges edges, List<Integer> heights) {
    var overhang = new ArrayList<Integer>();
    for (long u = strip.first; u <= strip.last; u++) {
      var row = requireNonNull(rows.get(u));
      long top = heights.get(Math.toIntExact(u - strip.first));
      int out = 0;
      while (edges.low + out < edges.high - out
          && out < 8
          && hanging(row.get(edges.low + out), top)
          && hanging(row.get(edges.high - out), top)) {
        out++;
      }
      overhang.add(out);
    }
    return Tally.most(overhang);
  }

  private static boolean hanging(@Nullable Column column, long top) {
    return column != null && column.low == top && column.high == top;
  }

  private static boolean level(Map<Long, Column> row, long across, long top) {
    Column column = row.get(across);
    return column != null && column.high == top;
  }

  private static Position at(boolean x, long u, long v, long y) {
    return x ? new Position(u, y, v) : new Position(v, y, u);
  }

  /// The highest ground or water in a column next to the wall. A dry column has no water level.
  static long surface(BoxReader.Read read, Position at, boolean water) {
    for (long y = read.site().max().y(); y >= read.site().min().y(); y--) {
      var spot = new Position(at.x(), y, at.z());
      if (water) {
        if (read.world().apply(spot).equals("minecraft:water")) {
          return y;
        }
      } else {
        Ground ground = read.scene().world().apply(spot);
        if (ground == Ground.ROCK || ground == Ground.SOIL) {
          return y;
        }
      }
    }
    return read.site().min().y() - 1;
  }

  int length() {
    return tops.size();
  }

  /// The inverse of [#local], including the two directions along each axis.
  Position world(Position local) {
    long u = first + direction * local.x();
    long v = front + (alongX ? direction : -direction) * local.z();
    return at(alongX, u, v, local.y());
  }

  Position local(Position world) {
    long u = alongX ? world.x() : world.z();
    long v = alongX ? world.z() : world.x();
    return new Position(
        direction * (u - first), world.y(), (alongX ? direction : -direction) * (v - front));
  }
}
