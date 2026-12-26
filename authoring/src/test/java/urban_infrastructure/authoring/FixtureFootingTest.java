package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.NaturalGround;
import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.space.BlockState;
import org.junit.jupiter.api.Test;

/// Which blocks carry a part, by the rules that need nothing asked of the Engine.
final class FixtureFootingTest {
  private static final NaturalGround GROUND = NaturalGround.read(FixtureSite.path(48).problem());

  private static final BlockState POST = block("minecraft:oak_fence");

  private static final BlockState TORCH = block("minecraft:torch");

  private static BlockState block(String id) {
    return new BlockState(id, Map.of());
  }

  private static BlockState block(String id, String property, String value) {
    return new BlockState(id, Map.of(property, value));
  }

  /// Checks what a foot can stand on, block by block of the game.
  private static void assertCarries(boolean carries, BlockState foot, String... blocks) {
    for (String name : blocks) {
      BlockState under = block("minecraft:" + name);
      assertEquals(carries, FixtureFooting.carries(GROUND, under, foot), name);
    }
  }

  @Test
  void naturalGroundAndWhatPeopleBuildWithCarry() {
    assertCarries(true, POST, "stone", "dirt", "sand", "bedrock", "stone_bricks", "oak_log");
    assertCarries(true, POST, "oak_fence", "stone_brick_wall", "iron_bars", "dirt_path");
  }

  @Test
  void aBlockThatNoRuleNamesCarries() {
    assertCarries(true, POST, "barrel", "copper_grate", "chest", "red_bed", "oak_door");
    assertCarries(true, POST, "oak_trapdoor", "oak_fence_gate", "ladder", "lantern", "chain");
    assertCarries(true, POST, "flower_pot", "potted_poppy", "player_head", "candle", "turtle_egg");
    assertCarries(true, POST, "repeater", "comparator", "grindstone", "pointed_dripstone");
    assertTrue(FixtureFooting.carries(GROUND, block("garden:crate"), POST));
    assertTrue(FixtureFooting.carries(GROUND, block("garden:carpet"), POST));
  }

  @Test
  void aBlockWithNothingToStandOnCarriesNothing() {
    assertCarries(false, POST, "white_carpet", "torch", "wall_torch", "redstone_wall_torch");
    assertCarries(false, POST, "rail", "powered_rail", "stone_button", "stone_pressure_plate");
    assertCarries(false, POST, "lever", "oak_sign", "oak_wall_hanging_sign", "white_wall_banner");
    assertCarries(false, POST, "redstone_wire", "tripwire", "tripwire_hook", "cobweb");
    assertCarries(false, POST, "tube_coral", "tube_coral_fan", "dead_tube_coral_wall_fan");
    assertCarries(false, POST, "wheat", "carrots", "potatoes", "beetroots", "nether_wart");
    assertCarries(false, POST, "torchflower_crop", "pitcher_crop", "melon_stem");
    assertCarries(false, POST, "attached_pumpkin_stem", "warped_fungus", "wither_rose");
    assertCarries(false, POST, "mangrove_propagule", "bamboo_sapling", "twisting_vines_plant");
    assertCarries(false, POST, "sculk_vein", "frogspawn", "powder_snow", "nether_portal");
    assertCarries(false, POST, "end_portal", "end_gateway", "fire", "soul_fire", "lava");
    assertCarries(false, POST, "crimson_roots", "warped_roots", "nether_sprouts");
    assertCarries(false, POST, "light", "structure_void");
  }

  @Test
  void airWaterPlantsAndLeavesCarryNothing() {
    assertCarries(false, POST, "air", "cave_air", "water", "kelp", "seagrass");
    assertCarries(false, POST, "grass", "poppy", "cactus", "moss_carpet", "snow", "vine");
    assertCarries(false, POST, "oak_leaves", "azalea_leaves", "oak_sapling");
  }

  @Test
  void aBlockThatThePartWouldChangeCarriesNothing() {
    assertCarries(false, POST, "farmland", "moving_piston");
  }

  @Test
  void aBlockThatFallsAndIsNoGroundCarriesNothing() {
    assertCarries(false, POST, "anvil", "chipped_anvil", "damaged_anvil");
    assertCarries(false, POST, "dragon_egg", "suspicious_sand", "suspicious_gravel");
    assertCarries(true, POST, "gravel", "red_sand", "white_concrete_powder");
    assertTrue(FixtureFooting.falls(block("minecraft:light_gray_concrete_powder")));
    assertEquals(false, FixtureFooting.falls(block("minecraft:white_concrete")));
  }

  @Test
  void aPistonThatFacesUpCarriesNothing() {
    for (String piston : List.of("piston", "sticky_piston", "piston_head")) {
      BlockState up = block("minecraft:" + piston, "facing", "up");
      BlockState north = block("minecraft:" + piston, "facing", "north");

      assertEquals(false, FixtureFooting.carries(GROUND, up, POST), piston);
      assertEquals(true, FixtureFooting.carries(GROUND, north, POST), piston);
    }
  }

  @Test
  void aShulkerBoxThatFacesUpCarriesNothing() {
    for (String box : List.of("shulker_box", "light_blue_shulker_box")) {
      BlockState up = block("minecraft:" + box, "facing", "up");
      BlockState east = block("minecraft:" + box, "facing", "east");

      assertEquals(false, FixtureFooting.carries(GROUND, up, POST), box);
      assertEquals(true, FixtureFooting.carries(GROUND, east, POST), box);
      assertCarries(false, POST, box);
    }
  }

  @Test
  void aBottomSlabAndStairsThatStandUprightCarryNothing() {
    BlockState bottom = block("minecraft:stone_slab", "type", "bottom");
    BlockState upright = block("minecraft:oak_stairs", "half", "bottom");

    assertEquals(false, FixtureFooting.carries(GROUND, bottom, POST));
    assertEquals(false, FixtureFooting.carries(GROUND, upright, POST));
    assertCarries(false, POST, "stone_slab", "oak_stairs");
    assertTrue(FixtureFooting.carries(GROUND, block("minecraft:stone_slab", "type", "top"), POST));
    assertTrue(FixtureFooting.carries(GROUND, block("minecraft:oak_stairs", "half", "top"), POST));
  }

  @Test
  void aSlabOfAModIsJudgedByWhatItSays() {
    BlockState bottom = block("garden:moss_slab", "type", "bottom");

    assertEquals(false, FixtureFooting.carries(GROUND, bottom, POST));
    assertTrue(FixtureFooting.carries(GROUND, block("garden:moss_slab"), POST));
  }

  @Test
  void aFootThatNeedsTheBlockUnderItStandsOnAFullTop() {
    assertCarries(
        true, TORCH, "barrel", "copper_grate", "crafting_table", "furnace", "scaffolding");
    assertTrue(FixtureFooting.carries(GROUND, block("garden:crate"), TORCH));
    assertCarries(false, TORCH, "chest", "ender_chest", "red_bed", "oak_door", "oak_fence_gate");
    assertCarries(false, TORCH, "lantern", "soul_lantern", "chain", "end_rod", "lightning_rod");
    assertCarries(false, TORCH, "brewing_stand", "bell", "water_cauldron", "composter", "hopper");
    assertCarries(false, TORCH, "lectern", "grindstone", "stonecutter", "enchanting_table");
    assertCarries(false, TORCH, "end_portal_frame", "daylight_detector", "sculk_shrieker");
    assertCarries(false, TORCH, "calibrated_sculk_sensor", "soul_campfire", "candle", "cake");
    assertCarries(false, TORCH, "red_candle_cake", "player_head", "skeleton_skull", "ladder");
    assertCarries(false, TORCH, "repeater", "comparator", "cocoa", "flower_pot", "potted_poppy");
    assertCarries(false, TORCH, "small_amethyst_bud", "amethyst_cluster", "turtle_egg");
    assertCarries(false, TORCH, "sniffer_egg", "sea_pickle", "conduit", "decorated_pot");
    assertCarries(false, TORCH, "pointed_dripstone", "chorus_plant", "piston_head");
    for (String foot : List.of("lantern", "candle", "rail", "white_carpet", "oak_door")) {
      assertCarries(false, block("minecraft:" + foot), "chest", "chain");
      assertCarries(true, block("minecraft:" + foot), "barrel");
    }
  }

  @Test
  void whatIsListedCarriesAFootThatNeedsItAsBefore() {
    assertCarries(true, TORCH, "stone", "oak_fence", "stone_brick_wall", "iron_bars");
  }

  @Test
  void aPlantAtTheFootStandsOnlyOnAListedBlock() {
    for (String plant : List.of("poppy", "oak_sapling", "wheat", "warped_fungus", "cactus")) {
      BlockState foot = block("minecraft:" + plant);

      assertCarries(true, foot, "dirt", "stone_bricks", "oak_fence");
      assertCarries(false, foot, "barrel", "chest", "chain", "oak_fence_gate", "crafting_table");
    }
    for (String foot : List.of("oak_leaves", "moss_carpet", "oak_log", "glow_lichen")) {
      assertCarries(true, block("minecraft:" + foot), "barrel");
    }
  }

  @Test
  void aTrapdoorHasAFullTopWhenItIsShutOverItsCell() {
    BlockState shut =
        new BlockState("minecraft:oak_trapdoor", Map.of("half", "top", "open", "false"));
    BlockState open =
        new BlockState("minecraft:oak_trapdoor", Map.of("half", "top", "open", "true"));
    BlockState low =
        new BlockState("minecraft:oak_trapdoor", Map.of("half", "bottom", "open", "false"));

    assertTrue(FixtureFooting.carries(GROUND, shut, TORCH));
    assertEquals(false, FixtureFooting.carries(GROUND, open, TORCH));
    assertEquals(false, FixtureFooting.carries(GROUND, low, TORCH));
  }

  @Test
  void aPistonThatIsOutHasAFullTopOnlyWhereItFacesDown() {
    BlockState in =
        new BlockState("minecraft:piston", Map.of("facing", "north", "extended", "false"));
    BlockState out =
        new BlockState("minecraft:piston", Map.of("facing", "north", "extended", "true"));
    BlockState down =
        new BlockState("minecraft:piston", Map.of("facing", "down", "extended", "true"));

    assertTrue(FixtureFooting.carries(GROUND, in, TORCH));
    assertEquals(false, FixtureFooting.carries(GROUND, out, TORCH));
    assertTrue(FixtureFooting.carries(GROUND, down, TORCH));
    BlockState sticky =
        new BlockState("minecraft:sticky_piston", Map.of("facing", "north", "extended", "true"));
    assertEquals(false, FixtureFooting.carries(GROUND, sticky, TORCH));
  }

  @Test
  void theCheckPassesEveryBlockThatCarries() {
    for (String name :
        List.of(
            "barrel",
            "copper_grate",
            "chest",
            "piston",
            "oak_trapdoor",
            "lantern",
            "stone",
            "gray_concrete_powder")) {
      assertTrue(FixtureFooting.solid(GROUND).test("minecraft:" + name), name);
    }
    assertTrue(FixtureFooting.solid(GROUND).test("garden:crate"));
    for (String name : List.of("air", "water", "oak_leaves", "rail", "farmland", "anvil")) {
      assertEquals(false, FixtureFooting.solid(GROUND).test("minecraft:" + name), name);
    }
  }
}
