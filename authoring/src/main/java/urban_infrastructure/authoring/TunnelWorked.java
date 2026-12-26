package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.HostSlots;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Tunnel;

/// Stops a tunnel that was moved or changed over ground that an earthwork shaped for its last
/// build. Such ground shows the cutting or the fill where the hill was, and nothing that a solve
/// can read says what stood there before, so portals found from it can be wrong with nothing to
/// tell.
///
/// The last accepted formation says what was asked. Where a column it asked for is at that height
/// and `Problem.builders` names an earthwork for its ground, the ask is built, and the earthwork's
/// ground reaches from there over the columns beside it that it built too. A tunnel that reads none
/// of them is solved as ever. So is a bored one that was only raised and is no wider than it was
/// built: a station without cover lacks it at a higher line too, and the ground over what was built
/// was held as it was.
final class TunnelWorked {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x).thenComparingLong(Position::z);

  private static final int[][] BESIDE = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};

  private final Problem problem;
  private final Ground ground;
  private final Box site;

  private TunnelWorked(Problem problem, Ground ground) {
    this.problem = problem;
    this.ground = ground;
    this.site = problem.bounds();
  }

  /// Stops where the line reads ground that an earthwork shaped for the last build.
  ///
  /// @param ground the ground of the world before the tunnel
  /// @param written the line with the stretch that the design gives
  /// @param tunnel the type's own tunnel
  /// @param width the clear width
  /// @param bored whether the type bores every station
  /// @throws earthworks.authoring.Refusal when it does
  static void require(
      Problem problem,
      Ground ground,
      StructureLine written,
      TypeSpec.Tunnel tunnel,
      long width,
      boolean bored) {
    Element element = problem.element();
    Name solved = StructureMembers.SOLVED.name();
    Name formation = StructureMembers.FORMATION.name();
    if (!element.has(solved) || !element.has(formation)) {
      return;
    }
    List<Formation.Row> rows;
    List<Anchor> anchors;
    List<Long> radii;
    try {
      // A new kit moves nothing.
      if (Solved.sameDesign(
          element.dataFile(solved), Tunnel.inputs(element), StructureMembers.KIT.name())) {
        return;
      }
      var line = HostSlots.read(element.dataFile(solved)).line();
      rows = Formation.decode(element.dataFile(formation)).rows();
      anchors = line.sweep().path();
      radii = line.sweep().radii();
    } catch (LoweringRefusal | IllegalArgumentException unreadable) {
      return;
    }
    var worked = new TunnelWorked(problem, ground);
    var built = new ArrayList<Formation.Row>();
    var earthworks = new TreeSet<String>();
    worked
        .builders(rows.stream().map(row -> new Position(row.x(), 0, row.z())).toList())
        .forEach((column, by) ->
            rows.stream()
                .filter(row -> row.x() == column.x() && row.z() == column.z())
                .filter(row -> ground.surface(row.x(), row.z()) == row.topY())
                .forEach(row -> {
                  built.add(row);
                  earthworks.add(by.element().text());
                }));
    // Across the line, how far the lining and a portal reach from it.
    long walls =
        tunnel.lining().stream()
            .filter(layer ->
                layer.where() == TypeSpec.Sides.ALL || layer.where() == TypeSpec.Sides.WALLS)
            .count();
    if (built.isEmpty()
        || bored
            && raised(written, anchors, radii)
            && asWide(written, rows, width / 2 + walls + tunnel.portalOut())) {
      return;
    }
    Set<Position> shaped = worked.reach(built, earthworks);
    var read = new TreeSet<Position>(ORDER);
    long half = width / 2 + tunnel.lining().size() + tunnel.portalOut() + 2;
    for (Position at :
        CarriedDeck.surface(
            written.stations(),
            written.line().cells(2 * half + 1),
            written.first(),
            written.last())) {
      read.add(new Position(at.x(), 0, at.z()));
    }
    for (Position column : read) {
      if (shaped.contains(column)) {
        var at = new Position(column.x(), ground.surface(column.x(), column.z()), column.z());
        String reason =
            "The ground at %d, %d, %d was cut or filled for the last build of this tunnel, so the"
                + " hill that it now has to go by can't be read. Move the line clear of that"
                + " ground, solve and build, then move it to where it should be, solve and build.";
        throw new Refusal(reason.formatted(at.x(), at.y(), at.z()), new Box(at, at))
            .at(written.source());
      }
    }
  }

  /// Whether the line is the last one in plan, no corner of it lower and one higher.
  private static boolean raised(StructureLine written, List<Anchor> anchors, List<Long> radii) {
    List<Position> corners = written.corners();
    if (anchors.size() != corners.size() || !radii.equals(written.radii())) {
      return false;
    }
    boolean higher = false;
    for (int i = 0; i < corners.size(); i++) {
      if (!(anchors.get(i) instanceof Anchor.At at)
          || at.position().x() != corners.get(i).x()
          || at.position().z() != corners.get(i).z()
          || at.position().y() > corners.get(i).y()) {
        return false;
      }
      higher |= at.position().y() < corners.get(i).y();
    }
    return higher;
  }

  /// Whether the last ask reached as far from the line as a tunnel now does. An approach is asked
  /// for as wide as its portal.
  private static boolean asWide(StructureLine written, List<Formation.Row> rows, long reach) {
    List<Position> stations = written.stations();
    Map<Position, Integer> first = HostLine.firstStations(stations, 0, stations.size() - 1);
    return rows.stream()
        .anyMatch(row -> {
          var column = new Position(row.x(), 0, row.z());
          Position at = stations.get(HostLine.nearest(column, first));
          long x = row.x() - at.x();
          long z = row.z() - at.z();
          return x * x + z * z >= reach * reach;
        });
  }

  /// What built the ground of each column, where something did.
  private Map<Position, Builder> builders(List<Position> columns) {
    var asked = new ArrayList<Position>();
    for (Position column : columns) {
      asked.add(new Position(column.x(), ground.surface(column.x(), column.z()), column.z()));
    }
    var found = new TreeMap<Position, Builder>(ORDER);
    problem.builders(asked).forEach((at, by) -> found.put(new Position(at.x(), 0, at.z()), by));
    return found;
  }

  /// The columns that the earthworks' ground reaches over from what was built of the ask.
  private Set<Position> reach(List<Formation.Row> built, Set<String> earthworks) {
    var reached = new LinkedHashSet<Position>();
    built.forEach(row -> reached.add(new Position(row.x(), 0, row.z())));
    List<Position> front = List.copyOf(reached);
    while (!front.isEmpty()) {
      var next = new TreeSet<Position>(ORDER);
      for (Position column : front) {
        for (int[] step : BESIDE) {
          var at = new Position(column.x() + step[0], 0, column.z() + step[1]);
          if (!reached.contains(at) && within(at)) {
            next.add(at);
          }
        }
      }
      var found = new ArrayList<Position>();
      builders(List.copyOf(next))
          .forEach((column, by) -> {
            if (earthworks.contains(by.element().text())) {
              found.add(column);
            }
          });
      reached.addAll(found);
      front = found;
    }
    return reached;
  }

  private boolean within(Position column) {
    return column.x() >= site.min().x()
        && column.x() <= site.max().x()
        && column.z() >= site.min().z()
        && column.z() <= site.max().z();
  }
}
