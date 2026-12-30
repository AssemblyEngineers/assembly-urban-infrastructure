package urban_infrastructure.authoring;

import java.util.List;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.BlockState;

/// A block of a kit turned by quarter turns clockwise, as seen from above. Only what the kit writes
/// is turned: a direction that it leaves to the block's default stays there.
final class Turns {
  private static final List<String> SIDES = List.of("north", "east", "south", "west");

  private Turns() {}

  static BlockState of(BlockState state, int turns) {
    var written = new TreeMap<String, String>();
    for (var property : state.properties().entrySet()) {
      String name = property.getKey();
      String value = property.getValue();
      switch (name) {
        case "facing" -> written.put(name, side(value, turns));
        case "axis" -> written.put(name, turns % 2 == 0 ? value : across(value));
        case "rotation" -> written.put(name, sixteenth(value, turns));
        case "north", "east", "south", "west" -> written.put(side(name, turns), value);
        default -> written.put(name, value);
      }
    }
    return new BlockState(state.block(), written);
  }

  /// A side of the compass turned, or a value that is none as it is, such as `up`.
  private static String side(String value, int turns) {
    int side = SIDES.indexOf(value);
    return side < 0 ? value : SIDES.get((side + turns) % 4);
  }

  private static String across(String axis) {
    return switch (axis) {
      case "x" -> "z";
      case "z" -> "x";
      default -> axis;
    };
  }

  /// A `rotation` turned. One that is no number is left for the Engine to refuse.
  private static String sixteenth(String rotation, int turns) {
    if (!rotation.matches("[0-9]{1,2}")) {
      return rotation;
    }
    return Integer.toString((Integer.parseInt(rotation) + 4 * turns) % 16);
  }
}
