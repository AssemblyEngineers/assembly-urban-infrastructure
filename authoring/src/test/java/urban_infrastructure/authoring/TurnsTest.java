package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.assemblyengine.extension.api.space.BlockState;
import org.junit.jupiter.api.Test;

final class TurnsTest {
  private static BlockState turned(Map<String, String> written, int turns) {
    return Turns.of(new BlockState("test:block", written), turns);
  }

  private static BlockState block(Map<String, String> properties) {
    return new BlockState("test:block", properties);
  }

  @Test
  void turnsWhatPointsSomewhereByQuarterTurnsClockwise() {
    assertEquals(
        block(Map.of("facing", "north", "axis", "z", "rotation", "2", "shape", "outer_right")),
        turned(Map.of("facing", "west", "axis", "x", "rotation", "14", "shape", "outer_right"), 1));
    assertEquals(
        block(Map.of("facing", "up", "axis", "y")), turned(Map.of("facing", "up", "axis", "y"), 1));
    assertEquals(
        block(Map.of("east", "tall", "south", "none", "up", "true")),
        turned(Map.of("north", "tall", "east", "none", "up", "true"), 1));
    assertEquals(
        block(Map.of("facing", "south", "rotation", "4")),
        turned(Map.of("facing", "north", "rotation", "12"), 2));
  }
}
