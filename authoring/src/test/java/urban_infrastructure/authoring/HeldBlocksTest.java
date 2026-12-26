package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The blocks that need the block next to them, by their ids and states.
final class HeldBlocksTest {
  private static final Position TAKEN = new Position(0, 40, 0);

  private static final Map<String, Position> SIDES =
      Map.of(
          "below", new Position(0, -1, 0),
          "above", new Position(0, 1, 0),
          "east", new Position(1, 0, 0),
          "west", new Position(-1, 0, 0),
          "south", new Position(0, 0, 1),
          "north", new Position(0, 0, -1));

  /// What `HeldBlocks` finds in a world of air but for some blocks, once a cell is taken.
  private static List<Position> held(Map<Position, BlockState> blocks) {
    var world =
        (SnapshotWorld)
            Proxy.newProxyInstance(
                SnapshotWorld.class.getClassLoader(),
                new Class<?>[] {SnapshotWorld.class},
                (_, _, arguments) -> {
                  var at =
                      new Position(
                          (Integer) arguments[0], (Integer) arguments[1], (Integer) arguments[2]);
                  return blocks.getOrDefault(at, new BlockState("minecraft:air", Map.of()));
                });
    return HeldBlocks.on(world, List.of(TAKEN));
  }

  /// Checks that a block is held by the taken cell from the sides named, and from no other side of
  /// it. A side names where the block is, seen from the taken cell.
  private static void assertHeld(String block, Map<String, String> state, String... sides) {
    var there = new BlockState("minecraft:" + block, state);
    for (var side : SIDES.entrySet()) {
      Position step = side.getValue();
      var at = new Position(step.x(), TAKEN.y() + step.y(), step.z());
      boolean held = List.of(sides).contains(side.getKey());

      assertEquals(
          held ? List.of(at) : List.of(),
          held(Map.of(at, there)),
          block + " " + state + " " + side.getKey() + " of the cell");
    }
  }

  @Test
  void whatStandsOnABlockNeedsItUnderneath() {
    for (String block :
        List.of(
            "rail",
            "powered_rail",
            "torch",
            "soul_torch",
            "redstone_torch",
            "white_carpet",
            "stone_pressure_plate",
            "oak_sign",
            "white_banner",
            "oak_door",
            "candle",
            "tube_coral_fan",
            "wheat",
            "carrots",
            "potatoes",
            "beetroots",
            "melon_stem",
            "attached_pumpkin_stem",
            "nether_wart",
            "redstone_wire",
            "repeater",
            "comparator",
            "snow",
            "cake",
            "white_candle_cake",
            "sea_pickle",
            "twisting_vines",
            "crimson_roots",
            "warped_fungus",
            "nether_sprouts",
            "wither_rose")) {
      assertHeld(block, Map.of(), "above");
    }
    assertHeld("lantern", Map.of("hanging", "false"), "above");
    // A kit may leave out whether its lantern hangs, and then it stands.
    assertHeld("soul_lantern", Map.of(), "above");
    assertHeld("bell", Map.of("attachment", "floor", "facing", "north"), "above");
    assertHeld("stone_button", Map.of("face", "floor", "facing", "north"), "above");
    assertHeld("pointed_dripstone", Map.of("vertical_direction", "up"), "above");
    assertHeld("amethyst_cluster", Map.of("facing", "up"), "above");
  }

  @Test
  void whatHangsNeedsTheBlockOverIt() {
    for (String block :
        List.of(
            "hanging_roots",
            "cave_vines",
            "cave_vines_plant",
            "weeping_vines",
            "spore_blossom",
            "pale_hanging_moss",
            "oak_hanging_sign")) {
      assertHeld(block, Map.of(), "below");
    }
    assertHeld("soul_lantern", Map.of("hanging", "true"), "below");
    assertHeld("bell", Map.of("attachment", "ceiling", "facing", "north"), "below");
    assertHeld("lever", Map.of("face", "ceiling", "facing", "north"), "below");
    assertHeld("pointed_dripstone", Map.of("vertical_direction", "down"), "below");
    assertHeld("small_amethyst_bud", Map.of("facing", "down"), "below");
  }

  @Test
  void whatIsFixedToASideNeedsTheBlockBehindIt() {
    for (String block :
        List.of(
            "ladder",
            "tripwire_hook",
            "wall_torch",
            "oak_wall_sign",
            "white_wall_banner",
            "player_wall_head",
            "skeleton_wall_skull",
            "tube_coral_wall_fan",
            "large_amethyst_bud")) {
      // It faces south, away from the cell that holds it.
      assertHeld(block, Map.of("facing", "south"), "south");
    }
    assertHeld("lever", Map.of("face", "wall", "facing", "east"), "east");
    // A bell faces the wall it hangs from.
    assertHeld("bell", Map.of("attachment", "single_wall", "facing", "south"), "north");
    assertHeld("bell", Map.of("attachment", "double_wall", "facing", "south"), "north", "south");
    assertHeld("oak_wall_hanging_sign", Map.of("facing", "south"), "east", "west");
    assertHeld("oak_wall_hanging_sign", Map.of("facing", "east"), "north", "south");
  }

  @Test
  void aBlockThatSpreadsNeedsEachSideItLiesAgainst() {
    // The property names the side of the block where the cell is.
    assertHeld("vine", Map.of("north", "true"), "south");
    assertHeld("glow_lichen", Map.of("up", "true", "west", "true"), "below", "east");
    assertHeld("sculk_vein", Map.of("down", "true"), "above");
  }

  @Test
  void aBlockThatNeedsNothingIsNotHeld() {
    for (String block :
        List.of("stone_bricks", "oak_fence", "sea_lantern", "flower_pot", "oak_trapdoor")) {
      assertHeld(block, Map.of());
    }
    assertHeld("jack_o_lantern", Map.of("facing", "north"));
    assertHeld("grindstone", Map.of("face", "floor", "facing", "north"));
  }

  @Test
  void whatNeedsAHeldBlockIsHeldWithIt() {
    var vines = new BlockState("minecraft:cave_vines_plant", Map.of());
    var first = new Position(0, 39, 0);
    var second = new Position(0, 38, 0);

    assertEquals(List.of(first, second), held(Map.of(first, vines, second, vines)));
  }
}
