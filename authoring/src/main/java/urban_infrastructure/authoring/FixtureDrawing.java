package urban_infrastructure.authoring;

import java.util.List;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;

/// What fixtures draw: where each part stands along their line. It comes from what the solve has
/// placed, so it reads nothing of the world and adds nothing that makes a solve stale.
final class FixtureDrawing {
  private FixtureDrawing() {}

  /// A line of kind `fixture` for each place that takes a part, up the column of its spot from the
  /// lowest block of the part to the highest. A place that was skipped has none.
  static SolvedDrawing of(FixtureSpots spots, List<FixturePlacement.Place> places) {
    var parts = places.stream().filter(place -> place.skip().isEmpty()).map(FixtureDrawing::part);
    return new SolvedDrawing(
        spots.first(),
        spots.centre().subList(spots.first(), spots.last() + 1).stream()
            .map(Path.Cell::at)
            .toList(),
        List.of(),
        List.of(),
        List.of(),
        parts.toList());
  }

  private static SolvedDrawing.Line part(FixturePlacement.Place place) {
    Position at = place.spot().at();
    var heights = place.cells().keySet().stream().mapToLong(Position::y).summaryStatistics();
    return new SolvedDrawing.Line(
        "fixture",
        List.of(
            new Position(at.x(), heights.getMin(), at.z()),
            new Position(at.x(), heights.getMax(), at.z())));
  }
}
