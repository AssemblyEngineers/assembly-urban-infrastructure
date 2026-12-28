package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.CulvertSite.AIR;
import static urban_infrastructure.authoring.CulvertSite.DIRT;
import static urban_infrastructure.authoring.CulvertSite.STONE;
import static urban_infrastructure.authoring.CulvertSite.WATER;

import earthworks.authoring.Formation;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;

/// What a culvert builds in a channel, what stops it and what its check rows catch.
final class CulvertSolveTest {
  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  private static void assertStops(CulvertSite site, String... said) {
    Stopped stopped = site.stopped();
    for (String words : said) {
      assertTrue(stopped.summary().contains(words), stopped.summary());
    }
  }

  private static Solved built(CulvertSite site) {
    Solved solved = site.accept(site.solved());
    site.build(solved);
    return solved;
  }

  @Test
  void aCulvertInAChannelHasItsFloorOnTheBedAndAClearBarrel() {
    var site = CulvertSite.straight();

    built(site);

    for (long x = 0; x <= 10; x++) {
      assertEquals("minecraft:polished_andesite", site.now(at(x, 61, 0)).block(), "floor at " + x);
      assertEquals(WATER, site.now(at(x, 62, 0)));
      assertEquals(WATER, site.now(at(x, 63, 0)));
      assertEquals(AIR, site.now(at(x, 64, 0)));
      assertEquals("minecraft:stone_bricks", site.now(at(x, 65, 0)).block(), "roof at " + x);
      assertEquals("minecraft:stone_bricks", site.now(at(x, 63, 2)).block(), "wall at " + x);
    }
  }

  @Test
  void aDamAcrossTheChannelIsOpenedAndItsWaterStaysWhereItWas() {
    var site = CulvertSite.straight();
    site.dam(3, 7, -1, 1, 61, 66);

    built(site);

    assertEquals(AIR, site.now(at(5, 64, 0)));
    assertFalse(site.now(at(5, 62, 0)).equals(DIRT));
    assertEquals(WATER, site.now(at(2, 62, 0)), "the water before the dam is untouched");
  }

  @Test
  void aSecondSolveIsTheFirstByteForByte() {
    var site = CulvertSite.straight();
    site.dam(3, 7, -1, 1, 61, 66);

    Solution first = site.solved();
    Solution again = site.solved();

    assertEquals(first.data(), again.data());
    assertEquals(first.others().getFirst().data(), again.others().getFirst().data());
  }

  @Test
  void aBuiltCulvertKeepsItsGroundClaimsAndSettlesAfterOneMoreSolve() {
    var site = CulvertSite.straight();
    site.dam(3, 7, -1, 1, 61, 66);
    Solution first = site.solved();
    site.build(site.accept(first));

    Solution second = site.solved();
    site.build(site.accept(second));
    Solution third = site.solved();

    assertEquals(first.others().getFirst().data(), second.others().getFirst().data());
    assertEquals(second.data(), third.data());
    assertEquals(second.others().getFirst().data(), third.others().getFirst().data());
  }

  @Test
  void aNamedWaterBodyThatIsNotDugYetGivesTheBarrelItsSize() {
    var site = new CulvertSite();
    site.path(at(0, 63, 0), at(10, 63, 0));
    site.body(at(-20, 63, 0), at(40, 63, 0), 5, 63, 3);

    Solution solution = site.solved();

    assertTrue(
        solution.summary().contains("5 wide and 4 high with its floor at Y 60"),
        solution.summary());
  }

  @Test
  void aBedThatFallsLeadsTheFloorDownABlockAtATime() {
    var site = new CulvertSite();
    site.path(at(0, 63, 0), at(10, 63, 0));
    site.channel(-20, 4, -1, 1, 61, 63);
    site.channel(5, 40, -1, 1, 60, 62);

    Solution solution = site.solved();

    assertTrue(solution.summary().contains("floor at Y 61 falling to Y 60"), solution.summary());
  }

  /// A channel 5 wide turns a corner while its bed falls twice, so that columns two steps apart
  /// meet inside the bend. No cell of the barrel may have the rock of the bed beside it.
  @Test
  void theFaceOfAStepInsideABendIsLined() {
    int apart = 0;
    for (long first = 8; first <= 12; first++) {
      for (long second = first + 1; second <= first + 4; second++) {
        CulvertSite site = turning(first, second);
        if (!(site.solve() instanceof Solution solution)) {
          continue;
        }
        Solved solved = site.accept(solution);
        site.build(solved);
        Map<Position, Long> floors = floors(site, solved);
        for (var floor : floors.entrySet()) {
          Position column = floor.getKey();
          for (Position beside : beside(column)) {
            apart += floors.getOrDefault(beside, floor.getValue()) - floor.getValue() == 2 ? 1 : 0;
          }
          for (long y = floor.getValue() + 1; !isLining(site, at(column.x(), y, column.z())); y++) {
            for (Position next : beside(at(column.x(), y, column.z()))) {
              assertFalse(
                  site.now(next).equals(STONE),
                  "steps at " + first + " and " + second + " leave rock at " + next);
            }
          }
        }
      }
    }
    assertTrue(apart > 0, "no bend has two neighboring floors two steps apart");
  }

  private static CulvertSite turning(long first, long second) {
    var site = new CulvertSite();
    site.path(at(0, 63, 0), at(12, 63, 0), at(12, 63, 16));
    for (long x = -20; x <= 14; x++) {
      for (long z = -2; z <= 30; z++) {
        if (z <= 2 || x >= 10) {
          // How far along the path the nearest station is: 12 blocks of x, then those of z.
          long along = x > 12 - z ? 12 + Math.max(z, 0) : Math.min(x, 12);
          long bed = along < first ? 61 : along < second ? 60 : 59;
          site.water.put(at(x, 0, z), new CulvertSite.Water(bed, bed + 2));
        }
      }
    }
    return site;
  }

  /// The y of the invert of each column of the barrel, by its x and z at y 0.
  private static Map<Position, Long> floors(CulvertSite site, Solved solved) {
    var floors = new HashMap<Position, Long>();
    for (Position cell : CulvertSite.planned(solved).keySet()) {
      Position over = at(cell.x(), cell.y() + 1, cell.z());
      if (site.now(cell).block().equals("minecraft:polished_andesite") && !isLining(site, over)) {
        floors.put(at(cell.x(), 0, cell.z()), cell.y());
      }
    }
    return floors;
  }

  private static boolean isLining(CulvertSite site, Position cell) {
    String block = site.now(cell).block();
    return block.equals("minecraft:polished_andesite") || block.equals("minecraft:stone_bricks");
  }

  private static List<Position> beside(Position cell) {
    return List.of(
        at(cell.x() - 1, cell.y(), cell.z()),
        at(cell.x() + 1, cell.y(), cell.z()),
        at(cell.x(), cell.y(), cell.z() - 1),
        at(cell.x(), cell.y(), cell.z() + 1));
  }

  @Test
  void theLiningSealsUpToTheWaterAndNoHigher() {
    Solution solution = CulvertSite.straight().solved();

    var sealed = new HashSet<Position>();
    for (var claim : Formation.decode(solution.others().getFirst().data()).claims()) {
      for (long y = claim.fromY(); claim.sealing() && y <= claim.toY(); y++) {
        sealed.add(at(claim.x(), y, claim.z()));
      }
    }

    assertTrue(sealed.contains(at(5, 61, 0)), "the invert seals");
    assertTrue(sealed.contains(at(5, 63, -2)), "a wall seals at the water's level");
    assertTrue(sealed.contains(at(5, 63, 2)), "the other wall seals at the water's level");
    assertTrue(sealed.stream().allMatch(cell -> cell.y() <= 63), "nothing seals over the water");
  }

  @Test
  void theRoadOverAnEmbankmentWithRoomForTheRoofSolves() {
    var site = CulvertSite.straight();
    site.path(at(0, 63, 0), at(16, 63, 0));
    site.road(at(8, 68, -20), at(8, 68, 20), 5, true);

    site.solved();
  }

  @Test
  void whatAnotherElementBuiltOverTheChannelIsReadAsItStoodBefore() {
    var site = CulvertSite.straight();
    Map<Position, BlockState> embankment = new LinkedHashMap<>();
    for (long x = 3; x <= 7; x++) {
      for (long z = -1; z <= 1; z++) {
        embankment.put(at(x, 66, z), DIRT);
      }
    }
    embankment.forEach((cell, block) -> {
      site.blocks.put(cell, block);
      site.builders.put(cell, new Builder(new Name("street"), false));
      site.first.put(cell, AIR);
    });

    site.solved();
  }

  @Test
  void aCulvertOnACarriedLineStops() {
    var site = CulvertSite.straight();
    site.road(at(5, 68, -20), at(5, 68, 20), 5, false);
    site.culvert.put("carries", "street");

    assertStops(site, "A culvert lies along the water on a path of its own, so leave carries out");
  }

  @Test
  void aCulvertWithoutAPathStops() {
    var site = CulvertSite.straight();
    site.culvert.remove("path");

    assertStops(site, "has no path");
  }

  @Test
  void aTypeThatIsNotACulvertTypeStops() {
    var site = CulvertSite.straight();
    site.culvert.put("type", "std_lock");

    assertStops(site, "std_lock, named as a type, is not a culvert_type");
  }

  @Test
  void aSizeOutOfRangeStops() {
    var site = CulvertSite.straight();
    site.culvert.put("clear_width", 65L);

    assertStops(site, "The clear_width of pipe is 65, and it is from 1 to 64");
  }

  @Test
  void aKitWithoutTheSectionStops() {
    var site = CulvertSite.straight();
    site.section = "lock";

    assertStops(site, "The kit test has no section culvert");
  }

  @Test
  void aSectionWithoutAnInvertStops() {
    var site = CulvertSite.straight();
    site.kit.remove("invert");

    assertStops(site, "draws no block of the role invert");
  }

  @Test
  void aBlockThatLetsWaterByStops() {
    var site = CulvertSite.straight();
    site.kit.put("wall", "minecraft:stone_brick_slab");

    assertStops(site, "cannot hold water: minecraft:stone_brick_slab");
  }

  @Test
  void aLakeAsTheChannelStops() {
    var site = CulvertSite.straight();
    site.body(at(-20, 63, 0), at(40, 63, 0), 3, 63, 2);
    site.others.get("stream").put("shape", 2);
    site.others
        .get("stream")
        .put("points", List.of(at(-20, 0, -2), at(40, 0, -2), at(40, 0, 2), at(-20, 0, 2)));

    assertStops(site, "is a lake");
  }

  @Test
  void anEndOutsideTheNamedChannelStops() {
    var site = CulvertSite.straight();
    site.body(at(-20, 63, 0), at(8, 63, 0), 3, 63, 2);

    assertStops(site, "ends at X 10, Z 0, where stream has no water");
  }

  @Test
  void anEndWithoutWaterStops() {
    var site = new CulvertSite();
    site.path(at(0, 63, 0), at(10, 63, 0));
    site.channel(-20, 5, -1, 1, 61, 63);

    assertStops(site, "There is no water across the path of pipe at its end at X 10, Z 0");
  }

  @Test
  void waterWithNoBanksStops() {
    var site = new CulvertSite();
    site.path(at(0, 63, 0), at(10, 63, 0));
    site.channel(-20, 40, -40, 40, 61, 63);

    assertStops(site, "A culvert serves a channel");
  }

  @Test
  void aWidthNarrowerThanTheChannelStops() {
    var site = CulvertSite.straight();
    site.culvert.put("clear_width", 2L);

    assertStops(site, "The clear_width of pipe is 2 and its channel is 3 wide. Write 3 or more");
  }

  @Test
  void aWidthTooNarrowForAChannelBesideThePathStops() {
    var site = new CulvertSite();
    site.path(at(0, 63, 0), at(10, 63, 0));
    site.channel(-20, 40, 0, 2, 61, 63);
    site.culvert.put("clear_width", 3L);

    assertStops(site, "runs beside the middle of the path, so the barrel needs 4");
  }

  @Test
  void aChannelTooWideForACulvertStops() {
    var site = new CulvertSite();
    site.path(at(0, 63, 0), at(10, 63, 0));
    site.body(at(-20, 63, 0), at(40, 63, 0), 65, 63, 2);

    assertStops(site, "needs a barrel 65 wide, and a culvert is at most 64");
  }

  @Test
  void aHeightWithoutAirOverTheWaterStops() {
    var site = CulvertSite.straight();
    site.culvert.put("clear_height", 2L);

    assertStops(site, "Its water is 2 deep", "so it needs 3 or more");
  }

  @Test
  void waterTooDeepForACulvertStops() {
    var site = new CulvertSite();
    site.path(at(0, 63, 0), at(10, 63, 0));
    site.channel(-20, 40, -1, 1, 31, 63);

    assertStops(site, "is 32 deep, and a barrel is at most 32 high");
  }

  @Test
  void aBedThatDropsTwoBlocksAtOnceStops() {
    var site = new CulvertSite();
    site.path(at(0, 63, 0), at(10, 63, 0));
    site.channel(-20, 4, -1, 1, 61, 63);
    site.channel(5, 40, -1, 1, 59, 61);

    assertStops(site, "changes by 2 blocks in one step at X 5, Z 0");
  }

  @Test
  void aBedThatRisesAlongTheFlowStops() {
    var site = new CulvertSite();
    site.path(at(0, 63, 0), at(10, 63, 0));
    site.channel(-20, 2, -1, 1, 61, 63);
    site.channel(3, 5, -1, 1, 62, 63);
    site.channel(6, 40, -1, 1, 60, 62);

    assertStops(site, "rises along the flow at X 3, Z 0");
  }

  @Test
  void aPathThatTurnsTooSharplyStops() {
    var site = new CulvertSite();
    site.path(at(0, 63, 0), at(10, 63, 0), at(10, 63, 3));
    site.channel(-20, 11, -1, 1, 61, 63);
    site.channel(9, 11, -1, 30, 61, 63);
    site.culvert.put("clear_width", 9L);

    assertStops(site, "bends too sharply for a barrel 9 wide");
  }

  @Test
  void aRoadTooLowForTheRoofStopsAndSaysHowMuch() {
    var site = CulvertSite.straight();
    site.path(at(0, 63, 0), at(16, 63, 0));
    site.road(at(8, 66, -20), at(8, 66, 20), 5, true);

    assertStops(site, "The road over pipe is too low", "which is 1 more");
  }

  @Test
  void aBarrelThatComesIntoADeckStops() {
    var site = CulvertSite.straight();
    site.path(at(0, 63, 0), at(16, 63, 0));
    site.road(at(8, 64, -20), at(8, 64, 20), 5, false);

    assertStops(site, "comes into the deck of street");
  }

  @Test
  void headwallsThatCannotBeLaidStop() {
    var site = CulvertSite.straight();
    site.relaid = _ -> null;

    assertStops(site, "The headwalls of pipe cannot be laid");
  }

  /// Changes what is lowered where it holds the floor of the middle of the barrel, which the layout
  /// of a headwall does not.
  private static CulvertSite tampered(Map<Position, BlockState> changes) {
    var site = CulvertSite.straight();
    site.relaid =
        lowering -> {
          var lowered = (Lowered) lowering;
          if (!lowered.cells().containsKey(at(5, 61, 0))) {
            return lowered;
          }
          var cells = new LinkedHashMap<>(lowered.cells());
          changes.forEach((cell, block) -> {
            if (block == null) {
              cells.remove(cell);
            } else {
              // Only a cell with a part is written, so a tampered one takes the floor's.
              cells.put(cell, new LoweredCell(block, lowered.cells().get(at(5, 61, 0)).part()));
            }
          });
          return new Lowered(cells, lowered.slots());
        };
    return site;
  }

  /// As [#tampered], with earth over the channel where the changes are made, so that they take no
  /// water that was there.
  private static CulvertSite tamperedDam(Map<Position, BlockState> changes) {
    var site = tampered(changes);
    site.dam(3, 7, -1, 1, 60, 66);
    return site;
  }

  @Test
  void theRowCatchesAShutBarrel() {
    var changes = new LinkedHashMap<Position, BlockState>();
    for (long y : List.of(62L, 63L, 64L)) {
      for (long z = -1; z <= 1; z++) {
        changes.put(at(5, y, z), STONE);
      }
    }

    assertStops(tamperedDam(changes), "open from one end to the other");
  }

  @Test
  void theRowCatchesAMissingFloor() {
    var changes = new LinkedHashMap<Position, BlockState>();
    changes.put(at(4, 61, 0), AIR);

    assertStops(tampered(changes), "does not step up along the flow");
  }

  @Test
  void theRowCatchesABarrelThatIsDryPartWay() {
    var changes = new LinkedHashMap<Position, BlockState>();
    for (long y : List.of(62L, 63L)) {
      for (long z = -1; z <= 1; z++) {
        changes.put(at(5, y, z), STONE);
      }
    }

    assertStops(tamperedDam(changes), "Also failed: water_runs.");
  }

  @Test
  void theRowCatchesAHoleInTheWall() {
    var changes = new LinkedHashMap<Position, BlockState>();
    changes.put(at(5, 62, 2), null);

    assertStops(tampered(changes), "touches only the lining");
  }
}
