package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.VanillaTraits;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.assemblyengine.extension.api.space.BlockState;

/// Which blocks carry a part. Every block does but one that is known not to: one with nothing to
/// stand on, one that the part would damage or change, and some that fall. A block of a kind that
/// is not named here carries.
///
/// A solver can ask the Engine whether a block gives way to a falling one, which [FixtureWorld]
/// does, and can ask nothing else of a block: not the shape of its top, nor whether it needs a
/// block under it. So the rest is told by id and state.
final class FixtureFooting {
  /// The blocks that carry whatever stands on them, beside natural ground and bedrock: full blocks
  /// that people build with, slabs and stairs, and the walls, fences and panes of a parapet. They
  /// are judged by nothing else but the top of a slab or stairs.
  private static final Pattern BUILT =
      Pattern.compile(
          "minecraft:((.*_)?(planks|bricks|tiles|concrete|terracotta|wool|block|ore|log|wood|hyphae"
              + "|glass|pillar|prismarine|andesite|diorite|granite|deepslate|basalt|blackstone|tuff"
              + "|calcite|sandstone|cobblestone|quartz|froglight|copper|ice|slab|stairs|wall|fence"
              + "|pane)"
              + "|(crimson|warped|stripped_crimson|stripped_warped)_stem"
              + "|stone|.*_stone|lodestone|glowstone|sea_lantern|redstone_lamp|shroomlight|bookshelf"
              + "|obsidian|crying_obsidian|netherrack|packed_mud|dirt_path|iron_bars)");

  /// The blocks that have nothing to stand on: those that can be walked through, carpets, lava and
  /// fire. Plants, leaves and water are told apart before this. The Engine's registry knows which
  /// blocks need another, and a solver cannot ask for it.
  private static final Pattern NOTHING_TO_STAND_ON =
      Pattern.compile(
          "minecraft:((.*_)?(carpet|torch|rail|button|pressure_plate|sign|banner)"
              + "|(.*_)?coral|(.*_)?coral_(wall_)?fan|lever|redstone_wire|tripwire|tripwire_hook"
              + "|wheat|carrots|potatoes|beetroots|(torchflower|pitcher)_crop|nether_wart"
              + "|(attached_)?(melon|pumpkin)_stem|(crimson|warped)_fungus|wither_rose"
              + "|mangrove_propagule|bamboo_sapling|(twisting|weeping)_vines(_plant)?|sculk_vein"
              + "|frogspawn|cobweb|powder_snow|(nether|end)_portal|end_gateway|(soul_)?fire|lava"
              // These five give way, which the Engine cannot say where nothing holds them up.
              + "|(crimson|warped)_roots|nether_sprouts|light|structure_void)");

  /// The blocks that a part over them would change: farmland turns to dirt under a block, and a
  /// block that a piston is moving is not there to stay.
  private static final Pattern CHANGED = Pattern.compile("minecraft:(farmland|moving_piston)");

  /// The blocks that fall, are not natural ground and carry nothing.
  private static final Pattern FALLING =
      Pattern.compile("minecraft:((chipped_|damaged_)?anvil|dragon_egg|suspicious_(sand|gravel))");

  /// The blocks that fall and carry a part where they rest on something, as gravel carries one.
  private static final Pattern POWDER = Pattern.compile("minecraft:(.*_)?concrete_powder");

  /// The boxes whose lid a part over them would keep shut, where they face up.
  private static final Pattern SHULKER_BOX = Pattern.compile("minecraft:(.*_)?shulker_box");

  /// The blocks that carry and have no full top, for a part whose foot needs one. Trapdoors and
  /// pistons are told by their states. A block that is not named is taken to have one.
  private static final Pattern NO_FULL_TOP =
      Pattern.compile(
          "minecraft:((.*_)?(bed|door|fence_gate|chest|cauldron|campfire|candle|cake|head|skull)"
              + "|(soul_)?lantern|chain|end_rod|lightning_rod|brewing_stand|bell|composter|hopper"
              + "|lectern|grindstone|stonecutter|enchanting_table|end_portal_frame|daylight_detector"
              + "|(calibrated_)?sculk_sensor|sculk_shrieker|ladder|repeater|comparator|cocoa"
              + "|flower_pot|potted_.*|(small|medium|large)_amethyst_bud|amethyst_cluster"
              + "|turtle_egg|sniffer_egg|sea_pickle|conduit|decorated_pot|pointed_dripstone"
              + "|chorus_plant)");

  /// The plants that Earthworks' foliage does not name, which a part may have at its foot.
  private static final Pattern GROWN =
      Pattern.compile(
          "minecraft:(wheat|carrots|potatoes|beetroots|(torchflower|pitcher)_crop|nether_wart"
              + "|(attached_)?(melon|pumpkin)_stem|(crimson|warped)_(fungus|roots)|nether_sprouts"
              + "|wither_rose|mangrove_propagule|bamboo_sapling|(twisting|weeping)_vines(_plant)?"
              + "|chorus_(flower|plant))");

  /// What Earthworks counts as foliage and needs no soil: it lies or clings on any block.
  private static final Set<String> NO_SOIL =
      Set.of("minecraft:snow", "minecraft:moss_carpet", "minecraft:glow_lichen");

  private FixtureFooting() {}

  /// Whether a part's lowest block, `foot`, can stand on a block: by its id as [#solid] has it, and
  /// by its state. A slab has a full top unless it is a bottom slab, and stairs do upside down. A
  /// piston that faces up would push the part, and a shulker box that faces up would be kept shut.
  /// A foot that needs the block under it, such as a torch, stands only on a full top. A plant at
  /// the foot needs soil, which the Engine does not say, so it stands only on a listed block.
  static boolean carries(NaturalGround ground, BlockState under, BlockState foot) {
    return solid(ground).test(under.block())
        && topped(under)
        && !inTheWay(under)
        && (!HeldBlocks.stands(foot) || fullTop(under))
        && (!plant(foot.block()) || listed(ground, under.block()));
  }

  /// Which blocks a part can stand on in some state, by their ids. The check, which is given ids
  /// alone, judges by these, so it passes whatever [#carries] does.
  static Predicate<String> solid(NaturalGround ground) {
    return block -> {
      if (listed(ground, block)) {
        return true;
      }
      // Leaves, vines and plants are vegetation, and logs are listed above.
      NaturalGround.Kind kind = ground.kindOf(new BlockState(block, Map.of()));
      return kind != NaturalGround.Kind.VEGETATION
          && !SupportBlocks.AIR.contains(block)
          && !SupportBlocks.WATER.contains(block)
          && !NOTHING_TO_STAND_ON.matcher(block).matches()
          && !CHANGED.matcher(block).matches()
          && !FALLING.matcher(block).matches();
    };
  }

  /// Whether a block is natural ground, bedrock or one of [#BUILT], which carry any part without
  /// the Engine being asked about them.
  static boolean listed(NaturalGround ground, String block) {
    NaturalGround.Kind kind = ground.kindOf(new BlockState(block, Map.of()));
    return kind == NaturalGround.Kind.ROCK
        || kind == NaturalGround.Kind.SOIL
        || SupportBlocks.BEDROCK.equals(block)
        || BUILT.matcher(block).matches();
  }

  /// A slab or stairs of the game that does not say which half it fills is taken for the bottom
  /// one. One of a mod is judged by what it does say.
  private static boolean topped(BlockState state) {
    String unsaid = state.block().startsWith("minecraft:") ? "bottom" : "";
    if (state.block().endsWith("_slab")) {
      return !state.property("type", unsaid).equals("bottom");
    }
    return !state.block().endsWith("_stairs") || !state.property("half", unsaid).equals("bottom");
  }

  /// Whether a block carries only where something is under it, which [FixtureWorld] looks at.
  static boolean falls(BlockState state) {
    return POWDER.matcher(state.block()).matches();
  }

  private static boolean plant(String block) {
    boolean foliage =
        VanillaTraits.foliage().contains(block)
            && !VanillaTraits.leaves().contains(block)
            && !NO_SOIL.contains(block);
    return foliage || GROWN.matcher(block).matches();
  }

  private static boolean inTheWay(BlockState state) {
    String block = state.block();
    if (SHULKER_BOX.matcher(block).matches()) {
      // A box that does not say faces up.
      return state.property("facing", "up").equals("up");
    }
    boolean piston =
        block.equals("minecraft:piston")
            || block.equals("minecraft:sticky_piston")
            || block.equals("minecraft:piston_head");
    return piston && state.property("facing", "").equals("up");
  }

  private static boolean fullTop(BlockState state) {
    String block = state.block();
    if (block.endsWith("_trapdoor")) {
      return state.property("half", "").equals("top") && state.property("open", "").equals("false");
    }
    // A piston that is out has its whole back face only when that faces up.
    if (block.endsWith("piston")) {
      return !state.property("extended", "").equals("true")
          || state.property("facing", "").equals("down");
    }
    return !NO_FULL_TOP.matcher(block).matches();
  }
}
