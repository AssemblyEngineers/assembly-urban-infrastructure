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

  /// How many radii the design writes, or -1 when it writes none.
  static int radii(Element element) {
    var radius = StructureMembers.RADIUS.name();
    return element.has(radius) ? element.integers(radius).size() : -1;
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
        points.stream()
            .map(at -> "[" + at.x() + "," + at.y() + "," + at.z() + "]")
            .collect(Collectors.joining(",", "[", "]")));
  }

  /// The edits that narrow a host to the stretch from one station to another.
  ///
  /// @throws ToolInputRefused unless the two are whole stations of a line, the first below the last
  static List<Edit> stretch(Rational from, Rational to) {
    if (from.denominator() != 1
        || to.denominator() != 1
        || from.numerator() < 0
        || from.numerator() >= to.numerator()
        || to.numerator() >= Solved.MAX_STATIONS) {
      throw new ToolInputRefused();
    }
    return List.of(
        new Edit(StructureMembers.FROM.name(), Long.toString(from.numerator())),
        new Edit(StructureMembers.TO.name(), Long.toString(to.numerator())));
  }
}
