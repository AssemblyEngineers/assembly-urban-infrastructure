package urban_infrastructure.authoring;

import earthworks.authoring.VanillaTraits;
import java.util.Set;
import java.util.regex.Pattern;
import org.assemblyengine.extension.api.space.BlockState;

/// Which blocks hold water back. Water passes a block that does not fill its cell, and a block that
/// can be waterlogged, and a falling block leaves its cell. A block that nothing here names is
/// taken to fill its cell, as most blocks of a mod do.
final class WallSealBlocks {
  private static final Set<String> FALLING =
      Set.of(
          "minecraft:sand",
          "minecraft:red_sand",
          "minecraft:gravel",
          "minecraft:suspicious_sand",
          "minecraft:suspicious_gravel",
          "minecraft:dragon_egg",
          "minecraft:scaffolding");

  private static final Pattern FALLING_KINDS = Pattern.compile(".*(_concrete_powder|anvil)");

  /// The blocks that leave part of their cell free, beside those that can be waterlogged, those
  /// that water washes away and foliage, and the sponge and frosted ice, which change water.
  private static final Pattern OPEN =
      Pattern.compile(
          "[^:]*:(.*_(slab|stairs|fence|fence_gate|wall|pane|door|trapdoor|button|pressure_plate"
              + "|carpet|sapling|sign|banner|bed|head|skull|torch|rail|candle|cauldron|bars|rod|bud"
              + "|cluster|egg|cake|coral|fan|campfire|fire)|torch|rail|candle|cauldron|cake"
              + "|lantern|soul_lantern|chain|campfire|fire|(attached_)?(melon|pumpkin)_stem"
              + "|(warped|crimson|hanging)_roots|(brown|red)_mushroom|air|cave_air|void_air|water"
              + "|lava|structure_void|light|bell|brewing_stand|cactus|bamboo|sugar_cane|cobweb"
              + "|composter|conduit|daylight_detector|decorated_pot|dirt_path|enchanting_table"
              + "|end_gateway|end_portal|end_portal_frame|nether_portal|farmland|frosted_ice"
              + "|grindstone|honey_block|hopper|ladder|lever|mud|moving_piston|piston_head"
              + "|powder_snow|snow|soul_sand|sponge|stonecutter|chest|ender_chest|trapped_chest"
              + "|pointed_dripstone|sea_pickle)");

  private static final String SLAB = "_slab";

  private WallSealBlocks() {}

  /// Whether a block fills its cell, so that no water gets into it or through it. A block that has
  /// the property `waterlogged` can take water and so does not, a double slab aside.
  static boolean full(BlockState state) {
    String block = state.block();
    if (state.property("waterlogged", "false").equals("true")) {
      return false;
    }
    if (block.endsWith(SLAB)) {
      return state.property("type", "").equals("double");
    }
    if (state.properties().containsKey("waterlogged")) {
      return false;
    }
    return !OPEN.matcher(block).matches()
        && !VanillaTraits.waterloggable().contains(block)
        && !VanillaTraits.foliage().contains(block)
        && !StructureWater.washesAway(block);
  }

  static boolean falls(BlockState state) {
    return FALLING.contains(state.block()) || FALLING_KINDS.matcher(state.block()).matches();
  }

  /// Whether a block that stands somewhere holds water back for as long as it stands: it is full
  /// and does not fall, and is no log, which goes with its tree.
  static boolean seals(BlockState state) {
    return full(state) && !falls(state) && !VanillaTraits.logs().contains(state.block());
  }
}
