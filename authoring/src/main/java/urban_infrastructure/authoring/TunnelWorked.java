package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.LongStream;
import java.util.stream.Stream;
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
  /// The road that a tunnel carries or crosses is solved again when the ground under it changes, so
  /// what it saves then is not compared. Of the carried one, the line and the width are.
  ///
  /// @param ground the ground of the world before the tunnel
  /// @param written the line with the stretch that the design gives
  /// @param tunnel the type's own tunnel
  /// @param request what the type is laid with
  /// @param bored whether the type bores every station
  /// @throws earthworks.authoring.Refusal when it does
  static void require(
      Problem problem,
      Ground ground,
      StructureLine written,
      TypeSpec.Tunnel tunnel,
      TypeRequest request,
      boolean bored) {
    Last last = Last.read(problem.element()).orElse(null);
    // A line of its own is in the element's digest.
    if (last == null
        || last.same()
            && (!(request.deck() instanceof TypeDeck.Carried deck)
                || last.kept(written)
                    && !last.risen(written)
                    && asWide(written, last.deck(), deck.width() / 2))) {
      return;
    }
    var worked = new TunnelWorked(problem, ground);
    var earthworks = new TreeSet<String>();
    List<Formation.Row> built = worked.built(last.rows(), earthworks);
    long width = TunnelPortals.width(request, tunnel);
    if (built.isEmpty()
        || bored
            && last.kept(written)
            && last.risen(written)
            && last.asWide(written, tunnel, width)) {
      return;
    }
    Set<Position> shaped = worked.reach(built, earthworks);
    long half = width / 2 + tunnel.lining().size() + tunnel.portalOut() + 2;
    for (Position column : read(written, half)) {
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

  /// The columns that the line reads the ground of, to a half width.
  private static Set<Position> read(StructureLine written, long half) {
    var read = new TreeSet<Position>(ORDER);
    for (Position at :
        CarriedDeck.surface(
            written.stations(),
            written.line().cells(2 * half + 1),
            written.first(),
            written.last())) {
      read.add(new Position(at.x(), 0, at.z()));
    }
    return read;
  }

  /// The rows that are built: the ground is at their height, and something wrote it.
  ///
  /// @param earthworks gets the names of what wrote it
  private List<Formation.Row> built(List<Formation.Row> rows, Set<String> earthworks) {
    var built = new ArrayList<Formation.Row>();
    builders(rows.stream().map(row -> new Position(row.x(), 0, row.z())).toList())
        .forEach((column, by) ->
            rows.stream()
                .filter(row -> row.x() == column.x() && row.z() == column.z())
                .filter(row -> ground.surface(row.x(), row.z()) == row.topY())
                .forEach(row -> {
                  built.add(row);
                  earthworks.add(by.element().text());
                }));
    return built;
  }

  /// What the last accepted solve says of the tunnel.
  ///
  /// @param same whether it was made from the tunnel and its type as they are
  /// @param anchors the corners of its line
  /// @param carried where it held up the road that it carries
  /// @param rows what it asked of an earthwork
  private record Last(
      boolean same,
      List<Anchor> anchors,
      List<Long> radii,
      List<Box> carried,
      List<Formation.Row> rows) {
    /// What the element saved, empty before its first solve is accepted and where the files cannot
    /// be read.
    static Optional<Last> read(Element element) {
      Name solved = StructureMembers.SOLVED.name();
      Name formation = StructureMembers.FORMATION.name();
      if (!element.has(solved) || !element.has(formation)) {
        return Optional.empty();
      }
      try {
        HostSlots file = HostSlots.read(element.dataFile(solved));
        // A tunnel that was taken out has no line, and nothing of it says how the next one reaches.
        if (file.line() == null) {
          return Optional.empty();
        }
        boolean same =
            Solved.sameDesign(
                element.dataFile(solved),
                Tunnel.inputs(element),
                StructureMembers.KIT.name(),
                StructureMembers.CARRIES.name(),
                Tunnel.CROSSES.name());
        return Optional.of(
            new Last(
                same,
                file.line().sweep().path(),
                file.line().sweep().radii(),
                file.carried(),
                Formation.decode(element.dataFile(formation)).rows()));
      } catch (LoweringRefusal | IllegalArgumentException unreadable) {
        return Optional.empty();
      }
    }

    /// Whether the last ask reached as far from the line as a tunnel now does, to the far side of
    /// its portal.
    boolean asWide(StructureLine written, TypeSpec.Tunnel tunnel, long width) {
      long walls =
          tunnel.lining().stream()
              .filter(layer ->
                  layer.where() == TypeSpec.Sides.ALL || layer.where() == TypeSpec.Sides.WALLS)
              .count();
      return TunnelWorked.asWide(
          written,
          rows.stream().map(row -> new Position(row.x(), 0, row.z())),
          width / 2 + walls + tunnel.portalOut());
    }

    /// Whether the line is the last one in plan and no corner of it is lower.
    boolean kept(StructureLine written) {
      List<Position> corners = written.corners();
      if (anchors.size() != corners.size() || !radii.equals(written.radii())) {
        return false;
      }
      for (int i = 0; i < corners.size(); i++) {
        if (!(anchors.get(i) instanceof Anchor.At at)
            || at.position().x() != corners.get(i).x()
            || at.position().z() != corners.get(i).z()
            || at.position().y() > corners.get(i).y()) {
          return false;
        }
      }
      return true;
    }

    /// Whether a corner of a line that is kept is higher than it was.
    boolean risen(StructureLine written) {
      for (int i = 0; i < written.corners().size(); i++) {
        if (anchors.get(i) instanceof Anchor.At at
            && at.position().y() < written.corners().get(i).y()) {
          return true;
        }
      }
      return false;
    }

    /// The columns of the road's deck.
    Stream<Position> deck() {
      return carried.stream()
          .flatMap(box ->
              LongStream.rangeClosed(box.min().x(), box.max().x())
                  .boxed()
                  .flatMap(x ->
                      LongStream.rangeClosed(box.min().z(), box.max().z())
                          .mapToObj(z -> new Position(x, 0, z))));
    }
  }

  /// Whether one of the columns that the last solve took lies as far from the line as is now asked.
  private static boolean asWide(StructureLine written, Stream<Position> columns, long reach) {
    List<Position> stations = written.stations();
    Map<Position, Integer> first = HostLine.firstStations(stations, 0, stations.size() - 1);
    return columns.anyMatch(column -> {
      Position at = stations.get(HostLine.nearest(column, first));
      long x = column.x() - at.x();
      long z = column.z() - at.z();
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
