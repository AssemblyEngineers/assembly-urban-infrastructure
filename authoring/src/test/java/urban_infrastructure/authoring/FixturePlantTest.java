package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.FixtureWaterTest.settle;
import static urban_infrastructure.authoring.FixtureWaterTest.waterlog;
import static urban_infrastructure.authoring.FixtureWaterTest.written;

import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;

/// Parts that stand where plants grew, dry and with water come to them.
final class FixturePlantTest {
  private static final BlockState WATER = new BlockState("minecraft:water", Map.of("level", "0"));

  private static final BlockState GRASS = new BlockState("minecraft:grass", Map.of());

  private static BlockState tall(String half) {
    return new BlockState("minecraft:tall_grass", Map.of("half", half));
  }

  private static List<Position> line(long z) {
    return List.of(new Position(0, 40, z), new Position(12L, 40, z));
  }

  /// Bollards at stations 0, 6 and 12, each in a cell that held grass, built.
  private static FixtureSite meadow() {
    FixtureSite site = FixtureSite.path(12);
    site.lamps.put("every", 6L);
    for (long x = 0; x <= 12; x += 6) {
      site.put(new Position(x, 41, 0), GRASS);
    }
    settle(site);
    return site;
  }

  /// Water one deep round the line, in every cell that is empty or a plant, and in every block that
  /// takes it.
  private static void flood(FixtureSite site) {
    for (long x = -3; x <= 15; x++) {
      for (long z = -3; z <= 3; z++) {
        var at = new Position(x, 41, z);
        BlockState now = site.state(at);
        if (now.block().equals("minecraft:air") || now.block().equals("minecraft:grass")) {
          site.put(at, WATER);
        } else if (now.properties().containsKey("waterlogged")) {
          waterlog(site, at, true);
        }
      }
    }
  }

  private static void assertStations(Solved solved, long z, String block) {
    for (long x = 0; x <= 12; x += 6) {
      var at = new Position(x, 41, z);
      assertEquals(block, written(solved, at), at.toString());
    }
  }

  @Test
  void givesAPlantBackWhileItsCellIsDry() {
    FixtureSite site = meadow();
    site.lamps.put("path", line(10));

    assertStations(settle(site), 0, "grass");
  }

  @Test
  void givesBackWaterWhereItHasComeToAPlantsCell() {
    FixtureSite site = meadow();
    flood(site);
    settle(site);
    site.lamps.put("path", line(10));

    assertStations(settle(site), 0, "water");
  }

  @Test
  void solvesWhenSomeOfTheWetPostsInAMeadowGo() {
    FixtureSite site = FixtureSite.path(12);
    site.lamps.put("every", 1L);
    for (long x = 0; x <= 12; x++) {
      site.put(new Position(x, 41, 0), GRASS);
    }
    settle(site);
    flood(site);
    settle(site);
    site.lamps.put("every", 2L);

    Solved fewer = settle(site);

    assertEquals("water", written(fewer, new Position(5, 41, 0)));
    assertEquals("oak_fence wet", written(fewer, new Position(6, 41, 0)));
  }

  @Test
  void keepsAPostInAPlantsCellThatIsWaterloggedByHand() {
    FixtureSite site = meadow();
    var post = new Position(6, 41, 0);
    waterlog(site, post, true);

    assertEquals("oak_fence wet", written(settle(site), post));
  }

  @Test
  void givesThePlantBackOnceTheCellIsDryAgain() {
    FixtureSite site = meadow();
    var post = new Position(6, 41, 0);
    waterlog(site, post, true);
    settle(site);
    waterlog(site, post, false);
    settle(site);
    site.lamps.put("path", line(10));

    assertEquals("grass", written(settle(site), post));
  }

  @Test
  void givesBackNeitherHalfOfATallPlantThatWaterHasReached() {
    FixtureSite site = FixtureSite.path(12);
    site.lamps.put("every", 6L);
    var lower = new Position(6, 41, 0);
    var upper = new Position(6, 42, 0);
    site.put(lower, tall("lower"));
    site.put(upper, tall("upper"));
    settle(site);
    flood(site);
    settle(site);
    site.lamps.put("path", line(10));

    Solved moved = settle(site);

    assertEquals("water", written(moved, lower));
    assertEquals("minecraft:air", site.block(upper));
  }

  /// Water beside the posts and between them, in every cell that is empty or a plant. No block of
  /// theirs holds it.
  private static void floodBeside(FixtureSite site) {
    for (long x = -3; x <= 15; x++) {
      for (long z = -1; z <= 1; z++) {
        var at = new Position(x, 41, z);
        if (site.block(at).equals("minecraft:air") || site.block(at).equals("minecraft:grass")) {
          site.put(at, WATER);
        }
      }
    }
  }

  @Test
  void putsNoPlantWhereWaterBesideAPostWouldFillItsCell() {
    FixtureSite site = meadow();
    floodBeside(site);
    settle(site);
    site.lamps.put("path", line(10));

    assertStations(settle(site), 0, "water");
  }

  @Test
  void putsNoHalfPlantOverACellThatTheWaterBesideWouldFill() {
    FixtureSite site = FixtureSite.path(12);
    site.lamps.put("every", 6L);
    var lower = new Position(6, 41, 0);
    var upper = new Position(6, 42, 0);
    site.put(lower, tall("lower"));
    site.put(upper, tall("upper"));
    settle(site);
    floodBeside(site);
    settle(site);
    site.lamps.put("path", line(10));

    Solved moved = settle(site);

    assertEquals("water", written(moved, lower));
    assertEquals("minecraft:air", site.block(upper));
  }

  @Test
  void putsBackAPostInAPlantsCellEachTimeItIsBrokenInWater() {
    for (BlockState plant : List.of(GRASS, tall("lower"))) {
      FixtureSite site = FixtureSite.path(12);
      site.lamps.put("every", 6L);
      var post = new Position(6, 41, 0);
      site.put(post, plant);
      if (!plant.equals(GRASS)) {
        site.put(new Position(6, 42, 0), tall("upper"));
      }
      settle(site);
      site.put(post, WATER);
      settle(site);

      site.put(post, WATER);

      assertEquals("oak_fence wet", written(settle(site), post), plant.block());
    }
  }

  @Test
  void stopsAtAPostInAPlantsCellThatIsBrokenWhileItIsDry() {
    FixtureSite site = meadow();
    site.put(new Position(6, 41, 0), new BlockState("minecraft:air", Map.of()));

    String reason = site.stopped().summary();

    assertTrue(reason.contains("changed since"), reason);
    site.put(new Position(6, 41, 0), GRASS);
    assertEquals("oak_fence", written(settle(site), new Position(6, 41, 0)));
  }

  @Test
  void clearsAllOfAHighPartThatGivesWayToALowOneOverAPlant() {
    FixtureSite site = FixtureSite.path(12);
    site.lamps.put("path", List.of(new Position(0, 39, 0), new Position(12L, 39, 0)));
    site.lamps.put("every", 6L);
    site.lamps.put("part", "mast");
    site.put(new Position(6, 41, 0), new BlockState("minecraft:poppy", Map.of()));
    settle(site);
    site.lamps.put("part", "bollard");

    settle(site);

    for (long y = 41; y <= 47; y++) {
      assertEquals("minecraft:air", site.block(new Position(6, y, 0)), "height " + y);
    }
  }

  @Test
  void clearsAllOfAHighPartThatGivesWayToALowOneInATallPlant() {
    for (long height : new long[] {40, 39}) {
      FixtureSite site = FixtureSite.path(12);
      site.lamps.put("path", List.of(new Position(0, height, 0), new Position(12L, height, 0)));
      site.lamps.put("every", 6L);
      site.lamps.put("part", "mast");
      site.put(new Position(6, 41, 0), tall("lower"));
      site.put(new Position(6, 42, 0), tall("upper"));
      settle(site);
      site.lamps.put("part", "bollard");

      settle(site);

      for (long y = height + 2; y <= 47; y++) {
        assertEquals("minecraft:air", site.block(new Position(6, y, 0)), height + " " + y);
      }
    }
  }

  /// A post in the middle of a line, standing in a plant.
  private static FixtureSite inPlant(String part, BlockState plant) {
    FixtureSite site = FixtureSite.path(12);
    site.lamps.put("every", 6L);
    site.lamps.put("part", part);
    site.put(new Position(6, 41, 0), plant);
    if (plant.equals(tall("lower"))) {
      site.put(new Position(6, 42, 0), tall("upper"));
    }
    return site;
  }

  private static List<Position> atHeight(long y) {
    return List.of(new Position(0, y, 0), new Position(12L, y, 0));
  }

  @Test
  void givesBothHalvesOfATallPlantBackWhenItsPostGoes() {
    FixtureSite site = inPlant("bollard", tall("lower"));
    settle(site);
    site.lamps.put("path", line(10));

    settle(site);

    assertEquals("minecraft:tall_grass", site.block(new Position(6, 41, 0)));
    assertEquals("minecraft:tall_grass", site.block(new Position(6, 42, 0)));
  }

  @Test
  void putsBackAHighPartBrokenInATallPlantUnderWater() {
    FixtureSite site = inPlant("mast", tall("lower"));
    settle(site);
    site.put(new Position(6, 41, 0), WATER);
    site.put(new Position(6, 42, 0), WATER);
    settle(site);
    site.put(new Position(6, 41, 0), WATER);
    site.put(new Position(6, 42, 0), WATER);

    Solved solved = settle(site);

    assertEquals("oak_fence wet", written(solved, new Position(6, 42, 0)));
  }

  @Test
  void leavesTheWaterOfAWettedPostThatASunkOneReplacesInAPlantsCell() {
    FixtureSite site = inPlant("mast", GRASS);
    settle(site);
    waterlog(site, new Position(6, 41, 0), true);
    settle(site);
    site.lamps.put("part", "bollard");
    site.lamps.put("path", atHeight(39));

    Solved sunk = settle(site);

    assertEquals("water", written(sunk, new Position(6, 41, 0)));
  }

  @Test
  void putsNoPlantOverAPostThatTakesTheGroundUnderIt() {
    FixtureSite site = inPlant("mast", GRASS);
    var post = new Position(6, 41, 0);
    settle(site);
    site.lamps.put("part", "bollard");
    site.lamps.put("path", atHeight(39));

    settle(site);
    assertEquals("minecraft:air", site.block(post));

    site.lamps.put("path", line(10));
    settle(site);
    assertEquals("minecraft:grass", site.block(post));
  }

  @Test
  void leavesACellThatWaterTookFromAPlantAloneOnceItsPostIsGone() {
    FixtureSite site = inPlant("bollard", GRASS);
    settle(site);
    site.put(new Position(6, 41, 0), WATER);
    site.lamps.put("path", line(10));
    settle(site);
    site.put(new Position(6, 41, 0), new BlockState("minecraft:air", Map.of()));

    settle(site);

    assertEquals("minecraft:air", site.block(new Position(6, 41, 0)));
  }
}
