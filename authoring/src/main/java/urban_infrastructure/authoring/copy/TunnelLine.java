package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// A straight run of open cells through a built enclosure. Each station measures its own opening,
/// so an alcove can change one measurement without changing the line of the passage.
record TunnelLine(boolean east, long along, long center, List<Opening> rows) {
  /// The floor is the last solid block under the opening.
  record Opening(long floor, int width, int height) implements Comparable<Opening> {
    @Override
    public int compareTo(Opening other) {
      int byWidth = Integer.compare(width, other.width);
      return byWidth != 0 ? byWidth : Integer.compare(height, other.height);
    }
  }

  /// Look in both directions. A floor or a roof must be built, so a natural cave needs no scan
  /// through the rock. A bridge over open ground has no enclosing sides.
  static @Nullable TunnelLine find(BoxReader.Read read, Runnable watch) {
    var scene = read.scene();
    var east = new Search(read, true);
    var south = new Search(read, false);
    int checked = 0;
    for (Position at : scene.built().keySet()) {
      if (++checked % 4096 == 0) {
        watch.run();
      }
      if (!scene.drawn().test(at)) {
        continue;
      }
      for (int sign : List.of(1, -1)) {
        var next = new Position(at.x(), at.y() + sign, at.z());
        if (scene.world().apply(next) == Ground.OPEN && scene.drawn().test(next)) {
          east.read(at, sign);
          south.read(at, sign);
        }
      }
    }
    var x = east.longest();
    var z = south.longest();
    if (x == null || z != null && z.rows.size() > x.rows.size()) {
      return z;
    }
    return x;
  }

  /// A station can have more than one opening. Keep them separate until the following station tells
  /// which of them continues.
  private record Sample(long center, Opening opening) {}

  private static final class Search {
    private final Scene scene;
    private final BoxReader.Read read;
    private final boolean east;
    private final TreeMap<Long, List<Sample>> stations = new TreeMap<>();

    Search(BoxReader.Read read, boolean east) {
      this.read = read;
      this.scene = read.scene();
      this.east = east;
    }

    private Position at(long u, long v, long y) {
      return east ? new Position(u, y, v) : new Position(v, y, u);
    }

    private boolean clear(Position at) {
      return scene.drawn().test(at)
          && scene.world().apply(at) == Ground.OPEN
          && !read.world().apply(at).equals("minecraft:water");
    }

    private boolean solid(Position at) {
      if (!scene.drawn().test(at)) {
        return false;
      }
      return switch (scene.world().apply(at)) {
        case ROCK, SOIL, BUILT -> true;
        default -> false;
      };
    }

    /// Measure a clear vertical run and its sides at mid-height. Only its leftmost column supplies
    /// a sample, so a wide opening has the same vote as a narrow one.
    void read(Position start, int sign) {
      long u = east ? start.x() : start.z();
      long v = east ? start.z() : start.x();
      int gap = 1;
      while (gap <= 64 && clear(at(u, v, start.y() + sign * gap))) {
        gap++;
      }
      var end = at(u, v, start.y() + sign * gap);
      if (gap < 3 || gap > 65 || !solid(end) || sign < 0 && scene.built().containsKey(end)) {
        return;
      }
      across(u, v, Math.min(start.y(), end.y()), gap);
    }

    private void across(long u, long v, long floor, int gap) {
      long mid = floor + gap / 2;
      if (!solid(at(u, v - 1, mid))) {
        return;
      }
      int width = 1;
      while (width <= 65 && clear(at(u, v + width, mid))) {
        width++;
      }
      if (width > 65 || !solid(at(u, v + width, mid))) {
        return;
      }
      // Between the piers of a wide bridge the ground can look like a floor. A bore
      // with a natural floor also has rock to a side or over its lining.
      if (ground(at(u, v, floor))
          && !ground(at(u, v - 1, mid))
          && !ground(at(u, v + width, mid))
          && !ground(at(u, v, floor + gap + 1))) {
        return;
      }
      var opening = new Opening(floor, width, gap - 1);
      stations
          .computeIfAbsent(u, key -> new ArrayList<>())
          .add(new Sample(v + (east ? (width - 1) / 2 : width / 2), opening));
    }

    private boolean ground(Position at) {
      var value = scene.world().apply(at);
      return value == Ground.ROCK || value == Ground.SOIL;
    }

    /// A wider opening can include a side room. Continue the earlier center only where the previous
    /// passage fits inside the new opening.
    private java.util.Optional<TunnelLine> room(
        Map<Long, List<TunnelLine>> active, Sample sample, long u) {
      return active.values().stream()
          .flatMap(List::stream)
          .filter(line -> line.along + line.rows.size() == u)
          .filter(line -> Math.abs(line.rows.getLast().floor - sample.opening.floor) <= 1)
          .filter(line ->
              Math.abs(line.center - sample.center) * 2
                  <= sample.opening.width - line.rows.getFirst().width)
          .max(Comparator.comparingInt(line -> line.rows.size()));
    }

    /// Follow the same center, allowing a single step in height. A wider side room still belongs to
    /// this run if its opening contains the passage's center.
    @Nullable TunnelLine longest() {
      var runs = new ArrayList<TunnelLine>();
      var active = new TreeMap<Long, List<TunnelLine>>();
      for (var entry : stations.entrySet()) {
        long u = entry.getKey();
        var next = new TreeMap<Long, List<TunnelLine>>();
        for (var sample : entry.getValue()) {
          var run =
              active.getOrDefault(sample.center, List.of()).stream()
                  .filter(line -> line.along + line.rows.size() == u)
                  .filter(line -> line.center == sample.center)
                  .filter(line -> Math.abs(line.rows.getLast().floor - sample.opening.floor) <= 1)
                  .findFirst();
          if (run.isEmpty()) {
            run = room(active, sample, u);
          }
          TunnelLine line;
          if (run.isPresent()) {
            line = run.orElseThrow();
            line.rows.add(sample.opening);
          } else {
            line = new TunnelLine(east, u, sample.center, new ArrayList<>(List.of(sample.opening)));
            runs.add(line);
          }
          next.computeIfAbsent(line.center, key -> new ArrayList<>()).add(line);
        }
        active = next;
      }
      return runs.stream()
          .filter(line -> line.rows.size() >= Straight.LEAST_STRETCH)
          .filter(line -> line.opening().height >= 2)
          .filter(line -> !line.closed(scene))
          .max(Comparator.comparingInt(line -> line.rows.size()))
          .orElse(null);
    }
  }

  /// An enclosed room has a built end wall across both ends of its passage.
  private boolean closed(Scene scene) {
    return blocked(scene, 0, -1) && blocked(scene, rows.size() - 1, 1);
  }

  private boolean blocked(Scene scene, int station, int sign) {
    var row = rows.get(station);
    for (int z = -(row.width - 1) / 2; z <= row.width / 2; z++) {
      var floor = world(new Position(station + sign, row.floor + 1, z));
      var above = new Position(floor.x(), floor.y() + 1, floor.z());
      if (!scene.built().containsKey(floor) && !scene.built().containsKey(above)) {
        return false;
      }
    }
    return true;
  }

  /// A passage can run on past the straight stretch. Its roof there belongs to the same tunnel,
  /// even where a change of heading puts the next center to one side.
  Position beyondRoof(int station, int sign) {
    var row = rows.get(station);
    return world(new Position(station + sign, row.floor + row.height + 1, 0));
  }

  /// A tunnel that continues under its roof has no mouth at the cut.
  boolean continues(Scene scene, int station, int sign) {
    var roof = beyondRoof(station, sign);
    var under = new Position(roof.x(), roof.y() - 1, roof.z());
    return scene.world().apply(roof) == Ground.BUILT && scene.world().apply(under) == Ground.OPEN;
  }

  /// At each end keep only the face connected to the opening in that plane. A bridge above the
  /// tunnel can touch it elsewhere without being part of the mouth.
  java.util.Set<Position> face(Scene scene, int station) {
    var row = rows.get(station);
    var cells = Scene.positions();
    var next = new java.util.ArrayDeque<Position>();
    int left = -(row.width - 1) / 2;
    int right = row.width / 2;
    for (int z = left - 1; z <= right + 1; z++) {
      for (int y = 0; y <= row.height + 1; y++) {
        if (z < left || z > right || y == 0 || y == row.height + 1) {
          next.add(new Position(station, row.floor + y, z));
        }
      }
    }
    while (!next.isEmpty()) {
      var at = next.remove();
      var world = world(at);
      if (!scene.built().containsKey(world) || !cells.add(world)) {
        continue;
      }
      for (int step : List.of(-1, 1)) {
        next.add(new Position(station, at.y() + step, at.z()));
        next.add(new Position(station, at.y(), at.z() + step));
      }
    }
    return cells;
  }

  /// The usual roof depth at the center, excluding the ends. The supports of a bridge can stand on
  /// it at a few stations without increasing the depth of the lining.
  int roofDepth(Scene scene) {
    var depths = new ArrayList<Integer>();
    for (int i = 1; i < rows.size() - 1; i++) {
      var row = rows.get(i);
      int depth = 0;
      while (scene
          .built()
          .containsKey(world(new Position(i, row.floor + row.height + depth + 1, 0)))) {
        depth++;
      }
      depths.add(depth);
    }
    return Tally.most(depths);
  }

  /// Away from the ends, count the lining separately from a span above it.
  boolean includes(Position at, java.util.Set<Position> mouths, int roofDepth) {
    var local = local(at);
    if (local.x() < 0 || local.x() >= rows.size()) {
      return false;
    }
    if (local.x() == 0 || local.x() == rows.size() - 1) {
      return mouths.contains(at);
    }
    var row = rows.get((int) local.x());
    return local.y() >= row.floor - 4
        && local.y() <= row.floor + row.height + roofDepth
        && Math.abs(local.z()) <= row.width / 2 + 4;
  }

  Opening opening() {
    return Tally.most(rows);
  }

  Position world(Position at) {
    return east
        ? new Position(along + at.x(), at.y(), center + at.z())
        : new Position(center - at.z(), at.y(), along + at.x());
  }

  Position local(Position at) {
    return east
        ? new Position(at.x() - along, at.y(), at.z() - center)
        : new Position(at.z() - along, at.y(), center - at.x());
  }
}
