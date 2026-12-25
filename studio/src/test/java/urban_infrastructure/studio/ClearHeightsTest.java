package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

/// Which clear heights the design's text gives the drawing.
final class ClearHeightsTest {
  @Test
  void readsTheTwoHeightsThatTheSettingsOfTheComponentWrite() {
    var heights =
        ClearHeights.of(
            """
            settings earthworks { clear_over_road = 9 }
            bridge arch { clear_over_road = 7 }
            # settings urban_infrastructure { clear_over_water = 30 }
            settings urban_infrastructure {
              clear_over_road = 5
              clear_over_water = 12
            }
            road main { width = 5 }
            """);

    assertEquals(new ClearHeights(OptionalInt.of(5), OptionalInt.of(12)), heights);
  }

  @Test
  void leavesAHeightThatTheSettingsOfAnotherComponentWrite() {
    var heights = ClearHeights.of("settings earthworks { clear_over_road = 9 }");

    assertEquals(new ClearHeights(OptionalInt.empty(), OptionalInt.empty()), heights);
  }

  @Test
  void leavesAHeightThatTheDesignDoesNotWrite() {
    var heights = ClearHeights.of("settings urban_infrastructure { clear_over_water = 8 }");

    assertEquals(new ClearHeights(OptionalInt.empty(), OptionalInt.of(8)), heights);
  }
}
