package urban_infrastructure.authoring;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.RangeLine;
import org.assemblyengine.authoring.api.ToolInputRefused;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureMembers;

/// What the tools that place an element along a line read the same way: a drawn path and a range of
/// stations.
final class PlacingInputs {
  private PlacingInputs() {}

  /// The two ends of a stretch as a range gives them.
  record Stations(long from, long to) {}

  /// How a tool writes the ends of a stretch. A new element takes positions on a road whose line
  /// the tool knows, and stations elsewhere. A saved one keeps the form it has.
  ///
  /// @param fresh whether the design does not have the element yet
  /// @param fromAt whether a saved element gives its first end as a position
  /// @param toAt whether a saved element gives its last end as a position
  record Forms(boolean fresh, boolean fromAt, boolean toAt) {
    static final Forms NEW = new Forms(true, false, false);

    /// An end that a saved element leaves out takes the form of the other, and a station where it
    /// leaves both out.
    static Forms of(Element element) {
      boolean fromAt = element.has(StructureMembers.FROM_AT.name());
      boolean toAt = element.has(StructureMembers.TO_AT.name());
      return new Forms(
          false,
          fromAt || toAt && !element.has(StructureMembers.FROM.name()),
          toAt || fromAt && !element.has(StructureMembers.TO.name()));
    }
  }

  /// How many radii the design writes, or -1 when it writes none.
  static int radii(Element element) {
    var radius = StructureMembers.RADIUS.name();
    return element.has(radius) ? element.integers(radius).size() : -1;
  }

  /// Whether the design gives either end of a stretch, as a station or as a position.
  static boolean givesEnd(Element element) {
    return element.has(StructureMembers.FROM.name())
        || element.has(StructureMembers.TO.name())
        || StretchEnds.givesPosition(element);
  }

  /// The line on which a client can point at the stations of a picked host, or none where the host
  /// does not itself write a line that gives every station its height, or has more stations than a
  /// line can show. The client takes typed stations either way.
  ///
  /// @param member the member of the host that holds its corners
  static List<RangeLine> stationLines(Name range, Element host, Name member) {
    Optional<LaidLine> laid;
    try {
      laid = HostLine.path(host, member, RangeLine.MAX_CELLS);
    } catch (HostLine.Refusal unreadable) {
      return List.of();
    }
    // A rounded line can have more than its fewest stations, so what was laid is counted too.
    if (laid.isEmpty() || laid.orElseThrow().stations().size() > RangeLine.MAX_CELLS) {
      return List.of();
    }
    return List.of(new RangeLine(range, 0, laid.orElseThrow().stations()));
  }

  /// Whether the points can be a path: at least two, no two in a row in one column, and as many
  /// inner corners as the design has radii for.
  ///
  /// @param radii how many radii the design writes, or -1 when it writes none
  static boolean drawable(List<Position> points, int radii) {
    if (points.size() < 2
        || points.size() > LaidLine.MAX_CORNERS
        || radii >= 0 && radii != points.size() - 2) {
      return false;
    }
    for (int i = 1; i < points.size(); i++) {
      if (points.get(i).x() == points.get(i - 1).x()
          && points.get(i).z() == points.get(i - 1).z()) {
        return false;
      }
    }
    return true;
  }

  /// The edit that writes the points as a path.
  static Edit path(List<Position> points) {
    return new Edit(
        StructureMembers.PATH.name(),
        points.stream().map(PlacingInputs::text).collect(Collectors.joining(",", "[", "]")));
  }

  private static String text(Position at) {
    return "[" + at.x() + "," + at.y() + "," + at.z() + "]";
  }

  /// The stations of the stretch from one end of a range to the other.
  ///
  /// @throws ToolInputRefused unless the two are whole stations of a line, the first below the last
  static Stations stations(Rational from, Rational to) {
    if (from.denominator() != 1
        || to.denominator() != 1
        || from.numerator() < 0
        || from.numerator() >= to.numerator()
        || to.numerator() >= Solved.MAX_STATIONS) {
      throw new ToolInputRefused();
    }
    return new Stations(from.numerator(), to.numerator());
  }

  /// Why stations for an end written as a position are refused on a road without cells.
  ///
  /// @param picked whether a road is picked, whose line the tool then cannot read
  static String withoutRoad(boolean picked) {
    String end = "An end of this stretch is a position, ";
    return picked
        ? end
            + "and the tool cannot read this road's line. Type the position in the Inspector or the"
            + " text."
        : end + "which the tool takes from the road's line. Pick the road first.";
  }

  /// Refuses stations for an end that is written as a position when no position stands for them. A
  /// tool asks this when it takes a range, and again when a pick changes what they are written on.
  ///
  /// @param road the cell of each station of the road, or none where the tool does not know them
  /// @param unknown what to say where it does not
  static void requirePositions(
      Stations stations, Forms forms, List<Position> road, String unknown) {
    if (!forms.fromAt() && !forms.toAt()) return;
    if (road.isEmpty()) {
      throw new ToolInputRefused(unknown);
    }
    if (forms.fromAt()) requirePosition(stations.from(), road);
    if (forms.toAt()) requirePosition(stations.to(), road);
  }

  private static void requirePosition(long station, List<Position> road) {
    if (station >= road.size()) {
      throw new ToolInputRefused("The stations of this road end at " + (road.size() - 1) + ".");
    }
    if (!standsFor(road, station)) {
      throw new ToolInputRefused(
          "The road passes over itself at station "
              + station
              + ", so a position there stands for an earlier station. Choose another station.");
    }
  }

  /// Whether the cell of a station, written as a position, resolves to that station again. Where
  /// the road passes over itself at one height, the position stands for the lower station.
  private static boolean standsFor(List<Position> road, long station) {
    return station < road.size()
        && StretchEnds.nearest(road.get((int) station), road) == (int) station;
  }

  /// The edits that narrow a host to a stretch, one for each end.
  ///
  /// @param road the cell of each station of the road, or none where the tool does not know them
  /// @param stations what [#requirePositions] has passed with these forms and cells
  static List<Edit> stretch(Stations stations, Forms forms, List<Position> road) {
    // A new element takes one form for both ends.
    boolean positions =
        forms.fresh() && standsFor(road, stations.from()) && standsFor(road, stations.to());
    Edit first =
        positions || forms.fromAt()
            ? position(StructureMembers.FROM_AT.name(), road, stations.from())
            : station(StructureMembers.FROM.name(), stations.from());
    Edit last =
        positions || forms.toAt()
            ? position(StructureMembers.TO_AT.name(), road, stations.to())
            : station(StructureMembers.TO.name(), stations.to());
    return List.of(first, last);
  }

  private static Edit station(Name member, long station) {
    return new Edit(member, Long.toString(station));
  }

  private static Edit position(Name member, List<Position> road, long station) {
    return new Edit(member, text(road.get((int) station)));
  }
}
