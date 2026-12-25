package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.junit.jupiter.api.Test;

/// Which column something is placed from when its own offset holds none, as `docs/types.md` orders
/// them.
final class ColumnsTest {
  private static Optional<Long> placing(long across, long... built) {
    var columns = new Columns();
    Part part = Part.of(TypeSite.ROLES.body(), "t500", new BlockState("test:stone", Map.of()));
    for (long offset : built) {
      columns.claim(offset, 0, 0, 0, part, PartClasses.GUIDE, null);
    }
    return columns.placing(across, List.of(0));
  }

  @Test
  void theNearestInsideComesBeforeAnyOutside() {
    assertEquals(Optional.of(0L), placing(2, 0, 3));
    assertEquals(Optional.of(3L), placing(2, -1, 3));
    assertEquals(Optional.of(-3L), placing(-2, 1, -3));
  }

  @Test
  void theCenterTakesTheRightBeforeTheLeftAtOneDistance() {
    assertEquals(Optional.of(1L), placing(0, -1, 1));
    assertEquals(Optional.of(-1L), placing(0, -1, 2));
  }

  @Test
  void aColumnIsNeverTakenFromAcrossTheLine() {
    assertEquals(Optional.empty(), placing(2, -1));
    assertEquals(Optional.empty(), placing(-2, 1));
  }

  /// Columns with a cell at each pair of an offset and a station.
  private static Optional<List<Long>> placingEach(List<Long> offsets, long[]... built) {
    var columns = new Columns();
    Part part = Part.of(TypeSite.ROLES.body(), "t500", new BlockState("test:stone", Map.of()));
    for (long[] cell : built) {
      columns.claim(cell[0], (int) cell[1], 0, 0, part, PartClasses.GUIDE, null);
    }
    return columns.placingEach(offsets, IntStream.range(0, offsets.size()).boxed().toList());
  }

  private static long[] cell(long offset, long station) {
    return new long[] {offset, station};
  }

  @Test
  void offsetsThatMoveAreEachPlacedFromOneDistanceAway() {
    assertEquals(
        Optional.of(List.of(2L, 3L)), placingEach(List.of(2L, 3L), cell(2, 0), cell(3, 1)));
    assertEquals(
        Optional.of(List.of(1L, 2L)), placingEach(List.of(3L, 4L), cell(1, 0), cell(2, 1)));
    // Inside comes before nearer outside.
    assertEquals(
        Optional.of(List.of(1L, 2L)),
        placingEach(List.of(3L, 4L), cell(1, 0), cell(2, 1), cell(4, 0), cell(5, 1)));
  }

  @Test
  void offsetsWithNoOneDistanceHaveNoColumns() {
    assertEquals(Optional.empty(), placingEach(List.of(3L, 4L), cell(1, 0), cell(1, 1)));
    assertEquals(Optional.empty(), placingEach(List.of(1L, 4L), cell(-1, 0), cell(2, 1)));
  }
}
