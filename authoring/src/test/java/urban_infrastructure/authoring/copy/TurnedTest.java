package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.assemblyengine.extension.api.space.BlockState;
import org.junit.jupiter.api.Test;

class TurnedTest {
  private static final BlockState STAIRS =
      new BlockState(
          "minecraft:stone_brick_stairs",
          Map.of("facing", "north", "half", "bottom", "shape", "straight", "waterlogged", "false"));

  private static final BlockState WALL =
      new BlockState(
          "minecraft:stone_brick_wall",
          Map.of(
              "east",
              "none",
              "north",
              "none",
              "south",
              "none",
              "west",
              "none",
              "up",
              "true",
              "waterlogged",
              "false"));

  private static BlockState found(BlockState usual, String... changes) {
    var properties = new java.util.TreeMap<>(usual.properties());
    for (int i = 0; i < changes.length; i += 2) {
      properties.put(changes[i], changes[i + 1]);
    }
    return new BlockState(usual.block(), properties);
  }

  private static String written(BlockState found, BlockState usual, boolean eastward) {
    return Turned.written(Turned.of(found, usual, eastward));
  }

  @Test
  void leavesOutWhatTheBlocksBesideGive() {
    var found = found(WALL, "east", "low", "west", "low", "up", "false", "waterlogged", "true");

    assertEquals("minecraft:stone_brick_wall", written(found, WALL, true));
  }

  @Test
  void writesWhatIsNotTheDefault() {
    var found = found(STAIRS, "half", "top", "shape", "inner_left", "facing", "east");

    assertEquals(
        "minecraft:stone_brick_stairs[facing=east,half=top]", written(found, STAIRS, true));
  }

  @Test
  void turnsADirectionFromALineRunningSouthToOneRunningEast() {
    assertEquals(
        "minecraft:stone_brick_stairs[facing=east]",
        written(found(STAIRS, "facing", "south"), STAIRS, false));
    // The default faces north, which on a line running south faces west of one running east.
    assertEquals("minecraft:stone_brick_stairs[facing=west]", written(STAIRS, STAIRS, false));
  }
}
