package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// The cells that neither a part nor a run may use, whatever they hold.
///
/// @param roadway the blocks of the surface of the carried road, by their column
/// @param clear how many blocks over the roadway stay clear
record FixtureLimits(Box site, KeepOut keepOut, Map<Position, List<Position>> roadway, long clear) {
  static FixtureLimits read(Problem problem, Set<Position> roadway) {
    var columns = new HashMap<Position, List<Position>>();
    for (Position at : roadway) {
      columns.computeIfAbsent(new Position(at.x(), 0, at.z()), _ -> new ArrayList<>()).add(at);
    }
    return new FixtureLimits(
        problem.bounds(),
        KeepOut.read(problem),
        columns,
        StructureSettings.clearance(problem, "clear_over_road"));
  }

  Optional<FixtureSkip> kept(Position at) {
    if (!HostLine.contains(site, at)) {
      return Optional.of(FixtureSkip.OUTSIDE_SITE);
    }
    if (keepOut.keep().stream().anyMatch(box -> HostLine.contains(box, at))) {
      return Optional.of(FixtureSkip.KEEP_BOX);
    }
    if (keepOut.protections().stream().anyMatch(box -> HostLine.contains(box, at))) {
      return Optional.of(FixtureSkip.PROTECTED);
    }
    boolean over =
        roadway.getOrDefault(new Position(at.x(), 0, at.z()), List.of()).stream()
            .anyMatch(road -> at.y() >= road.y() && at.y() <= road.y() + clear);
    return over ? Optional.of(FixtureSkip.IN_ROADWAY) : Optional.empty();
  }
}
