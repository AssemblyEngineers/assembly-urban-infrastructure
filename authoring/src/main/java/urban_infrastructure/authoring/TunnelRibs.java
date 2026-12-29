package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureForms;

/// A rib takes one block in each row across a tunnel. A station's stretch can have several blocks
/// in a row, and a row between stretches can belong to the Engine's filling alone.
final class TunnelRibs {
  private final Frame frame;
  private final Map<Position, LoweredCell> lining;
  private final Set<Position> clear;
  private final Set<Position> rim;
  private final long deep;
  private final Set<Position> chosen = new LinkedHashSet<>();
  private final Set<Position> band = new LinkedHashSet<>();
  private final Set<Position> nearby = new HashSet<>();
  private boolean separate;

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
    this.separate =
        frame.spec.requiredTunnel().ribEvery() - frame.spec.requiredTunnel().ribLong() > 3;
  }

  /// A single cell of the rib wins over the sweep by rank. Replace any single lining cell already
  /// there so the solved file still has each position only once.
  static void lay(
      Frame frame,
      Form.Sweep sweep,
      List<SolvedCell> cells,
      List<Position> clear,
      Set<Position> rim,
      List<Integer> rings,
      Part rib,
      long deep) {
    var lining = DeckGaps.lower(frame, StructureForms.forms(Closing.bare(sweep), cells));
    var ribs = new TunnelRibs(frame, lining, clear, rim, deep);
    int thick = (int) frame.spec.requiredTunnel().ribLong();
    var bands = new ArrayList<List<Integer>>();
    for (int i = 0; i < rings.size(); i += thick) {
      bands.add(rings.subList(i, i + thick));
    }
    bands.sort(
        Comparator.comparingInt(
            band -> Math.max(frame.first - band.getFirst(), band.getLast() - frame.last())));
    for (var band : bands) {
      ribs.band(band);
    }
    cells.removeIf(cell -> ribs.chosen.contains(cell.at()));
    for (Position at : ribs.chosen) {
      cells.add(new SolvedCell(at, null, rib));
    }
  }

  /// Adjacent stations can take different steps around a stair. Fill the interval between their
  /// lines in each row so that even the outer side of a bend has no holes.
  private void band(List<Integer> stations) {
    for (int station : stations) {
      ring(station);
    }
    if (stations.size() > 1) {
      fill(stations);
    }
    band.stream().filter(this::available).forEach(chosen::add);
    if (separate) {
      rememberBand();
    }
    band.clear();
  }

  /// Keep neighboring rings apart when their spacing leaves room. A short bay can bring two lines
  /// into contact on the inside of a bend.
  private void rememberBand() {
    for (Position p : band) {
      for (long x = p.x() - 1; x <= p.x() + 1; x++) {
        for (long z = p.z() - 1; z <= p.z() + 1; z++) {
          nearby.add(new Position(x, p.y(), z));
        }
      }
    }
  }

  /// Join the outermost cells of each row of this band.
  private void fill(List<Integer> stations) {
    var line = frame.request.line().stations();
    int middle = stations.get(stations.size() / 2);
    Position from = line.get(Math.max(0, middle - 4));
    Position to = line.get(Math.min(line.size() - 1, middle + 4));
    boolean alongX = Math.abs(to.x() - from.x()) >= Math.abs(to.z() - from.z());
    var rows = new LinkedHashMap<Position, List<Long>>();
    for (Position p : band) {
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
    Position before = line.get(Math.max(0, station - 4));
    Position after = line.get(Math.min(line.size() - 1, station + 4));
    long dx = after.x() - before.x();
    long dz = after.z() - before.z();
    if (dx == 0 && dz == 0) {
      return;
    }
    Pair best = route(station, dx, dz);
    // A short stretch can leave no room between rings. Keep the same rule for finding
    // and painting the crossing, then let the next station try to keep its distance.
    boolean keepApart = separate;
    if (best == null && separate) {
      separate = false;
      best = route(station, dx, dz);
    }
    if (best != null) {
      paint(best.left());
      paint(best.right());
    }
    separate = keepApart;
  }

  /// At a mouth the nominal center can lie on the rim itself. Search inward only as far as half a
  /// bay, leaving the next ring its own place.
  private @Nullable Pair route(int station, long dx, long dz) {
    List<Position> line = frame.request.line().stations();
    int inward = station < (frame.first + frame.last()) / 2 ? 1 : -1;
    int reach =
        (int) Math.min(frame.spec.requiredTunnel().ribEvery() / 2, frame.right - frame.left + 1);
    Pair best = null;

    for (int move = 0; move <= reach; move++) {
      int index = station + move * inward;
      if (index < frame.first || index > frame.last()) {
        break;
      }
      Position center = line.get(index);
      Position start = crossing(center.x(), center.z(), center.y());
      if (start == null || !clear.contains(new Position(start.x(), start.y() + 1, start.z()))) {
        continue;
      }
      Pair pair = crossing(start, dx, dz, move);
      if (pair != null && (best == null || pair.cost() < best.cost())) {
        best = pair;
        if (move == 0 && !nearRim(best.left().at()) && !nearRim(best.right().at())) {
          break;
        }
      }
    }
    return best;
  }

  /// The two halves of a complete ring, ranked by how far they stray from the crossing.
  private record Pair(Route left, Route right, long cost) {}

  /// Try the dominant axis first. Around a stair at a mouth the other axis can give the only line
  /// that reaches both walls. Prefer a complete line through the station itself.
  private @Nullable Pair crossing(Position start, long dx, long dz, int move) {
    boolean alongX = Math.abs(dx) >= Math.abs(dz);
    Pair best = null;
    for (boolean axis : new boolean[] {alongX, !alongX}) {
      if ((axis ? dx : dz) == 0) {
        continue;
      }
      Route a = half(start, -dx, -dz, axis);
      Route b = half(start, dx, dz, axis);
      if (a == null || b == null) {
        continue;
      }
      long cost = a.cost() + b.cost() + (long) move * move * (dx * dx + dz * dz);
      if (best == null || cost < best.cost()) {
        best = new Pair(a, b, cost);
      }
      if (move == 0 && !nearRim(a.at()) && !nearRim(b.at())) {
        break;
      }
    }
    return best;
  }

  /// The nearest route to a column so far. Only the last column can affect which steps follow.
  private record Route(Position at, @Nullable Route previous, long cost) {}

  /// Walk outward one row at a time. A slanted mouth can cut off the ideal crossing, so keep the
  /// cheapest route to each reachable column until a route meets the wall.
  private @Nullable Route half(Position center, long dx, long dz, boolean alongX) {
    var paths = new LinkedHashMap<Position, Route>();
    Route start = new Route(center, null, 0);
    paths.put(center, start);
    Route best = null;
    long limit = frame.right - frame.left + 2;
    for (long row = 1; row <= limit && !paths.isEmpty(); row++) {
      var next = new LinkedHashMap<Position, Route>();
      for (Route path : paths.values()) {
        for (int step = -1; step <= 1; step++) {
          long x = path.at().x() + (alongX ? step : -Long.signum(dz));
          long z = path.at().z() + (alongX ? Long.signum(dx) : step);
          long error = (x - center.x()) * dx + (z - center.z()) * dz;
          long cost = path.cost() + error * error;
          if (best != null && cost >= best.cost()) {
            continue;
          }
          Position at = crossing(x, z, path.at().y());
          if (at == null) {
            continue;
          }
          var route = new Route(at, path, cost);
          if (clear.contains(new Position(x, at.y() + 1, z))) {
            next.merge(at, route, (a, b) -> a.cost() <= b.cost() ? a : b);
          } else {
            best = endpoint(route, best);
          }
        }
      }
      paths = next;
    }
    return best;
  }

  /// Prefer the inward face of the wall over one next to a portal wing.
  private @Nullable Route endpoint(Route route, @Nullable Route best) {
    if (!wall(route.at())) {
      return best;
    }
    long cost = route.cost() + (nearRim(route.at()) ? 10000 : 0);
    return best == null || cost < best.cost()
        ? new Route(route.at(), route.previous(), cost)
        : best;
  }

  /// The ends of the line meet the inward face of a wall. At the mouth a corner of a wing may
  /// otherwise look like a wall even though it has no clear column beside it.
  private boolean wall(Position at) {
    var middle = new Position(at.x(), at.y() + 1, at.z());
    return Closing.beside(middle).stream()
        .filter(side -> side.y() == middle.y())
        .anyMatch(clear::contains);
  }

  private boolean nearRim(Position at) {
    return !rim.isEmpty()
        && Closing.beside(new Position(at.x(), at.y() + 1, at.z())).stream()
            .anyMatch(rim::contains);
  }

  /// Follow the actual floor and roof. A column of the bore can have an extra clear block at a
  /// step, so its lowest and highest clear blocks need not be exactly one height apart.
  private @Nullable Position crossing(long x, long z, long previous) {
    long height = frame.spec.requiredTunnel().clearHeight();
    for (int offset : new int[] {0, -1, 1}) {
      long y = previous + offset;
      if (clear.contains(new Position(x, y + 1, z))
          && !clear.contains(new Position(x, y, z))
          && supported(new Position(x, y - deep, z))
          && supported(new Position(x, roof(x, y, z), z))) {
        return new Position(x, y, z);
      }
    }
    for (long y = previous - deep; y <= previous + height + 1; y++) {
      if (!supported(new Position(x, y, z))) {
        return null;
      }
    }
    return new Position(x, previous, z);
  }

  private long roof(long x, long floor, long z) {
    long y = floor + frame.spec.requiredTunnel().clearHeight() + 1;
    while (clear.contains(new Position(x, y, z))) {
      y++;
    }
    return y;
  }

  /// Both horizontal runs use the same columns. Only the end climbs the wall.
  private void paint(Route end) {
    long floor = end.at().y() - deep;
    long roof = end.at().y() + frame.spec.requiredTunnel().clearHeight() + 1;
    for (long y = floor + 1; y < roof; y++) {
      take(new Position(end.at().x(), y, end.at().z()));
    }
    for (Route path = end; path != null; path = path.previous()) {
      Position p = path.at();
      take(new Position(p.x(), p.y() - deep, p.z()));
      take(new Position(p.x(), roof(p.x(), p.y(), p.z()), p.z()));
    }
  }

  /// Only a block of the lining itself can change. The portal face, lights, guides and braces keep
  /// their places.
  private void take(Position at) {
    if (supported(at)) {
      band.add(at);
    }
  }

  private boolean available(Position at) {
    return requireNonNull(lining.get(at))
            .part()
            .orElseThrow()
            .tag()
            .compareTo(PartClasses.tag(PartClasses.RIB))
        < 0;
  }

  /// A higher-ranked block, such as a lamp, can stand in the line without moving the rest of it.
  private boolean supported(Position at) {
    LoweredCell cell = lining.get(at);
    if (cell == null || rim.contains(at) || cell.part().isEmpty()) {
      return false;
    }
    Part part = cell.part().get();
    String tag = part.tag();
    return !Closing.air(part)
        && tag.compareTo(PartClasses.tag(PartClasses.PORTAL)) > 0
        && (!separate || !nearby.contains(at));
  }
}
