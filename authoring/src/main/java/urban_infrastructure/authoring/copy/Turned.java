package urban_infrastructure.authoring.copy;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.BlockState;

/// The state that a kit writes of a block that was found. A kit's blocks are written for a line
/// running east, and what follows the blocks beside them is left to the Engine, which works it out
/// from the finished run or refuses the block that no pack describes.
final class Turned {
  private static final List<String> SIDES = List.of("north", "east", "south", "west");

  private Turned() {}

  /// The state to write.
  ///
  /// @param found the state the world holds
  /// @param usual the block's default state, whose values are left unwritten
  /// @param eastward whether the line of the structure runs east, and not south
  static BlockState of(BlockState found, BlockState usual, boolean eastward) {
    var written = new TreeMap<String, String>();
    boolean sided = sided(usual);
    for (var property : found.properties().entrySet()) {
      String name = property.getKey();
      String value = property.getValue();
      if (follows(name, sided, usual) || value.equals(usual.properties().get(name))) {
        continue;
      }
      written.put(name, value);
    }
    var state = new BlockState(found.block(), written);
    return eastward ? state : turned(state, usual);
  }

  /// Whether a block says which of its four sides it reaches, as a fence, a pane or a wall does.
  private static boolean sided(BlockState usual) {
    return SIDES.stream().allMatch(side -> usual.properties().containsKey(side));
  }

  /// Whether a property comes from what stands around the block: its sides, its shape, the post of
  /// a wall and the water in it.
  private static boolean follows(String name, boolean sided, BlockState usual) {
    if (name.equals("shape") || name.equals("waterlogged") || name.equals("snowy")) {
      return true;
    }
    if (!sided) {
      return false;
    }
    boolean wall = "none".equals(usual.properties().get("north"));
    return SIDES.contains(name) || wall && name.equals("up");
  }

  /// A state of a block on a line running south, as it is written for one running east.
  private static BlockState turned(BlockState state, BlockState usual) {
    var written = new TreeMap<String, String>();
    for (var property : state.properties().entrySet()) {
      written.put(property.getKey(), property.getValue());
    }
    // The default is turned too, so that a direction left unwritten is not lost.
    for (String name : List.of("facing", "axis", "rotation")) {
      String value = written.getOrDefault(name, usual.properties().get(name));
      if (value == null) {
        continue;
      }
      String turned = back(name, value);
      if (turned.equals(usual.properties().get(name))) {
        written.remove(name);
      } else {
        written.put(name, turned);
      }
    }
    return new BlockState(state.block(), written);
  }

  /// One quarter turn against the clock.
  private static String back(String name, String value) {
    return switch (name) {
      case "facing" -> {
        int side = SIDES.indexOf(value);
        yield side < 0 ? value : SIDES.get((side + 3) % 4);
      }
      case "axis" -> value.equals("x") ? "z" : value.equals("z") ? "x" : value;
      default -> Integer.toString((Integer.parseInt(value) + 12) % 16);
    };
  }

  /// The state that a kit's text writes, as [#written] gives it.
  static BlockState read(String written) {
    int open = written.indexOf('[');
    if (open < 0) {
      return new BlockState(written, Map.of());
    }
    var properties = new TreeMap<String, String>();
    for (String property : written.substring(open + 1, written.length() - 1).split(",")) {
      String[] parts = property.split("=", 2);
      properties.put(parts[0], parts[1]);
    }
    return new BlockState(written.substring(0, open), properties);
  }

  /// Whether a block points some way across the ground, which a block laid as written keeps on a
  /// line that runs another way.
  ///
  /// @param kept the state as it stood, without the values the default has
  /// @param usual the block's default state
  static boolean directed(BlockState kept, BlockState usual) {
    String facing = kept.properties().getOrDefault("facing", usual.properties().get("facing"));
    String axis = kept.properties().getOrDefault("axis", usual.properties().get("axis"));
    return facing != null && SIDES.contains(facing)
        || "x".equals(axis)
        || "z".equals(axis)
        || usual.properties().containsKey("rotation");
  }

  /// A block state as a kit writes it.
  static String written(BlockState state) {
    if (state.properties().isEmpty()) {
      return state.block();
    }
    var text = new StringBuilder(state.block()).append('[');
    String separator = "";
    for (Map.Entry<String, String> property : state.properties().entrySet()) {
      text.append(separator).append(property.getKey()).append('=').append(property.getValue());
      separator = ",";
    }
    return text.append(']').toString();
  }

  /// A state of a line that runs eastward turned to run westward, or back.
  static BlockState back(BlockState state) {
    String facing = state.properties().get("facing");
    if (!"east".equals(facing) && !"west".equals(facing)) {
      return state;
    }
    var properties = new TreeMap<>(state.properties());
    properties.put("facing", facing.equals("east") ? "west" : "east");
    return new BlockState(state.block(), properties);
  }
}
