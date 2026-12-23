package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Which cells of an offset's line each station of a structure has.
final class WalkTest {
  private static Walk walk(List<Position> corners, int first, int last) {
    return new Walk(
        corners,
        corners.stream().map(_ -> 0L).toList(),
        TypeSite.engine(),
        Part.of(TypeSite.ROLES.body(), "a", new BlockState("test:x", Map.of())),
        first,
        last);
  }

  private static Position at(long x, long z) {
    return new Position(x, 64, z);
  }

  /// A line that comes back across its first leg at x 10, which is then station 10 and station 50.
  @Test
  void aStructureThatStartsWhereItsLineCrossesItselfTakesItsOwnPass() {
    var corners = List.of(at(0, 0), at(20, 0), at(20, 10), at(10, 10), at(10, -10));

    assertEquals(List.of(at(10, 0)), walk(corners, 10, 12).stretch(0, 10));
    assertEquals(List.of(at(10, 0)), walk(corners, 50, 52).stretch(0, 50));
  }

  /// The stretch of a structure's last station runs up to the cell of the station after it, which
  /// is not the structure's.
  @Test
  void theLastStationsStretchRunsUpToTheStationPastIt() {
    var corners = List.of(at(0, 0), at(16, 16));

    assertEquals(List.of(at(3, 2), at(4, 2)), walk(corners, 0, 6).stretch(-1, 6));
  }
}
