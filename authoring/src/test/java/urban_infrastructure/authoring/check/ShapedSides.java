package urban_infrastructure.authoring.check;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.space.BlockState;

/// The quarters of each side that some blocks close, as the game's collision shapes have them. A
/// side's quarters are bits: the two of the lower half, then the two of the upper, each pair from
/// the lower x or z on, so that 15 is a whole side.
public final class ShapedSides {
  /// One block, dry, with what it closes on its north, east, south and west side, and whether it
  /// closes all of its underside.
  public record Shaped(BlockState dry, List<Integer> sides, boolean under) {
    /// The same block with water in it.
    public BlockState wet() {
      var properties = new HashMap<>(dry.properties());
      properties.put("waterlogged", "true");
      return new BlockState(dry.block(), properties);
    }
  }

  private ShapedSides() {}

  /// Slabs, stairs at each kind of corner and upside down, a ladder, trapdoors and a wall.
  public static List<Shaped> all() {
    return List.of(
        slab("bottom", 3, true),
        slab("top", 12, false),
        stairs("north", "bottom", "straight", 15, 7, 3, 7),
        stairs("north", "bottom", "inner_left", 15, 7, 7, 15),
        stairs("north", "bottom", "inner_right", 15, 15, 11, 7),
        stairs("north", "bottom", "outer_left", 7, 3, 3, 7),
        stairs("north", "bottom", "outer_right", 11, 7, 3, 3),
        stairs("east", "bottom", "inner_left", 15, 15, 11, 7),
        stairs("south", "top", "outer_right", 12, 12, 13, 14),
        stairs("west", "top", "straight", 13, 12, 13, 15),
        of("minecraft:ladder", Map.of("facing", "west"), false, 0, 15, 0, 0),
        of("minecraft:oak_trapdoor", trapdoor("true"), false, 15, 0, 0, 0),
        of("minecraft:oak_trapdoor", trapdoor("false"), true, 0, 0, 0, 0),
        of("minecraft:stone_brick_wall", Map.of(), false, 0, 0, 0, 0));
  }

  private static Map<String, String> trapdoor(String open) {
    return Map.of("facing", "south", "half", "bottom", "open", open);
  }

  private static Shaped slab(String type, int side, boolean under) {
    return of("minecraft:stone_brick_slab", Map.of("type", type), under, side, side, side, side);
  }

  private static Shaped stairs(
      String facing, String half, String shape, int north, int east, int south, int west) {
    Map<String, String> properties = Map.of("facing", facing, "half", half, "shape", shape);
    return of("minecraft:oak_stairs", properties, half.equals("bottom"), north, east, south, west);
  }

  private static Shaped of(
      String block,
      Map<String, String> states,
      boolean under,
      int north,
      int east,
      int south,
      int west) {
    var properties = new HashMap<>(states);
    properties.put("waterlogged", "false");
    return new Shaped(new BlockState(block, properties), List.of(north, east, south, west), under);
  }
}
