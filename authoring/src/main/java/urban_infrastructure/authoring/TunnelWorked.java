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
/// of them is solved as ever. So is a bored one that was only raised, since what it goes by then is
/// ground that the last solve found too thin already or held as it was.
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
  /// @param half how far to each side of the line a tunnel of this type reads the ground
  /// @param bored whether the type bores every station
  /// @throws earthworks.authoring.Refusal when it does
  static void require(
      Problem problem, Ground ground, StructureLine written, long half, boolean bored) {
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
    if (built.isEmpty() || bored && raised(written, anchors, radii, built)) {
      return;
    }
    Set<Position> shaped = worked.reach(built, earthworks);
    var read = new TreeSet<Position>(ORDER);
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

  /// Whether the line is the last one in plan and lies higher at every column that was built.
  private static boolean raised(
      StructureLine written, List<Anchor> anchors, List<Long> radii, List<Formation.Row> built) {
    List<Position> corners = written.corners();
    if (anchors.size() != corners.size() || !radii.equals(written.radii())) {
      return false;
    }
    for (int i = 0; i < corners.size(); i++) {
      if (!(anchors.get(i) instanceof Anchor.At at)
          || at.position().x() != corners.get(i).x()
          || at.position().z() != corners.get(i).z()) {
        return false;
      }
    }
    List<Position> stations = written.stations();
    Map<Position, Integer> first = HostLine.firstStations(stations, 0, stations.size() - 1);
    return built.stream()
        .allMatch(row -> {
          int station = HostLine.nearest(new Position(row.x(), 0, row.z()), first);
          return stations.get(station).y() > row.topY();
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
