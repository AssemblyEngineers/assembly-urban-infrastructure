package urban_infrastructure.authoring;

import earthworks.authoring.VanillaTraits;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.extension.api.space.BlockState;

/// The blocks that the support rules tell apart by their ids.
final class SupportBlocks {
  /// The blocks of Earthworks' soil that fall when nothing is under them.
  static final Set<String> FALLING =
      Set.of("minecraft:gravel", "minecraft:sand", "minecraft:red_sand");

  /// Natural rock that Earthworks' tables do not list.
  static final String BEDROCK = "minecraft:bedrock";

  static final Set<String> AIR =
      Set.of("minecraft:air", "minecraft:cave_air", "minecraft:void_air");

  /// Water, and the plants and columns that are always water. In order, since a history is given
  /// them as a list.
  static final Set<String> WATER =
      Collections.unmodifiableSet(
          new TreeSet<>(
              List.of(
                  "minecraft:water",
                  "minecraft:bubble_column",
                  "minecraft:kelp",
                  "minecraft:kelp_plant",
                  "minecraft:seagrass",
                  "minecraft:tall_seagrass")));

  private SupportBlocks() {}

  /// Whether a block is water or holds it.
  static boolean holdsWater(BlockState state) {
    return WATER.contains(state.block()) || state.property("waterlogged", "false").equals("true");
  }

  /// Whether a block is part of a tree: a log, a leaf or a vine.
  static boolean tree(BlockState state) {
    String block = state.block();
    return VanillaTraits.logs().contains(block)
        || VanillaTraits.leaves().contains(block)
        || block.equals("minecraft:vine");
  }
}
