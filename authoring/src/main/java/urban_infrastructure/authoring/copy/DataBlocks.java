package urban_infrastructure.authoring.copy;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

/// The vanilla blocks that can hold data, such as a sign, a barrel or a bed. A structure cannot
/// place one, since it could not be replaced later: a solve refuses it. The list is that of
/// Earthworks' `VanillaTraits`, which is not public, and a test holds this one to it.
final class DataBlocks {
  private static final Set<String> IDS =
      ids(
          """
          acacia_hanging_sign acacia_sign acacia_wall_hanging_sign acacia_wall_sign
          bamboo_hanging_sign bamboo_sign bamboo_wall_hanging_sign bamboo_wall_sign barrel beacon
          bee_nest beehive bell birch_hanging_sign birch_sign birch_wall_hanging_sign
          birch_wall_sign black_banner black_bed black_shulker_box black_wall_banner blast_furnace
          blue_banner blue_bed blue_shulker_box blue_wall_banner brewing_stand brown_banner
          brown_bed brown_shulker_box brown_wall_banner calibrated_sculk_sensor campfire
          chain_command_block cherry_hanging_sign cherry_sign cherry_wall_hanging_sign
          cherry_wall_sign chest chiseled_bookshelf command_block comparator conduit creeper_head
          creeper_wall_head crimson_hanging_sign crimson_sign crimson_wall_hanging_sign
          crimson_wall_sign cyan_banner cyan_bed cyan_shulker_box cyan_wall_banner
          dark_oak_hanging_sign dark_oak_sign dark_oak_wall_hanging_sign dark_oak_wall_sign
          daylight_detector decorated_pot dispenser dragon_head dragon_wall_head dropper
          enchanting_table end_gateway end_portal ender_chest furnace gray_banner gray_bed
          gray_shulker_box gray_wall_banner green_banner green_bed green_shulker_box
          green_wall_banner hopper jigsaw jukebox jungle_hanging_sign jungle_sign
          jungle_wall_hanging_sign jungle_wall_sign lectern light_blue_banner light_blue_bed
          light_blue_shulker_box light_blue_wall_banner light_gray_banner light_gray_bed
          light_gray_shulker_box light_gray_wall_banner lime_banner lime_bed lime_shulker_box
          lime_wall_banner magenta_banner magenta_bed magenta_shulker_box magenta_wall_banner
          mangrove_hanging_sign mangrove_sign mangrove_wall_hanging_sign mangrove_wall_sign
          moving_piston oak_hanging_sign oak_sign oak_wall_hanging_sign oak_wall_sign orange_banner
          orange_bed orange_shulker_box orange_wall_banner piglin_head piglin_wall_head pink_banner
          pink_bed pink_shulker_box pink_wall_banner player_head player_wall_head purple_banner
          purple_bed purple_shulker_box purple_wall_banner red_banner red_bed red_shulker_box
          red_wall_banner repeating_command_block sculk_catalyst sculk_sensor sculk_shrieker
          shulker_box skeleton_skull skeleton_wall_skull smoker soul_campfire spawner
          spruce_hanging_sign spruce_sign spruce_wall_hanging_sign spruce_wall_sign structure_block
          suspicious_gravel suspicious_sand trapped_chest warped_hanging_sign warped_sign
          warped_wall_hanging_sign warped_wall_sign white_banner white_bed white_shulker_box
          white_wall_banner wither_skeleton_skull wither_skeleton_wall_skull yellow_banner
          yellow_bed yellow_shulker_box yellow_wall_banner zombie_head zombie_wall_head
          """);

  private DataBlocks() {}

  /// Whether a block can hold data.
  static boolean holds(String block) {
    return IDS.contains(block);
  }

  private static Set<String> ids(String names) {
    var ids = new TreeSet<String>();
    Arrays.stream(names.split("\\s+"))
        .filter(name -> !name.isEmpty())
        .forEach(name -> ids.add("minecraft:" + name));
    return Collections.unmodifiableSet(ids);
  }

  /// Every block of the list, for the test that holds it to Earthworks'.
  static Set<String> all() {
    return IDS;
  }
}
