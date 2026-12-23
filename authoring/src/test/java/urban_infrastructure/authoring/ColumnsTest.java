package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Optional;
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
}
