package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Tunnel;

/// A tunnel solved whole, over the stand-in site of the bridge tests. The line is level at y 64,
/// heading +x, from x 0 to 40, and the rock reaches y 90 unless a test says otherwise. The bore is
/// 5 wide and 7 high, so it is clear from y 65 to 71 and its roof is at y 72 and 73.
final class TunnelSolverTest {
  private static final long END = 40;

  private static BridgeSite tunnel() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(END, 64, 0)));
    site.bridge.put("clear_width", 5L);
    site.bridge.put("type", "std_bored");
    site.ground = (_, _) -> 90;
    return site;
  }

  @Test
  void boresThroughRockAndTellsTheLeastCover() {
    Solution solution = solved(tunnel());

    assertTrue(
        solution
            .summary()
            .startsWith(
                "A bored tunnel of std_bored, 41 blocks long. The least cover is 17 blocks, at"
                    + " station 0, [0, "),
        solution.summary());
    assertTrue(solution.summary().endsWith("Cover by station: 0 to 40: 17."), solution.summary());
  }

  @Test
  void theCoverIsTheUnbrokenSolidBlocksOverTheLining() {
    BridgeSite site = tunnel();
    for (long z = -3; z <= 3; z++) {
      site.blocks.put(new Position(20, 79, z), "minecraft:air");
    }

    Solution solution = solved(site);

    assertTrue(solution.summary().contains("19: 17, 20: 5, 21 to 40: 17."), solution.summary());
  }

  @Test
  void everyStationIsClearFiveWideAndSevenHigh() {
    BridgeSite site = tunnel();
    Solved solved = accept(site, solved(site));

    List<Position> cleared =
        solved.cells().stream().filter(cell -> cell.part() == null).map(SolvedCell::at).toList();
    for (long x = 0; x <= END; x++) {
      for (long y = 65; y <= 71; y++) {
        for (long z = -2; z <= 2; z++) {
          assertTrue(cleared.contains(new Position(x, y, z)), "clear " + x + " " + y + " " + z);
        }
      }
    }
    assertEquals(41 * 7 * 5, cleared.size());
  }

  @Test
  void aMovedTunnelGivesBackTheRockItCleared() {
    BridgeSite site = tunnel();
    site.build(accept(site, solved(site)));
    assertEquals("minecraft:air", site.block(20, 68, 0));

    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(END, 64, 20)));
    site.build(accept(site, solved(site)));

    assertTrue(
        site.changes().keySet().stream().allMatch(at -> at.z() >= 17 && at.z() <= 23),
        "the old bore is rock again");
    assertEquals("minecraft:stone", site.block(20, 68, 0));
    assertEquals("minecraft:air", site.block(20, 68, 20));
  }

  @Test
  void aMovedTunnelWritesItsRockBackIntoWaterOnlyWhileItsPlanIsNotBuilt() {
    BridgeSite site = tunnel();
    site.build(accept(site, solved(site)));
    // A bore that is empty already has no cell, so nothing of it reads as a plan's result.
    assertEquals(List.of(), accept(site, solved(site)).cells());
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(END, 64, 20)));
    accept(site, solved(site));
    var old = new Position(20, 65, 0);
    var water = new BlockState("minecraft:water", Map.of("level", "0"));
    site.put(old, water);

    Solved unbuilt = accept(site, solved(site));

    assertTrue(givesRock(unbuilt, old), "the new bore is still rock");
    site.build(unbuilt);
    site.put(old, water);
    assertTrue(!givesRock(accept(site, solved(site)), old), "the channel stays");
  }

  /// A line moved away and back before any plan is built, over a cell that water has taken. The
  /// tunnel sets its own block there again, and no later solve takes the water for a change.
  @Test
  void solvesAgainAndAgainOverWaterThatTookItsCellBeforeAMoveBack() {
    BridgeSite site = tunnel();
    site.build(accept(site, solved(site)));
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(END, 64, 20)));
    Position old =
        accept(site, solved(site)).cells().stream()
            .filter(cell -> givesRock(cell) && cell.expected() != null)
            .filter(cell -> !cell.expected().block().equals("minecraft:air"))
            .findFirst()
            .orElseThrow()
            .at();
    site.put(old, new BlockState("minecraft:water", Map.of("level", "0")));
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(END, 64, 0)));

    for (int solve = 0; solve < 3; solve++) {
      accept(site, solved(site));
    }
  }

  /// The layout reads the water that stands in a cell, though the history is shown its ground, so
  /// the tunnel counts no cover where water has taken the ground over it.
  @Test
  void countsNoCoverWhereWaterHasTakenTheGroundOverItsLining() {
    BridgeSite site = tunnel();
    site.bridge.put("clear_width", 3L);
    site.ground = (_, _) -> 84;
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(10, 64, 0)));
    site.build(accept(site, solved(site)));
    site.bridge.put("path", List.of(new Position(0, 62, 0), new Position(10, 62, 0)));
    var water = new BlockState("minecraft:water", Map.of("level", "0"));
    accept(site, solved(site)).cells().stream()
        .filter(cell -> givesRock(cell) && cell.expected() != null && cell.at().y() == 73)
        .forEach(cell -> site.put(cell.at(), water));

    assertStops(site, "of ground over its lining", "path");
  }

  private static boolean givesRock(SolvedCell cell) {
    return cell.part() != null && cell.part().content().block().equals("minecraft:stone");
  }

  private static boolean givesRock(Solved solved, Position at) {
    return solved.cells().stream()
        .anyMatch(cell ->
            cell.at().equals(at)
                && cell.part() != null
                && cell.part().content().block().equals("minecraft:stone"));
  }

  @Test
  void aPathOfItsOwnNeedsAClearWidth() {
    BridgeSite site = tunnel();
    site.bridge.remove("clear_width");

    assertStops(site, "a tunnel with a path of its own needs clear_width", "clear_width");
  }

  @Test
  void aClearSpaceIsNoNarrowerThanTheDeckItCarries() {
    BridgeSite site = tunnel();
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(END, 64, 0)));
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.put("carries", "road");
    site.bridge.put("clear_width", 3L);

    assertStops(
        site, "clear_width is 3, narrower than the 5 of the deck it carries.", "clear_width");
  }

  @Test
  void theClearWidthAndTheCoverHaveRanges() {
    BridgeSite wide = tunnel();
    wide.bridge.put("clear_width", 66L);
    assertStops(wide, "clear_width of the tunnel arch is 66, and it takes 1 to 65.", "clear_width");

    BridgeSite thin = tunnel();
    thin.bridge.put("min_cover", 1L);
    assertStops(thin, "min_cover of the tunnel arch is 1, and it takes 2 to 384.", "min_cover");
  }

  @Test
  void stopsAtTheStationWhereTheCoverIsThinnerThanMinCover() {
    BridgeSite site = tunnel();
    site.ground = (x, _) -> x == 30 ? 74 : 90;

    assertStops(
        site,
        "has 1 block of ground over its lining at station 30, at [30, 74, -3], and needs 2.",
        "path");
  }

  @Test
  void theMemberOfTheTunnelWinsOverTheTypesMinCover() {
    BridgeSite site = tunnel();
    site.bridge.put("min_cover", 30L);

    assertStops(site, "has 17 blocks of ground over its lining at station 0", "path");
  }

  @Test
  void waterOverAThinRoofStops() {
    BridgeSite site = tunnel();
    site.ground = (x, _) -> x == 30 ? 74 : 90;
    for (long y = 75; y <= 80; y++) {
      site.blocks.put(new Position(30, y, -3), "minecraft:water");
    }

    assertStops(site, "Above that is minecraft:water.", "path");
  }

  @Test
  void stopsWhereWaterWouldRunInAtAMouth() {
    BridgeSite site = tunnel();
    site.blocks.put(new Position(-1, 66, 0), "minecraft:water");

    var stopped = (Stopped) new StructureSolver(TunnelStructure::read).solve(site.problem(), null);

    assertTrue(stopped.summary().contains("check liquid_kept_out"), stopped.summary());
  }

  @Test
  void stopsAtABuiltBlockInTheTunnel() {
    BridgeSite site = tunnel();
    site.blocks.put(new Position(20, 67, 1), "minecraft:oak_planks");

    assertStops(site, "runs into the minecraft:oak_planks at [20, 67, 1]", "path");
  }

  @Test
  void whatSomebodyBuiltOverTheLiningIsLeftAlone() {
    BridgeSite site = tunnel();
    site.blocks.put(new Position(20, 74, 1), "minecraft:oak_planks");
    site.blocks.put(new Position(20, 91, 1), "minecraft:cobblestone");

    Solved solved = accept(site, solved(site));

    assertTrue(solved.cells().stream().noneMatch(cell -> cell.at().y() > 73));
  }

  @Test
  void aCaveOverTheRoofAtAStationInItIsPassedOver() {
    BridgeSite site = tunnel();
    for (long y = 71; y <= 76; y++) {
      for (long z = -3; z <= 3; z++) {
        site.blocks.put(new Position(20, y, z), "minecraft:air");
      }
    }
    site.blocks.put(new Position(20, 74, 0), "minecraft:brown_mushroom");

    Solution solution = solved(site);

    assertTrue(solution.summary().contains("19: 17, 20: 14, 21 to 40: 17."), solution.summary());
  }

  /// The floor of a cave from two blocks under the top of the lining, which is at 73, to three over
  /// it.
  @Test
  void aCaveJustOverTheRoofIsPassedOver() {
    for (long floor = 71; floor <= 76; floor++) {
      BridgeSite site = tunnel();
      fill(site, floor, floor + 5, "minecraft:air");

      solved(site);
    }
  }

  @Test
  void cavesOverEachOtherArePassedOver() {
    BridgeSite site = tunnel();
    fill(site, 74, 76, "minecraft:air");
    fill(site, 78, 80, "minecraft:air");

    Solution solution = solved(site);

    assertTrue(solution.summary().contains("19: 17, 20 to 27: 10, 28"), solution.summary());
  }

  @Test
  void whatGrowsInACaveIsPassedOver() {
    for (String grown :
        List.of("vine", "cobweb", "pointed_dripstone", "large_amethyst_bud", "sculk_vein")) {
      BridgeSite site = tunnel();
      fill(site, 75, 79, "minecraft:" + grown);

      solved(site);
    }
  }

  @Test
  void whatSomebodyPutInACaveEndsTheCount() {
    BridgeSite site = tunnel();
    fill(site, 75, 79, "minecraft:torch");

    assertStops(site, "Above that is minecraft:torch. Move the line deeper.", "path");
  }

  @Test
  void waterInACaveEndsTheCount() {
    BridgeSite site = tunnel();
    fill(site, 74, 79, "minecraft:air");
    fill(site, 74, 74, "minecraft:water");

    assertStops(site, "Above that is minecraft:water. Move the line deeper.", "path");
  }

  @Test
  void aPitOpenToTheSkyOverOneBlockStops() {
    BridgeSite site = tunnel();
    fill(site, 75, 90, "minecraft:air");

    assertStops(
        site,
        "has 1 block of ground over its lining at station 20, at [20, 74, -3], and needs 2. Above"
            + " that is open sky. Move the line deeper.",
        "path");
  }

  @Test
  void aStopUnderACaveNamesIt() {
    BridgeSite site = tunnel();
    fill(site, 75, 89, "minecraft:air");

    assertStops(site, "Above that is a cave. Move the line deeper.", "path");
  }

  /// Deeper adds nothing under this cave at first, since the top of the lining is in it.
  @Test
  void aStopWithTheTopOfTheLiningInACaveAsksOnlyToMoveIt() {
    BridgeSite site = tunnel();
    fill(site, 71, 86, "minecraft:air");
    fill(site, 88, 89, "minecraft:air");

    assertStops(site, "Above that is a cave. Move the line.", "path");
  }

  @Test
  void theSurfaceOfACrossedRoadCountsOverACave() {
    BridgeSite site = tunnel();
    site.ground = (x, _) -> x >= 20 && x <= 27 ? 79 : 90;
    fill(site, 74, 78, "minecraft:air");
    site.road.put("line", List.of(new Position(23, 80, -20), new Position(23, 80, 20)));
    site.road.put("width", 9L);
    assertStops(site, "has 1 block of ground over its lining at station 20", "path");

    site.bridge.put("crosses", List.of("road"));

    solved(site);
  }

  @Test
  void theSurfaceOfACrossedRoadIsTheLastBlockThatCounts() {
    BridgeSite site = tunnel();
    site.road.put("line", List.of(new Position(30, 74, -20), new Position(30, 74, 20)));
    site.road.put("width", 1L);
    solved(site);

    site.bridge.put("crosses", List.of("road"));

    assertStops(site, "and needs 2. Move the line deeper.", "path");
  }

  /// The end lies four stations past the corner, on a leg that turns back at 124 degrees.
  @Test
  void aTunnelThatEndsJustPastAHairpinSolves() {
    BridgeSite site =
        carrying(
            List.of(new Position(4, 64, 6), new Position(44, 64, 6), new Position(24, 64, 40)));
    site.bridge.put("from", 6L);
    site.bridge.put("to", 44L);

    solved(site);
  }

  /// Fills the columns over the stations 20 to 27, as wide as the lining, between two heights.
  private static void fill(BridgeSite site, long bottom, long top, String block) {
    for (long x = 20; x <= 27; x++) {
      for (long y = bottom; y <= top; y++) {
        for (long z = -4; z <= 4; z++) {
          site.blocks.put(new Position(x, y, z), block);
        }
      }
    }
  }

  @Test
  void aBuiltBlockOverAThinRoofCountsAsCover() {
    BridgeSite site = tunnel();
    site.ground = (x, _) -> x == 30 ? 74 : 90;
    for (long z = -3; z <= 3; z++) {
      site.blocks.put(new Position(30, 75, z), "minecraft:oak_planks");
    }

    solved(site);
  }

  @Test
  void leavesAndPlantsOverAThinRoofAreNoCover() {
    BridgeSite site = tunnel();
    site.ground = (x, _) -> x == 30 ? 74 : 90;
    for (long z = -3; z <= 3; z++) {
      site.blocks.put(new Position(30, 75, z), "minecraft:oak_leaves");
    }

    assertStops(site, "Above that is open sky.", "path");
  }

  @Test
  void theSurfaceOfACrossedRoadCountsAsCoverBeforeItIsBuilt() {
    BridgeSite site = tunnel();
    site.ground = (x, _) -> x == 30 ? 74 : 90;
    site.road.put("line", List.of(new Position(30, 75, -20), new Position(30, 75, 20)));
    site.road.put("width", 1L);
    assertStops(site, "has 1 block of ground over its lining at station 30", "path");

    site.bridge.put("crosses", List.of("road"));

    solved(site);
  }

  @Test
  void aRoadThatTurnsAtTheFarEndGetsOut() {
    BridgeSite site =
        carrying(
            List.of(new Position(4, 64, 12), new Position(40, 64, 12), new Position(40, 64, 44)));
    site.bridge.put("from", 0L);
    site.bridge.put("to", 36L);

    site.build(accept(site, solved(site)));

    assertNothingOnTheRoad(site, 37, 42);
  }

  @Test
  void aRoadThatTurnsAtTheNearEndGetsOut() {
    BridgeSite site =
        carrying(
            List.of(new Position(40, 64, 44), new Position(40, 64, 12), new Position(4, 64, 12)));
    site.bridge.put("from", 32L);
    site.bridge.put("to", 68L);

    site.build(accept(site, solved(site)));

    assertNothingOnTheRoad(site, 26, 31);
  }

  @Test
  void aRoadThatIsStillCurvingAtAnEndGetsOut() {
    BridgeSite site =
        carrying(
            List.of(new Position(4, 64, 40), new Position(34, 64, 40), new Position(34, 64, 4)));
    site.road.put("radius", List.of(14L));
    site.bridge.put("from", 4L);
    site.bridge.put("to", 34L);

    site.build(accept(site, solved(site)));

    assertNothingOnTheRoad(site, 35, 40);
  }

  /// The road leaves along z, so the corner's outer side is wall, though the road came that way.
  @Test
  void theWayOutOfAnEndAtACornerIsTheWayTheRoadGoesOn() {
    BridgeSite site =
        carrying(
            List.of(new Position(4, 64, 12), new Position(40, 64, 12), new Position(40, 64, 44)));
    site.road.put("width", 9L);
    site.bridge.put("from", 0L);
    site.bridge.put("to", 36L);

    site.build(accept(site, solved(site)));

    assertEquals("test:lining", site.block(45, 66, 12));
  }

  @Test
  void aClimbingRoadThatTurnsAtAnEndKeepsTheRoofOverItsOwnColumns() {
    BridgeSite site =
        carrying(
            List.of(new Position(4, 64, 12), new Position(40, 70, 12), new Position(40, 76, 44)));
    site.ground = (_, _) -> 110;
    site.bridge.put("from", 0L);
    site.bridge.put("to", 36L);

    solved(site);
  }

  /// The road turns back five blocks beside itself, where the tunnel's wall stands on its edge.
  @Test
  void aRoadThatComesBackBesideTheTunnelLeavesItsWallStanding() {
    BridgeSite site =
        carrying(
            List.of(
                new Position(4, 64, 0),
                new Position(40, 64, 0),
                new Position(40, 64, 5),
                new Position(4, 64, 5)));
    withoutPortals(site);
    site.bridge.put("from", 0L);
    site.bridge.put("to", 30L);

    site.build(accept(site, solved(site)));

    assertEquals("test:laid", site.block(32, 66, 3));
  }

  /// The stations of a slanted road are rounded, so two of them give its direction only roughly.
  /// The way out is that of the line's leg.
  @Test
  void aSlantedRoadThatGoesOnStraightHasItsMouthAlongTheLine() {
    BridgeSite site = carrying(List.of(new Position(-20, 64, 40), new Position(64, 64, 4)));
    withoutPortals(site);
    site.road.put("width", 1L);
    site.bridge.put("from", 15L);
    site.bridge.put("to", 65L);

    site.build(accept(site, solved(site)));

    assertEquals("minecraft:stone", site.block(-9, 66, 37));
  }

  @Test
  void aBlockPutIntoAFinishedBoreStopsTheNextSolve() {
    BridgeSite site = tunnel();
    site.build(accept(site, solved(site)));
    site.put(new Position(20, 66, 0), new BlockState("minecraft:oak_log", Map.of()));

    var stopped = (Stopped) new StructureSolver(TunnelStructure::read).solve(site.problem(), null);

    assertTrue(stopped.summary().contains("captured minecraft:oak_log"), stopped.summary());
  }

  /// The snapshot holds rock above the site, whose top ends the count over a roof just under it.
  @Test
  void aCountThatTheTopOfTheSiteEndsNamesNoBlock() {
    BridgeSite site = tunnel();
    site.bridge.put("path", List.of(new Position(0, 117, 0), new Position(END, 117, 0)));
    site.ground = (_, _) -> 200;
    site.captured = new Box(new Position(-64, 0, -64), new Position(191, 200, 63));

    assertStops(site, "and needs 2. Move the line deeper.", "path");
  }

  @Test
  void aBuiltTunnelThatFelledATreeSolvesAgainWithoutAChange() {
    BridgeSite site = tunnel();
    for (long y = 66; y <= 78; y++) {
      site.blocks.put(new Position(20, y, 0), "minecraft:oak_log");
    }
    site.blocks.put(new Position(20, 79, 0), "minecraft:oak_leaves");
    Solution first = solved(site);
    assertTrue(first.summary().contains("Trees felled: 1."), first.summary());
    site.build(accept(site, first));
    Map<Position, String> built = site.changes();

    site.build(accept(site, solved(site)));
    assertEquals(built, site.changes());
    site.build(accept(site, solved(site)));
    assertEquals(built, site.changes());
  }

  @Test
  void aLogWithoutLeavesIsBuilt() {
    BridgeSite site = tunnel();
    site.blocks.put(new Position(20, 67, 1), "minecraft:oak_log");

    assertStops(site, "runs into the minecraft:oak_log at [20, 67, 1]", "path");
  }

  @Test
  void takesWhatTheGameMakesAndHardlyAnybodyBuildsWithAsRock() {
    BridgeSite site = tunnel();
    List<String> made =
        List.of(
            "ice",
            "packed_ice",
            "snow_block",
            "moss_block",
            "dripstone_block",
            "amethyst_block",
            "budding_amethyst",
            "calcite",
            "smooth_basalt",
            "sculk",
            "raw_iron_block",
            "raw_copper_block",
            "infested_stone",
            "cobweb",
            "magma_block",
            "red_mushroom_block",
            "mushroom_stem");
    for (int i = 0; i < made.size(); i++) {
      site.blocks.put(new Position(2 * i + 1, 67, 0), "minecraft:" + made.get(i));
      site.blocks.put(new Position(2 * i + 1, 72, 0), "minecraft:" + made.get(i));
    }

    Solved solved = accept(site, solved(site));

    assertEquals(41 * 7 * 5, solved.cells().stream().filter(cell -> cell.part() == null).count());
  }

  @Test
  void aMovedTunnelGivesBackTheIceItCleared() {
    BridgeSite site = tunnel();
    site.blocks.put(new Position(20, 68, 0), "minecraft:packed_ice");
    site.build(accept(site, solved(site)));

    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(END, 64, 20)));
    site.build(accept(site, solved(site)));

    assertEquals("minecraft:packed_ice", site.block(20, 68, 0));
  }

  @Test
  void stopsAtWhatPeopleBuildWithAndNamesTheWayOut() {
    for (String block : List.of("minecraft:terracotta", "minecraft:obsidian")) {
      BridgeSite site = tunnel();
      site.blocks.put(new Position(20, 67, 1), block);

      assertStops(site, "Where it is ground in this assembly, list it in extra_natural", "path");
    }
  }

  @Test
  void aBridgeStillTakesNoIce() {
    BridgeSite site = BridgeSite.straight("std_beam", 16);
    site.blocks.put(new Position(8, 64, 0), "minecraft:packed_ice");

    assertTrue(site.solve() instanceof Stopped);
  }

  @Test
  void aPlantInTheClearSpaceComesBackWhenTheTunnelMoves() {
    BridgeSite site = tunnel();
    site.plants.put(new Position(20, 66, 0), new BlockState("minecraft:brown_mushroom", Map.of()));
    site.build(accept(site, solved(site)));
    assertEquals("minecraft:air", site.block(20, 66, 0));

    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(END, 64, 20)));
    site.build(accept(site, solved(site)));

    assertEquals("minecraft:brown_mushroom", site.block(20, 66, 0));
  }

  @Test
  void anEndOnASlantedLegSolves() {
    BridgeSite far = carrying(List.of(new Position(0, 64, 0), new Position(60, 64, 30)));
    far.bridge.put("to", 40L);
    solved(far);

    BridgeSite near = carrying(List.of(new Position(0, 64, 0), new Position(40, 64, 40)));
    near.bridge.put("from", 11L);
    solved(near);

    BridgeSite both = carrying(List.of(new Position(0, 64, 0), new Position(60, 64, -23)));
    both.bridge.put("from", 9L);
    both.bridge.put("to", 47L);
    solved(both);
  }

  @Test
  void anEndInACurveSolves() {
    List<Position> line =
        List.of(new Position(0, 64, 0), new Position(30, 64, 0), new Position(30, 64, 40));
    BridgeSite far = carrying(line);
    far.road.put("radius", List.of(14L));
    far.bridge.put("to", 33L);
    solved(far);

    BridgeSite near = carrying(line);
    near.road.put("radius", List.of(14L));
    near.bridge.put("from", 27L);
    solved(near);
  }

  /// The deck of a climbing road reaches a block up into the clear space at its edges.
  @Test
  void anEndOnAClimbingSlantSolves() {
    BridgeSite site = carrying(List.of(new Position(0, 50, 0), new Position(51, 57, 7)));
    site.bridge.put("from", 10L);
    site.bridge.put("to", 45L);

    var open = TunnelCoverTest.kept(TunnelCoverTest.formation(solved(site)));

    assertTrue(open.contains(new Position(25, 57, 3)));
    assertTrue(!open.contains(new Position(25, 53, 3)));
    assertTrue(!open.contains(new Position(39, 56, 7)));
  }

  /// The clear space at this mouth is a stair, some of whose blocks lie behind the end.
  @Test
  void aMouthThatIsAStairSolves() {
    BridgeSite site = carrying(List.of(new Position(0, 50, 0), new Position(29, 50, -13)));
    site.bridge.put("from", 4L);
    site.bridge.put("to", 36L);

    solved(site);
  }

  /// At a slanted end the road's deck reaches a column past the width of the clear space, where the
  /// lining would otherwise stand on the road.
  @Test
  void theClearSpaceStandsOverEveryBlockOfTheCarriedDeck() {
    BridgeSite site = carrying(List.of(new Position(0, 50, 0), new Position(37, 50, -24)));
    site.road.put("width", 7L);
    site.bridge.put("from", 19L);
    site.bridge.put("to", 51L);

    site.build(accept(site, solved(site)));

    for (long y = 51; y <= 57; y++) {
      assertEquals("minecraft:air", site.block(31, y, -21), "on the road at " + y);
    }
  }

  @Test
  void aLineThatPassesOverItselfSolves() {
    BridgeSite site = overItself(77);
    site.ground = (_, _) -> 110;

    solved(site);
  }

  @Test
  void twoPassesWithNoRoomBetweenThemStop() {
    BridgeSite site = overItself(68);
    site.ground = (_, _) -> 110;

    var stopped = (Stopped) new StructureSolver(TunnelStructure::read).solve(site.problem(), null);

    assertTrue(stopped.summary().contains("lining_continuous"), stopped.summary());
  }

  @Test
  void theDeclaredBoxHoldsASectionThatReachesFarPastTheLayers() {
    BridgeSite site = tunnel();
    site.bridge.put("section", "broad");

    solved(site);
  }

  /// A tunnel that carries a road of a line, 5 wide as its deck is.
  private static BridgeSite carrying(List<Position> line) {
    BridgeSite site = tunnel();
    site.road.put("line", line);
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.remove("clear_width");
    site.bridge.put("carries", "road");
    return site;
  }

  /// Gives the tunnel ends that show where its own walls stop, with no headwall over them.
  private static void withoutPortals(BridgeSite site) {
    site.types +=
        """

        tunnel_type open_ends {
          clear_height = 7
          portal_form = flush
          lining = [ { part = lining }, { part = lining where = roof } ]
        }
        """;
    site.bridge.put("type", "open_ends");
  }

  /// Past an end nothing of the tunnel stands over the deck of the road: every block over the deck
  /// of the stations from `from` to `to`, as high as the clear space, is rock or cleared.
  private static void assertNothingOnTheRoad(BridgeSite site, int from, int to) {
    StructureLine line = StructureLine.read(site.problem());
    for (Position deck : CarriedDeck.surface(line.stations(), line.line().cells(5), from, to)) {
      for (long y = deck.y() + 1; y <= deck.y() + 7; y++) {
        String block = site.block(deck.x(), y, deck.z());
        assertTrue(
            block.equals("minecraft:stone") || block.equals("minecraft:air"),
            block + " at " + deck.x() + " " + y + " " + deck.z());
      }
    }
  }

  /// A path that loops back over its own first leg, its last leg at a height.
  private static BridgeSite overItself(long height) {
    BridgeSite site = tunnel();
    site.bridge.put(
        "path",
        List.of(
            new Position(0, 64, 0),
            new Position(90, 64, 0),
            new Position(90, 64, 40),
            new Position(10, height, 40),
            new Position(10, height, -20)));
    return site;
  }

  @Test
  void aCaveIsLinedThroughUpToTheVoidThatTheTypeAllows() {
    BridgeSite site = tunnel();
    site.types += shortVoids();
    site.bridge.put("type", "four_voids");
    cave(site, 10, 13);

    solved(site);

    cave(site, 10, 14);
    assertStops(
        site,
        "runs through a void for 5 stations, from station 10 to 14, and max_void of four_voids is"
            + " 4.",
        "path");
  }

  @Test
  void aCaveFullOfWaterIsAVoidToo() {
    BridgeSite site = tunnel();
    site.types += shortVoids();
    site.bridge.put("type", "four_voids");
    LongStream.rangeClosed(10, 14)
        .forEach(x -> site.blocks.put(new Position(x, 66, 0), "minecraft:water"));

    assertStops(site, "runs through a void for 5 stations, from station 10 to 14", "path");
  }

  @Test
  void aTypeWithoutMaxVoidAllowsThirtyTwoStations() {
    BridgeSite site = tunnel();
    cave(site, 1, 32);

    solved(site);

    cave(site, 1, 33);
    assertStops(site, "void for 33 stations", "path");
  }

  /// A cave one block in the clear space at each station of a run.
  private static void cave(BridgeSite site, long from, long to) {
    LongStream.rangeClosed(from, to)
        .forEach(x -> site.blocks.put(new Position(x, 66, 0), "minecraft:air"));
  }

  private static String shortVoids() {
    return """

    tunnel_type four_voids {
      clear_height = 7
      max_void = 4
      lining = [ { part = lining }, { part = lining where = roof } ]
    }
    """;
  }

  private static Solution solved(BridgeSite site) {
    return switch (new StructureSolver(TunnelStructure::read).solve(site.problem(), null)) {
      case Solution solution -> solution;
      case Stopped stopped -> throw new AssertionError(stopped.summary());
      default -> throw new AssertionError("neither solved nor stopped");
    };
  }

  private static void assertStops(BridgeSite site, String words, String member) {
    var stopped = (Stopped) new StructureSolver(TunnelStructure::read).solve(site.problem(), null);
    assertTrue(stopped.summary().contains(words), stopped.summary());
    assertEquals(
        member,
        stopped.stops().getFirst().subject().orElseThrow().member().text(),
        stopped.summary());
  }

  /// Takes a solve as an editor does: its solved files and its store are the tunnel's from now on.
  private static Solved accept(BridgeSite site, Solution solution) {
    ByteBuffer formation = solution.others().getFirst().data();
    Solved solved;
    try {
      solved =
          Solved.read(
              solution.data(),
              StructureRoles.ALL,
              Tunnel.inputs(site.problem().element()),
              formation);
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
    site.files.put("solved", solution.data());
    site.files.put("formation", formation);
    for (var store : solution.storeFiles()) {
      site.stores.put(store.name().filename(), store.data());
    }
    return solved;
  }
}
