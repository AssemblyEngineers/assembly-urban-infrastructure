package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;

/// A rib takes one block in each row across a tunnel. A station's stretch can have several blocks
/// in a row, and a row between stretches can belong to the Engine's filling alone.
final class TunnelRibs {
  private final Frame frame;
  private final Map<Position, LoweredCell> lining;
  private final Set<Position> clear;
  private final Set<Position> rim;
  private final long deep;
  private final Set<Position> chosen = new LinkedHashSet<>();

  private TunnelRibs(
      Frame frame,
      Map<Position, LoweredCell> lining,
      List<Position> clear,
      Set<Position> rim,
      long deep) {
    this.frame = frame;
    this.lining = lining;
    this.clear = new HashSet<>(clear);
    this.rim = rim;
    this.deep = deep;
  }

  /// A single cell of the rib wins over the sweep by rank. Replace any single lining cell already
  /// there so the solved file still has each position only once.
  static void lay(
      Frame frame,
      List<Position> clear,
      Set<Position> rim,
      List<Integer> rings,
      Part rib,
      long deep) {
    var sweep = Emitter.sweep(frame, frame.columns, List.of(), List.of());
    var lining = DeckGaps.lower(frame, List.of(sweep));
    var ribs = new TunnelRibs(frame, lining, clear, rim, deep);
    int thick = (int) frame.spec.tunnel().ribLong();
    for (int i = 0; i < rings.size(); i += thick) {
      ribs.band(rings.subList(i, i + thick));
      for (Position at : ribs.chosen) {
        frame.loose.merge(at, new Spare.Held(PartClasses.RIB, 0, rib), Spare::winner);
      }
      ribs.chosen.clear();
    }
  }

  /// Adjacent stations can take different steps around a stair. Fill the interval between their
  /// lines in each row so that even the outer side of a bend has no holes.
  private void band(List<Integer> stations) {
    for (int station : stations) {
      ring(station);
    }
    if (stations.size() == 1) {
      return;
    }
    var line = frame.request.line().stations();
    int middle = stations.get(stations.size() / 2);
    Position from = line.get(Math.max(0, middle - 4));
    Position to = line.get(Math.min(line.size() - 1, middle + 4));
    boolean alongX = Math.abs(to.x() - from.x()) >= Math.abs(to.z() - from.z());
    var rows = new LinkedHashMap<Position, List<Long>>();
    for (Position p : chosen) {
      Position key = alongX ? new Position(0, p.y(), p.z()) : new Position(p.x(), p.y(), 0);
      rows.computeIfAbsent(key, _ -> new ArrayList<>()).add(alongX ? p.x() : p.z());
    }
    rows.forEach((row, ends) -> {
      ends.sort(Comparator.naturalOrder());
      for (long k = ends.getFirst() + 1; k < ends.getLast(); k++) {
        take(alongX ? new Position(k, row.y(), row.z()) : new Position(row.x(), row.y(), k));
      }
    });
  }

  /// Use a short chord of the walk for the heading. A single face step would make even a straight
  /// diagonal alternate between two directions.
  private void ring(int station) {
    List<Position> line = frame.request.line().stations();
    Position center = line.get(station);
    Position before = line.get(Math.max(0, station - 4));
    Position after = line.get(Math.min(line.size() - 1, station + 4));
    long dx = after.x() - before.x();
    long dz = after.z() - before.z();
    if (dx == 0 && dz == 0) {
      return;
    }
    for (int sign : new int[] {-1, 1}) {
      half(center, sign * dx, sign * dz);
    }
  }

  /// The nearest route to a column so far. Only the last column can affect which steps follow.
  private record Route(Position at, Route previous, long cost) {}

  /// Walk outward one row at a time. A slanted mouth can cut off the ideal crossing, so keep the
  /// cheapest route to each reachable column until a route meets the wall.
  private void half(Position center, long dx, long dz) {
    boolean alongX = Math.abs(dx) >= Math.abs(dz);
    var paths = new LinkedHashMap<Position, Route>();
    Route start = new Route(center, null, 0);
    paths.put(center, start);
    Route best = null;
    Route partial = start;
    long limit = frame.right - frame.left + 2;
    for (long row = 1; row <= limit && !paths.isEmpty(); row++) {
      var next = new LinkedHashMap<Position, Route>();
      for (Route path : paths.values()) {
        for (int step = -1; step <= 1; step++) {
          long x = path.at().x() + (alongX ? step : -Long.signum(dz));
          long z = path.at().z() + (alongX ? Long.signum(dx) : step);
          var at = new Position(x, center.y(), z);
          long error = (x - center.x()) * dx + (z - center.z()) * dz;
          long cost = path.cost() + error * error;
          if (best != null && cost >= best.cost()) {
            continue;
          }
          var route = new Route(at, path, cost);
          if (clear.contains(new Position(x, center.y() + 1, z))) {
            next.merge(at, route, (a, b) -> a.cost() <= b.cost() ? a : b);
          } else if (lining.containsKey(new Position(x, center.y() + 1, z))) {
            best = route;
          }
        }
      }
      paths = next;
      if (!paths.isEmpty()) {
        partial =
            paths.values().stream()
                .min(java.util.Comparator.comparingLong(Route::cost))
                .orElseThrow();
      }
    }
    paint(best == null ? partial : best, best != null);
  }

  /// Both horizontal runs use the same columns. Only the end climbs the wall.
  private void paint(Route end, boolean wall) {
    long floor = end.at().y() - deep;
    long roof = end.at().y() + frame.spec.tunnel().clearHeight() + 1;
    if (wall) {
      for (long y = floor + 1; y < roof; y++) {
        take(new Position(end.at().x(), y, end.at().z()));
      }
    }
    for (Route path = end; path != null; path = path.previous()) {
      take(new Position(path.at().x(), floor, path.at().z()));
      take(new Position(path.at().x(), roof, path.at().z()));
    }
  }

  /// Only a block of the lining itself can change. The portal face, lights, guides and braces keep
  /// their places.
  private void take(Position at) {
    LoweredCell cell = lining.get(at);
    if (cell == null || rim.contains(at) || cell.part().isEmpty()) {
      return;
    }
    Part part = cell.part().get();
    String tag = part.tag();
    if (!Closing.air(part)
        && tag.compareTo(PartClasses.tag(PartClasses.PORTAL)) > 0
        && tag.compareTo(PartClasses.tag(PartClasses.RIB)) < 0) {
      chosen.add(at);
    }
  }
}
