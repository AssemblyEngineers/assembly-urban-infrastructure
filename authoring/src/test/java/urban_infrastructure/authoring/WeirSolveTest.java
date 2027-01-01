package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.Weir;

/// The solve of a weir between two waters, whole, on [WeirSite]: its stops, the rows of its check,
/// and what it writes. The straight site has its upper water at Y 64 over a bed at Y 62 up to x -1,
/// its lower water at Y 60 over a bed at Y 58 from x 1, the crest in the column at x 0, and walls
/// at z -2 and 2.
final class WeirSolveTest {
  private static final String CHECKED =
      " Checked: clearance_below, cells_allowed, inside_declared_box, removals_allowed,"
          + " drop_walled, drop_floored, walls_whole, crest_only_spill, water_as_stated.";

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  private static void assertStop(WeirSite site, String member, String reason) {
    Stop stop = site.stopped().stops().getFirst();
    assertEquals(reason, stop.reason());
    assertEquals(new StopSubject(WeirSite.SPILL, new Name(member)), stop.subject().orElseThrow());
  }

  /// The block of each cell that a solve plans, by its id.
  private static String block(Map<Position, BlockState> planned, long x, long y, long z) {
    BlockState state = planned.get(at(x, y, z));
    return state == null ? null : state.block().substring("minecraft:".length());
  }

  private static Map<Position, BlockState> planned(WeirSite site) {
    return WeirSite.planned(site.accept(site.solved()));
  }

  private static WeirSite dug() {
    var site = WeirSite.straight();
    site.dig();
    return site;
  }

  @Test
  void theStraightWeirLetsTheCanalFall() {
    var site = WeirSite.straight();

    Solution solution = site.solved();
    Map<Position, BlockState> planned = WeirSite.planned(site.accept(solution));

    assertEquals(
        "Planned weir spill: water goes from Y 64 (water_body head_water) over a crest 3 wide and 1"
            + " long and down to Y 60 (water_body tail_water). Its sill is at Y 63 and its walls"
            + " reach Y 65."
            + CHECKED,
        solution.summary());
    for (long z = -1; z <= 1; z++) {
      assertEquals("polished_andesite", block(planned, 0, 63, z), "sill " + z);
      assertEquals("stone_bricks", block(planned, 0, 59, z), "under the sill " + z);
      assertEquals("air", block(planned, 0, 64, z), "crest " + z);
    }
    for (long z : new long[] {-2, 2}) {
      assertEquals("stone_bricks", block(planned, 0, 65, z), "crest wall " + z);
      assertEquals("stone_bricks", block(planned, 1, 65, z), "fall wall " + z);
      assertEquals("stone_bricks", block(planned, 1, 61, z), "fall wall " + z);
    }
    // No floor where the lower water lies under the fall, and no water written anywhere.
    assertTrue(planned.values().stream().noneMatch(WeirSite.WATER::equals));
    assertEquals(null, block(planned, 1, 60, 0));
  }

  @Test
  void aPathDrawnFromTheLowerWaterSolvesTheSameWay() {
    var forward = WeirSite.straight();
    var backward = WeirSite.straight();
    backward.weir.put("path", List.of(at(6, 64, 0), at(0, 64, 0)));

    assertEquals(planned(forward), planned(backward));
  }

  @Test
  void theWaterOfTheWorldCountsWithoutMembers() {
    var named = WeirSite.straight();
    var world = WeirSite.straight();
    world.weir.remove("upper");
    world.weir.remove("lower");
    named.dig();
    world.dig();

    Solution solution = world.solved();

    assertTrue(
        solution.summary().startsWith("Planned weir spill: water goes from Y 64 over a crest"),
        solution.summary());
    assertEquals(planned(named), WeirSite.planned(world.accept(solution)));
  }

  @Test
  void theBuiltWeirSolvesAgainToNoChangeWithWaterRunningThroughIt() {
    var site = dug();
    site.build(site.accept(site.solved()));
    var flowing = new BlockState("minecraft:water", Map.of("level", "1"));
    var falling = new BlockState("minecraft:water", Map.of("level", "8"));
    for (long z = -1; z <= 1; z++) {
      site.put(at(0, 64, z), flowing);
      for (long y = 61; y <= 64; y++) {
        site.put(at(1, y, z), falling);
      }
    }

    Solved again = site.accept(site.solved());

    WeirSite.planned(again)
        .forEach((where, state) -> {
          if (!state.equals(WeirSite.AIR)) {
            assertEquals(site.now(where), state, where.toString());
          }
        });
  }

  @Test
  void everyDropFromOneToTwentyFourSolves() {
    for (long drop = 1; drop <= 24; drop++) {
      var site = WeirSite.straight();
      long low = 64 - drop;
      site.channel("tail_water", 1, 30, low, false);
      site.ground = (x, _) -> x <= 0 ? 64 : 64 - 24;

      Solution solution = site.solved();
      site.build(site.accept(solution));

      assertTrue(solution.summary().contains("down to Y " + low + " "), solution.summary());
    }
  }

  @Test
  void aLowerWaterFurtherOnGetsAFloorOrAStair() {
    var floor = WeirSite.straight();
    floor.weir.put("path", List.of(at(0, 64, 0), at(10, 64, 0)));
    floor.channel("tail_water", 8, 30, 60, false);
    Solution flat = floor.solved();
    Map<Position, BlockState> planned = WeirSite.planned(floor.accept(flat));
    assertTrue(
        flat.summary().contains(" A floor 7 long leads to the lower water."), flat.summary());
    for (long x = 1; x <= 7; x++) {
      assertEquals("cobblestone", block(planned, x, 60, 0), "x " + x);
    }

    var stair = WeirSite.straight();
    stair.weir.put("path", List.of(at(0, 64, 0), at(20, 64, 0)));
    stair.channel("tail_water", 18, 30, 60, false);
    Solution steps = stair.solved();
    Map<Position, BlockState> laid = WeirSite.planned(stair.accept(steps));
    assertTrue(
        steps.summary().contains(" A floor 17 long leads to the lower water, in 3 steps."),
        steps.summary());
    // Six, six and five long, one down each, the last at the lower level.
    assertEquals("cobblestone", block(laid, 1, 62, 0));
    assertEquals("cobblestone", block(laid, 6, 62, 0));
    assertEquals("cobblestone", block(laid, 7, 61, 0));
    assertEquals("cobblestone", block(laid, 12, 61, 0));
    assertEquals("cobblestone", block(laid, 13, 60, 0));
    assertEquals("cobblestone", block(laid, 17, 60, 0));
  }

  @Test
  void aLowerWaterTooFarForAStairStops() {
    var site = WeirSite.straight();
    site.weir.put("path", List.of(at(0, 64, 0), at(20, 64, 0)));
    site.channel("tail_water", 17, 30, 62, false);
    site.ground = (x, _) -> x <= 0 ? 64 : 62;

    assertStop(
        site,
        "path",
        "The lower water of spill starts 16 blocks past the fall. Water runs 7 blocks past an edge,"
            + " and a drop of 2 has room for 1 step, which reach 7. Draw the lower water closer to"
            + " the crest, or give it a lower level.");

    // One block further than the water runs would need a step at the height of the sill.
    site.channel("tail_water", 8, 30, 62, false);
    site.solved();
    site.channel("tail_water", 9, 30, 62, false);
    assertTrue(site.stopped().summary().contains("starts 8 blocks past the fall."));
  }

  @Test
  void aDropOfOneReachesALowerWaterSixBlocksOnAndNoFurther() {
    var site = WeirSite.straight();
    site.weir.put("path", List.of(at(0, 64, 0), at(10, 64, 0)));
    site.channel("tail_water", 6, 30, 63, false);
    site.ground = (x, _) -> x <= 0 ? 64 : 63;
    site.solved();

    // Seven blocks on, the water from the sill's edge ends one block short of the lower water.
    site.channel("tail_water", 7, 30, 63, false);
    assertStop(
        site,
        "path",
        "The lower water of spill is 1 block under the upper one, so the water runs from the upper"
            + " water to the lower without a fall. Water runs 7 blocks from the upper water, and the"
            + " way to the lower one is 8 blocks. Draw the lower water closer, or give it a lower"
            + " level.");
  }

  @Test
  void aWiderCanalIsClosedByHeadWallsAndANarrowerOneRunsIn() {
    var wide = WeirSite.straight();
    wide.lake("head_water", -20, -1, 9, 64, 2, false);
    wide.lake("tail_water", 1, 30, 9, 60, 2, false);
    Map<Position, BlockState> planned = planned(wide);
    for (long z = 2; z <= 4; z++) {
      assertEquals("stone_bricks", block(planned, 0, 64, z), "head " + z);
      assertEquals("stone_bricks", block(planned, 0, 64, -z), "head " + -z);
    }

    var narrow = WeirSite.straight();
    narrow.lake("head_water", -20, -1, 1, 64, 2, false);
    narrow.lake("tail_water", 1, 30, 1, 60, 2, false);
    Map<Position, BlockState> laid = planned(narrow);
    // The lanes past the canal get a floor over the lower water's level and a cross wall.
    assertEquals("cobblestone", block(laid, 1, 60, 1));
    assertEquals("cobblestone", block(laid, 1, 60, -1));
    assertEquals("stone_bricks", block(laid, 2, 60, 1));
  }

  @Test
  void theCrestCanBeLongAndWide() {
    var site = WeirSite.straight();
    site.types = "\nweir_type broad { clear_width = 5 crest = 3 thick = 2 margin = 2 }\n";
    site.weir.put("type", "broad");
    site.channel("tail_water", 3, 30, 60, false);

    Solution solution = site.solved();
    Map<Position, BlockState> planned = WeirSite.planned(site.accept(solution));

    assertTrue(solution.summary().contains("over a crest 5 wide and 3 long"), solution.summary());
    assertTrue(solution.summary().contains("its walls reach Y 66."), solution.summary());
    for (long x = 0; x <= 2; x++) {
      assertEquals("polished_andesite", block(planned, x, 63, 2), "x " + x);
      assertEquals("stone_bricks", block(planned, x, 66, 4), "x " + x);
    }
  }

  @Test
  void theWeirSetsItsOwnClearWidth() {
    var site = WeirSite.straight();
    site.weir.put("clear_width", 1L);

    Solution solution = site.solved();

    assertTrue(solution.summary().contains("over a crest 1 wide"), solution.summary());
  }

  @Test
  void theWeirTurnsWithItsPath() {
    var site = WeirSite.straight();
    site.weir.put("path", List.of(at(0, 64, 0), at(10, 64, 4)));
    site.channels.put(
        "tail_water", new LockSite.Channel(List.of(at(1, 0, 4), at(30, 0, 4)), 9, 60, 2, true));
    site.dig();

    Solved solved = site.accept(site.solved());
    site.build(solved);
  }

  @Test
  void theWeirRunsAlongZ() {
    var site = WeirSite.straight();
    site.weir.put("path", List.of(at(0, 64, 0), at(0, 64, 6)));
    site.channels.put(
        "head_water", new LockSite.Channel(List.of(at(0, 0, -20), at(0, 0, -1)), 3, 64, 2, false));
    site.channels.put(
        "tail_water", new LockSite.Channel(List.of(at(0, 0, 1), at(0, 0, 30)), 3, 60, 2, false));
    site.ground = (_, z) -> z <= 0 ? 64 : 60;

    Map<Position, BlockState> planned = planned(site);

    assertEquals("polished_andesite", block(planned, 0, 63, 0));
    assertEquals("stone_bricks", block(planned, 2, 65, 1));
    assertEquals("stone_bricks", block(planned, -2, 65, 1));
  }

  @Test
  void twoWeirsInARowStepTheCanalTwice() {
    var first = WeirSite.straight();
    first.channel("tail_water", 1, 8, 60, false);
    first.build(first.accept(first.solved()));

    var second = WeirSite.straight();
    second.weir.put("path", List.of(at(9, 60, 0), at(15, 60, 0)));
    second.channel("head_water", 1, 8, 60, false);
    second.channel("tail_water", 10, 30, 56, false);
    second.ground = (x, _) -> x <= 9 ? 60 : 56;

    Solution solution = second.solved();
    assertTrue(solution.summary().contains("from Y 60"), solution.summary());
  }

  // Stops

  @Test
  void aWeirNeedsAPathOfItsOwnOfTwoPoints() {
    var site = WeirSite.straight();
    site.weir.put("radius", List.of(4L));
    assertStop(
        site,
        "radius",
        "The weir spill has radius. A weir stands on a straight path of its own between two points,"
            + " so leave radius out.");

    site.weir.remove("radius");
    site.weir.remove("path");
    assertEquals(
        "The weir spill has no path. Give it two points, where the crest starts and in the lower"
            + " water.",
        site.stopped().stops().getFirst().reason());

    site.weir.put("path", List.of(at(0, 64, 0), at(3, 64, 0), at(6, 64, 0)));
    assertStop(
        site,
        "path",
        "The path of the weir spill has 3 points. A weir is straight, from one point at its upper"
            + " water to one at its lower water.");

    site.weir.put("path", List.of(at(0, 64, 0), at(0, 70, 0)));
    assertStop(site, "path", "The two points of the path of spill are in one column.");

    site.weir.put("path", List.of(at(0, 64, 0), at(500, 64, 0)));
    assertStop(site, "path", "A point of the path of spill is outside the assembly.");
  }

  @Test
  void theTypeHasToBeAWeirType() {
    var site = WeirSite.straight();
    site.weir.put("type", "std_quay");

    assertStop(site, "type", "The element std_quay, named as a type, is not a weir_type.");
  }

  @Test
  void aNumberOutOfRangeStopsAtTheElementThatGivesIt() {
    var site = WeirSite.straight();
    site.types = "\nweir_type long_crest { crest = 4 }\n";
    site.weir.put("type", "long_crest");

    Stop stop = site.stopped().stops().getFirst();

    assertEquals("The crest of long_crest is 4, and it is from 1 to 3.", stop.reason());
    assertEquals(
        new StopSubject(new Name("long_crest"), new Name("crest")), stop.subject().orElseThrow());
  }

  @Test
  void theKitHasToDrawEveryRoleInWholeBlocks() {
    var site = WeirSite.straight();
    site.kit.remove("sill");
    assertTrue(site.stopped().summary().contains("sill"), site.stopped().summary());

    site.kit.put("sill", "minecraft:stone_brick_slab");
    assertTrue(site.stopped().summary().contains("stone_brick_slab"), site.stopped().summary());
  }

  @Test
  void anEndWithoutWaterStops() {
    var site = WeirSite.straight();
    site.weir.remove("upper");
    site.weir.remove("lower");

    String reason = site.stopped().summary();

    assertTrue(reason.startsWith("No water is at the first point of the path of spill"), reason);
  }

  /// The edge of a water_body that is named already is where its end belongs, and no more names it.
  @Test
  void aNamedWaterThatStopsShortOfItsPointIsNotAskedForAgain() {
    var site = WeirSite.straight();
    site.channel("head_water", -20, -4, 64, false);

    String reason = site.stopped().summary();

    assertTrue(reason.contains("A water_body that upper or lower names counts only where"), reason);
    assertFalse(reason.contains("name the water_body there"), reason);
  }

  @Test
  void twoWatersAtOneLevelStop() {
    var site = WeirSite.straight();
    site.channel("tail_water", 1, 30, 64, false);
    site.ground = (_, _) -> 64;

    String reason = site.stopped().summary();

    assertTrue(reason.contains("stands at Y 64"), reason);
  }

  @Test
  void aBodyThatIsNoWaterBodyStops() {
    var site = WeirSite.straight();
    site.weir.put("upper", "std_weir");

    assertStop(site, "upper", "The element std_weir, named in upper, is not a water_body.");
  }

  @Test
  void aLowerWaterThatDoesNotLieAheadStops() {
    var site = WeirSite.straight();
    site.channel("tail_water", -20, -1, 60, true);
    site.weir.remove("upper");
    site.channels.remove("head_water");
    site.weir.put("path", List.of(at(0, 64, 0), at(6, 60, 0)));

    assertTrue(!site.stopped().summary().isEmpty());
  }

  @Test
  void aHeadWallThatCannotBeTiedInStops() {
    var site = WeirSite.straight();
    site.lake("head_water", -20, -1, 3, 64, 2, true);
    site.lake("tail_water", 1, 30, 3, 60, 2, true);
    // The upper side lies open past the canal, as far as the site goes.
    site.ground = (x, z) -> x <= 1 && Math.abs(z) > 1 ? 63 : x <= 0 ? 64 : 60;
    site.weir.remove("upper");
    site.bounds = new Box(at(-64, 0, -100), at(127, 127, 100));

    String reason = site.stopped().summary();
    assertTrue(
        reason.startsWith(
            "The head wall of the weir spill cannot be tied in: 64 blocks out, water still gets past"
                + " its end at "),
        reason);

    site.bounds = new Box(at(-64, 0, -20), at(127, 127, 20));
    String edge = site.stopped().summary();
    assertTrue(
        edge.startsWith(
            "The head wall of the weir spill cannot be tied in: at the edge of the "
                + "assembly, water still"
                + " gets past its end at "),
        edge);
  }

  @Test
  void anUpperSideThatIsOpenBesideTheCrestStops() {
    var site = WeirSite.straight();
    site.lake("head_water", -20, -1, 1, 64, 2, true);
    site.ground = (x, z) -> x == -1 && Math.abs(z) == 1 ? 62 : x <= 0 ? 64 : 60;

    String reason = site.stopped().summary();

    assertTrue(
        reason.startsWith("Beside the crest of spill the upper side is open at [-1, 64, "), reason);
  }

  @Test
  void aColumnWithNothingToStandOnStops() {
    var site = WeirSite.straight();
    for (long y = 0; y <= 57; y++) {
      site.blocks.put(at(1, y, 2), WeirSite.AIR);
    }

    String reason = site.stopped().summary();

    assertTrue(reason.startsWith("Nothing bears under the weir spill at [1, "), reason);
  }

  @Test
  void aBlockOfSomebodyElsesStopsTheSolve() {
    var site = dug();
    site.blocks.put(at(1, 62, 2), new BlockState("minecraft:oak_planks", Map.of()));

    String reason = site.stopped().summary();

    assertTrue(reason.contains("[1, 62, 2]"), reason);
  }

  /// The cells are one that held the bank before the weir and two that held nothing, one of them
  /// under the fall. The blocks are the weir's own kind and natural ground.
  @Test
  void aBlockPutInTheWaterwayOfABuiltWeirStopsTheNextSolve() {
    for (Position where : List.of(at(0, 64, 0), at(1, 61, 0), at(1, 64, 0))) {
      for (String block :
          List.of("polished_andesite", "cobblestone", "dirt", "sand", "poppy", "snow")) {
        var site = dug();
        site.build(site.accept(site.solved()));
        site.put(where, new BlockState("minecraft:" + block, Map.of()));

        Stop stop = site.stopped().stops().getFirst();

        assertEquals(new Box(where, where), stop.box(), block);
        assertTrue(stop.reason().contains("captured minecraft:" + block), stop.reason());
      }
    }
  }

  /// The record of ground knows a cell by the block that stood there first, so that block put back
  /// reads as ground that was never cleared, as for every structure.
  @Test
  void theGroundThatStoodThereBeforeIsClearedAgain() {
    var site = dug();
    site.build(site.accept(site.solved()));
    var where = at(0, 64, 0);
    site.put(where, new BlockState("minecraft:stone", Map.of()));

    assertEquals("air", block(planned(site), 0, 64, 0));
  }

  @Test
  void waterThatFlowsAnywhereInTheWaterwayStopsNoSolve() {
    var flowing = new BlockState("minecraft:water", Map.of("level", "1"));
    for (long x = 0; x <= 1; x++) {
      for (long y = x == 0 ? 64 : 61; y <= 65; y++) {
        var site = dug();
        site.build(site.accept(site.solved()));
        site.put(at(x, y, 0), flowing);

        site.accept(site.solved());
      }
    }
  }

  @Test
  void aProtectedBoxStopsTheSolve() {
    var site = dug();
    site.protections.add(new Box(at(0, 40, -5), at(2, 80, 5)));

    assertTrue(site.stopped().summary().contains("protect"), site.stopped().summary());
  }

  @Test
  void sandAndATreeInTheWayAreTaken() {
    var site = WeirSite.straight();
    var sand = new BlockState("minecraft:sand", Map.of());
    var log = new BlockState("minecraft:oak_log", Map.of("axis", "y"));
    site.blocks.put(at(1, 61, 0), sand);
    for (long y = 61; y <= 66; y++) {
      site.blocks.put(at(3, y, 3), log);
    }
    site.ground = (x, _) -> x <= 0 ? 64 : 60;

    Solution solution = site.solved();

    assertEquals("air", block(WeirSite.planned(site.accept(solution)), 1, 61, 0));
  }

  // Changes after a build

  @Test
  void aWeirWhoseLowerWaterWentDownTakesTheOldWallsAlong() {
    var site = dug();
    site.build(site.accept(site.solved()));
    site.channel("tail_water", 1, 30, 56, true);
    site.ground = (x, _) -> x <= 0 ? 64 : 56;

    Map<Position, BlockState> planned = planned(site);

    assertEquals("stone_bricks", block(planned, 1, 57, 2));
    assertEquals("stone_bricks", block(planned, 0, 55, 0));
  }

  /// The grass, the snow and a plant of two blocks lie on the bank over the crest, where the upper
  /// block of the plant stands over the walls' height, and the poppy where the coping of a side
  /// wall goes.
  @Test
  void plantsInTheWayAreClearedAndComeBackWhenTheWeirMoves() {
    var site = dug();
    var plants =
        Map.of(
            at(0, 65, 0), new BlockState("minecraft:short_grass", Map.of()),
            at(0, 65, -2), new BlockState("minecraft:poppy", Map.of()),
            at(0, 65, 1), new BlockState("minecraft:snow", Map.of("layers", "1")),
            at(0, 65, -1), new BlockState("minecraft:tall_grass", Map.of("half", "lower")),
            at(0, 66, -1), new BlockState("minecraft:tall_grass", Map.of("half", "upper")));
    site.blocks.putAll(plants);

    Solved first = site.accept(site.solved());
    Map<Position, BlockState> cleared = WeirSite.planned(first);
    site.build(first);
    site.weir.put("path", List.of(at(0, 64, 8), at(6, 64, 8)));
    site.channels.put(
        "head_water", new LockSite.Channel(List.of(at(-20, 0, 8), at(-1, 0, 8)), 3, 64, 2, true));
    site.channels.put(
        "tail_water", new LockSite.Channel(List.of(at(1, 0, 8), at(30, 0, 8)), 3, 60, 2, true));
    Map<Position, BlockState> back = planned(site);

    assertEquals("air", block(cleared, 0, 65, 0));
    assertEquals("stone_bricks", block(cleared, 0, 65, -2));
    assertEquals("air", block(cleared, 0, 65, 1));
    assertEquals("air", block(cleared, 0, 65, -1));
    assertEquals("air", block(cleared, 0, 66, -1));
    plants.forEach((where, plant) -> assertEquals(plant, back.get(where), where.toString()));
  }

  /// Sand that rests on rock holds water, as the head walls take it to.
  @Test
  void aWeirBetweenSandyBanksPassesItsCheck() {
    var site = dug();
    var sand = new BlockState("minecraft:sand", Map.of());
    for (long x = -20; x <= 0; x++) {
      for (long z = 2; z <= 4; z++) {
        for (long y = 63; y <= 64; y++) {
          site.blocks.put(at(x, y, z), sand);
          site.blocks.put(at(x, y, -z), sand);
        }
      }
    }

    Solution solution = site.solved();

    assertTrue(solution.summary().endsWith(CHECKED), solution.summary());
  }

  @Test
  void aMovedWeirGivesBackWhatItTook() {
    var site = dug();
    Solved first = site.accept(site.solved());
    Map<Position, BlockState> before = WeirSite.planned(first);
    site.build(first);
    site.weir.put("path", List.of(at(0, 64, 8), at(6, 64, 8)));
    site.lake("head_water", -20, -1, 3, 64, 2, true);
    site.channels.put(
        "head_water", new LockSite.Channel(List.of(at(-20, 0, 8), at(-1, 0, 8)), 3, 64, 2, true));
    site.channels.put(
        "tail_water", new LockSite.Channel(List.of(at(1, 0, 8), at(30, 0, 8)), 3, 60, 2, true));

    Map<Position, BlockState> planned = planned(site);

    before.forEach((where, state) -> {
      if (state.block().equals("minecraft:stone_bricks") && where.z() < 3) {
        assertTrue(planned.containsKey(where), where.toString());
      }
    });
  }

  // The rows of its check

  /// A solve whose lowering leaves out or adds cells, which the check has to find.
  private static String failing(WeirSite site, Predicate<Position> dropped, Position added) {
    site.relaid =
        lowering -> {
          var cells = new LinkedHashMap<Position, LoweredCell>(((Lowered) lowering).cells());
          cells.keySet().removeIf(dropped);
          if (added != null) {
            cells.put(
                added, new LoweredCell(WeirSite.WATER, cells.values().iterator().next().part()));
          }
          return new Lowered(cells, Map.of());
        };
    return site.stopped().summary();
  }

  @Test
  void aHoleInTheFallsWallFailsItsRows() {
    String reason = failing(dug(), at(1, 62, 2)::equals, null);

    assertTrue(reason.contains("drop_walled"), reason);
    assertTrue(reason.contains("walls_whole"), reason);
    assertTrue(reason.contains("[1, 62, 2]"), reason);
  }

  /// A site with no rock in the crest's column as high as the sill, so that a cell left out of a
  /// wall there is empty.
  private static WeirSite open() {
    var site = dug();
    site.ground = (x, z) -> x < 0 || x == 0 && Math.abs(z) > 5 ? 64 : x == 0 ? 62 : 60;
    return site;
  }

  @Test
  void aHoleInTheCrestsWallFailsItsRows() {
    String reason = failing(open(), at(0, 64, -2)::equals, null);

    assertTrue(reason.contains("drop_walled"), reason);
    assertTrue(reason.contains("walls_whole"), reason);
  }

  @Test
  void aHoleInTheFloorFailsItsRow() {
    var site = dug();
    site.weir.put("path", List.of(at(0, 64, 0), at(10, 64, 0)));
    site.channel("tail_water", 8, 30, 60, true);
    site.ground = (x, _) -> x <= 0 ? 64 : 58;

    String reason = failing(site, at(3, 60, 0)::equals, null);

    assertTrue(reason.contains("drop_floored"), reason);
    assertTrue(reason.contains("walls_whole"), reason);
  }

  @Test
  void aHoleInTheHeadWallFailsTheSpillRow() {
    var site = open();
    site.lake("head_water", -20, -1, 9, 64, 2, true);
    site.lake("tail_water", 1, 30, 9, 60, 2, true);

    String reason = failing(site, at(0, 64, 3)::equals, null);

    assertTrue(reason.contains("crest_only_spill"), reason);
  }

  @Test
  void waterThatTheWeirDoesNotStateFailsItsRow() {
    String reason = failing(dug(), _ -> false, at(3, 62, 2));

    assertTrue(reason.contains("water_as_stated"), reason);
    assertTrue(reason.contains("[3, 62, 2]"), reason);
  }

  /// An earthwork reads from these where water leaves through the weir, and at what height it has
  /// to leave the ground under the sill and the walls.
  @Test
  void theFormationSaysWhereWaterLeavesAndHoldsTheGround() {
    Solution solution = WeirSite.straight().solved();
    var formation = Formation.decode(solution.others().getFirst().data());

    for (Position water : List.of(at(0, 64, 0), at(1, 61, 0))) {
      assertTrue(
          formation.claims().stream().anyMatch(claim -> claim.spill() && covers(claim, water)),
          "no spill at " + water);
    }
    Map<Long, Integer> held = new LinkedHashMap<>();
    formation.rows().stream()
        .filter(row -> row.x() == 0)
        .forEach(row -> held.put((long) row.z(), row.topY()));
    assertEquals(63, held.get(0L));
    assertEquals(65, held.get(2L));
  }

  private static boolean covers(Formation.Claim claim, Position at) {
    return claim.x() == at.x()
        && claim.z() == at.z()
        && claim.fromY() <= at.y()
        && claim.toY() >= at.y();
  }

  @Test
  void bothWatersAreInputsOfTheSolvedFile() {
    SolvedInputs inputs = WeirSite.straight().inputs();

    var members = new ArrayList<Name>();
    for (int i = 0; i < inputs.size(); i++) {
      members.add(inputs.member(i));
    }
    assertTrue(members.containsAll(List.of(Weir.UPPER.name(), Weir.LOWER.name())), "" + members);
  }

  @Test
  void theCopingIsTheSectionsOwnWhereItDrawsOne() {
    var site = WeirSite.straight();
    site.kit.put("coping", "minecraft:smooth_stone");

    Map<Position, BlockState> planned = planned(site);

    assertEquals("smooth_stone", block(planned, 0, 65, 2));
    assertEquals("stone_bricks", block(planned, 0, 64, 2));
  }
}
