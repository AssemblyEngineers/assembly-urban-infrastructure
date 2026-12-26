package urban_infrastructure.authoring;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The blocks that need a block next to them to stay: what stands on one, hangs under one or is
/// fixed to its side. The Engine's `stranded` answers for what is left floating, and such a block
/// may touch something else and drop all the same. They are told apart by their ids and states.
final class HeldBlocks {
  private static final Pattern STANDING =
      Pattern.compile(
          "minecraft:((.*_)?(rail|carpet|pressure_plate|sign|banner|door|candle|coral|coral_fan"
              + "|torch|cake)|(soul_)?lantern|wheat|carrots|potatoes|beetroots"
              + "|(attached_)?(melon|pumpkin)_stem"
              + "|nether_wart|torchflower_crop|pitcher_crop|redstone_wire|repeater|comparator"
              + "|snow|sea_pickle|twisting_vines(_plant)?|nether_sprouts"
              + "|(crimson|warped)_(fungus|roots)|wither_rose)");

  private static final Pattern HANGING =
      Pattern.compile(
          "minecraft:((.*_)?hanging_sign|hanging_roots|cave_vines(_plant)?"
              + "|weeping_vines(_plant)?|spore_blossom|pale_hanging_moss)");

  /// Fixed to the block behind it, facing away from it.
  private static final Pattern FIXED =
      Pattern.compile(
          "minecraft:(ladder|tripwire_hook|(.*_)?wall_(torch|sign|banner|head|skull|fan)"
              + "|(small|medium|large)_amethyst_bud|amethyst_cluster)");

  /// Blocks that lie against each side they name with a property.
  private static final Pattern SPREAD = Pattern.compile("minecraft:(vine|glow_lichen|sculk_vein)");

  /// The step from a cell to the one on each of its sides, by the side's name. The sides are tried
  /// in this order, which is the order of the blocks that a stop names.
  private static final Map<String, Position> STEPS =
      Collections.unmodifiableMap(
          new TreeMap<>(
              Map.of(
                  "down", new Position(0, -1, 0),
                  "up", new Position(0, 1, 0),
                  "east", new Position(1, 0, 0),
                  "west", new Position(-1, 0, 0),
                  "south", new Position(0, 0, 1),
                  "north", new Position(0, 0, -1))));

  private static final Map<String, String> OPPOSITE =
      Map.of(
          "down", "up", "up", "down", "east", "west", "west", "east", "south", "north", "north",
          "south");

  private HeldBlocks() {}

  /// The cells of the blocks that need one of the cells, or need a block that does.
  static List<Position> on(SnapshotWorld world, List<Position> cells) {
    var gone = new HashSet<>(cells);
    var next = new ArrayDeque<>(cells);
    var held = new ArrayList<Position>();
    while (!next.isEmpty()) {
      Position at = next.remove();
      STEPS.forEach((side, step) -> {
        // The cell that has `at` on this side of it.
        var from = new Position(at.x() - step.x(), at.y() - step.y(), at.z() - step.z());
        boolean needs =
            StructureBlocks.block(world, from)
                .filter(there -> holders(there).contains(side))
                .isPresent();
        if (needs && gone.add(from)) {
          held.add(from);
          next.add(from);
        }
      });
    }
    return held;
  }

  /// Whether a block needs the one under it to stay.
  static boolean stands(BlockState state) {
    return holders(state).contains("down");
  }

  /// The sides on which a block has what it needs, none for a block that needs nothing.
  private static List<String> holders(BlockState state) {
    String block = state.block();
    if (block.endsWith("_button") || block.equals("minecraft:lever")) {
      return byFace(state);
    }
    if (block.equals("minecraft:bell")) {
      return ofBell(state);
    }
    String facing = state.property("facing", "");
    if (block.endsWith("_wall_hanging_sign")) {
      boolean alongZ = facing.equals("north") || facing.equals("south");
      return alongZ ? List.of("east", "west") : List.of("north", "south");
    }
    if (FIXED.matcher(block).matches()) {
      return behind(facing);
    }
    if (block.equals("minecraft:pointed_dripstone")) {
      return List.of(state.property("vertical_direction", "up").equals("up") ? "down" : "up");
    }
    if (SPREAD.matcher(block).matches()) {
      return STEPS.keySet().stream()
          .filter(side -> state.property(side, "false").equals("true"))
          .toList();
    }
    return underOrOver(state);
  }

  /// A button or a lever, on a floor, a ceiling or a wall.
  private static List<String> byFace(BlockState state) {
    return switch (state.property("face", "")) {
      case "floor" -> List.of("down");
      case "ceiling" -> List.of("up");
      default -> behind(state.property("facing", ""));
    };
  }

  /// A bell, which faces the wall that it hangs from.
  private static List<String> ofBell(BlockState state) {
    String facing = state.property("facing", "");
    return switch (state.property("attachment", "")) {
      case "floor" -> List.of("down");
      case "ceiling" -> List.of("up");
      case "double_wall" -> List.of(facing, OPPOSITE.getOrDefault(facing, facing));
      default -> List.of(facing);
    };
  }

  private static List<String> underOrOver(BlockState state) {
    // Lanterns hang or stand.
    String hanging = state.property("hanging", "");
    if (!hanging.isEmpty()) {
      return List.of(hanging.equals("true") ? "up" : "down");
    }
    if (HANGING.matcher(state.block()).matches()) {
      return List.of("up");
    }
    return STANDING.matcher(state.block()).matches() ? List.of("down") : List.of();
  }

  private static List<String> behind(String facing) {
    return OPPOSITE.containsKey(facing) ? List.of(OPPOSITE.get(facing)) : List.of();
  }
}
