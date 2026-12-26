package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/// What somebody built under the ground below a bridge: it is not in the bridge's way unless a
/// support, a footing or an abutment stands in its column.
///
/// The site is flat stone to height 40 under a deck at 64, on a line of 40 stations toward +x.
final class BridgeBuriedTest {
  private static final String CELLAR = "minecraft:cobblestone";

  /// A bridge with one pier in the middle, which may not move.
  private static final String ONE_PIER =
      """
      bridge_type one_pier {
        supports = [{ part = pier at = 1/2 within = 0 footing = footing }]
      }
      """;

  /// Types whose supports, caps and ribs reach columns that the look under the deck does not.
  private static final String REACHING =
      """
      bridge_type beside {
        supports = [
          { part = pier at = 1/2 within = 0 side = both across = 5 wide = 2 rise = 2 bearing = ground footing = footing }
        ]
      }
      bridge_type ringed {
        supports = [
          { part = pier at = 1/2 within = 0 side = both across = 5 wide = 2 rise = 2 footing = footing footing_out = 2 }
        ]
      }
      bridge_type stub {
        supports = [{ part = pier at = 1/2 within = 0 rise = -7 bearing = ground footing = footing }]
      }
      bridge_type soiled {
        supports = [{ part = pier at = 1/2 within = 0 bearing = ground footing = footing }]
      }
      bridge_type capped {
        supports = [{ part = leg at = 1/2 within = 0 side = both cap = cap cap_deep = 2 footing = footing }]
      }
      bridge_type ribbed {
        guides = [{ name = rib over = span up = -12 up_middle = -2 deep = 3 part = rib }]
        supports = [{ part = pier every = 14 long = 3 footing = footing }]
      }
      bridge_type beside_rib {
        guides = [{ name = rib side = both across = 1 over = span up = -12 up_middle = -2 deep = 3 part = rib }]
        supports = [{ part = pier every = 14 long = 3 wide = 7 footing = footing }]
      }
      bridge_type overhung {
        supports = [{ part = pier every = 12 cap = cap cap_out = 3 cap_deep = 2 footing = footing }]
      }
      bridge_type overhung_once {
        supports = [{ part = pier at = 1/2 within = 0 cap = cap cap_out = 3 cap_deep = 2 footing = footing }]
      }
      bridge_type propped {
        supports = [{ part = leg at = 1/2 within = 0 side = both across = 4 wide = 1 long = 1 cap = cap cap_deep = 2 footing = footing }]
      }
      bridge_type open_ended {
        abutments = start
        supports = [{ part = pier every = 16 footing = footing }]
      }
      """;

  private static BridgeSite reaching(String type, long length, long width) {
    BridgeSite site = BridgeSite.straight(type, length);
    site.types = TypeSources.all() + REACHING;
    site.bridge.put("width", width);
    return site;
  }

  /// The same over rock to a height with dirt on it.
  private static BridgeSite soiled(String type, long length, long width, long rock, long top) {
    BridgeSite site = reaching(type, length, width);
    site.ground = (_, _) -> rock;
    fill(site, -4, length + 4, rock + 1, top, -14, 14, "minecraft:dirt");
    return site;
  }

  private static void fill(
      BridgeSite site,
      long fromX,
      long toX,
      long fromY,
      long toY,
      long fromZ,
      long toZ,
      String block) {
    for (long x = fromX; x <= toX; x++) {
      for (long y = fromY; y <= toY; y++) {
        for (long z = fromZ; z <= toZ; z++) {
          site.blocks.put(new Position(x, y, z), block);
        }
      }
    }
  }

  private static void assertStopsOverBuilt(BridgeSite site) {
    String summary = site.stopped().summary();
    assertTrue(
        summary.contains("the " + CELLAR + " at [") && summary.contains("] is neither known"),
        summary);
  }

  /// The lowest block that a built bridge sets or takes in a column.
  private static long lowestLaid(BridgeSite site, long x, long z) {
    site.build(site.accept(site.solved()));
    return site.changes().keySet().stream()
        .filter(at -> at.x() == x && at.z() == z)
        .mapToLong(Position::y)
        .min()
        .orElseThrow();
  }

  private static BridgeSite piers() {
    return BridgeSite.straight("std_piers", 40);
  }

  private static BridgeSite onePier(String types) {
    BridgeSite site = BridgeSite.straight("one_pier", 40);
    site.types = site.types + types;
    return site;
  }

  private static void cellar(BridgeSite site, long x, long y, long z) {
    site.blocks.put(new Position(x, y, z), CELLAR);
  }

  private static void assertStopsAt(BridgeSite site, String cell) {
    String summary = site.stopped().summary();
    assertTrue(
        summary.contains(
            "the " + CELLAR + " at " + cell + " is neither known natural ground nor named"),
        summary);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "minecraft:stone",
        "minecraft:dirt",
        "minecraft:sand",
        "minecraft:gravel",
        "minecraft:bedrock"
      })
  void letsWhatLiesUnderOneBlockOfNaturalGroundBe(String ground) {
    BridgeSite site = piers();
    cellar(site, 4, 39, 0);
    site.blocks.put(new Position(4, 40, 0), ground);

    assertEquals(piers().solved().summary(), site.solved().summary());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "minecraft:air",
        "minecraft:snow",
        "minecraft:grass",
        "minecraft:oak_leaves",
        "minecraft:oak_log",
        "minecraft:water"
      })
  void takesNoPlantSnowOrWaterForGroundOverIt(String cover) {
    BridgeSite site = piers();
    cellar(site, 4, 39, 0);
    site.blocks.put(new Position(4, 40, 0), cover);

    assertStopsAt(site, "[4, 39, 0]");
  }

  @Test
  void stopsOverSomethingBuiltInTheOpen() {
    BridgeSite site = piers();
    cellar(site, 4, 41, 0);

    assertStopsAt(site, "[4, 41, 0]");
  }

  @Test
  void stopsOverWhatTheDeckCutsDownTo() {
    BridgeSite site = piers();
    long low = site.design().asked().lowest().get(new Position(4, 0, 0));
    for (long y = 41; y <= low; y++) {
      site.blocks.put(new Position(4, y, 0), "minecraft:stone");
    }
    cellar(site, 4, low - 1, 0);

    assertStopsAt(site, "[4, " + (low - 1) + ", 0]");
  }

  @ParameterizedTest
  @ValueSource(longs = {0, 40})
  void stopsOverWhatIsBuriedUnderAnAbutment(long station) {
    BridgeSite site = piers();
    cellar(site, station, 39, 1);

    assertStopsAt(site, "[" + station + ", 39, 1]");
  }

  @Test
  void stopsAPierThatWouldGoDownIntoWhatIsBuried() {
    BridgeSite site = onePier(ONE_PIER);
    cellar(site, 20, 39, 0);

    assertStopsAt(site, "[20, 39, 0]");
  }

  @Test
  void movesARepeatedPierOffWhatIsBuried() {
    BridgeSite site = piers();
    cellar(site, 8, 39, 0);

    Solution solution = site.solved();

    assertTrue(solution.summary().contains("neither known natural ground"), solution.summary());
    assertTrue(
        site.accept(solution).cells().stream().noneMatch(cell -> cell.at().y() <= 40),
        "nothing is set in the ground");
  }

  /// The footing is set on the rock at 30, under what is built, so no block of its own is in the
  /// way: it stands in the column all the same.
  @Test
  void stopsAFootingThatStandsOverWhatIsBuried() {
    BridgeSite site = onDirt();
    Position ring = footingAlone(onDirt());
    cellar(site, ring.x(), 37, ring.z());

    assertStopsAt(site, "[" + ring.x() + ", 37, " + ring.z() + "]");
  }

  @Test
  void saysThatAPierKeptOutByWaterWouldStillStandOverWhatIsBuried() {
    BridgeSite site = onDirt();
    Position ring = footingAlone(onDirt());
    cellar(site, ring.x(), 37, ring.z());
    for (long x = 10; x <= 30; x++) {
      for (long z = -4; z <= 4; z++) {
        site.blocks.put(new Position(x, 40, z), "minecraft:water");
      }
    }

    String summary = site.stopped().summary();

    assertTrue(
        summary.contains(
            "With in_water = yes it still could not stand, as a block there is neither known natural"),
        summary);
  }

  /// One pier over rock to height 30 with dirt on it to 40.
  private static BridgeSite onDirt() {
    BridgeSite site = onePier(ONE_PIER);
    site.ground = (_, _) -> 30;
    for (long x = -4; x <= 44; x++) {
      for (long y = 31; y <= 40; y++) {
        for (long z = -4; z <= 4; z++) {
          site.blocks.put(new Position(x, y, z), "minecraft:dirt");
        }
      }
    }
    return site;
  }

  /// A column that only the footing of the one pier stands in, beside the columns of the pier.
  private static Position footingAlone(BridgeSite site) {
    site.build(site.accept(site.solved()));
    Set<Position> pier = columnsAt(site, 45);
    Position ring =
        columnsAt(site, 31).stream()
            .filter(column -> !pier.contains(column))
            .min(Comparator.comparingLong(Position::x).thenComparingLong(Position::z))
            .orElseThrow();
    return ring;
  }

  /// The columns in which a built bridge stands at a height, away from its ends.
  private static Set<Position> columnsAt(BridgeSite site, long height) {
    return site.changes().keySet().stream()
        .filter(at -> at.y() == height && at.x() > 4 && at.x() < 36)
        .map(at -> new Position(at.x(), 0, at.z()))
        .collect(Collectors.toSet());
  }

  @Test
  void letsWhatLiesUnderTheCapOfABentBe() {
    BridgeSite bare = BridgeSite.straight("std_bents", 40);
    BridgeSite site = BridgeSite.straight("std_bents", 40);
    bare.bridge.put("width", 9L);
    site.bridge.put("width", 9L);
    // Between the two legs of the first bent, which the cap spans.
    cellar(site, 13, 39, 0);

    assertEquals(bare.solved().summary(), site.solved().summary());
  }

  @Test
  void stopsOverWhatIsBuriedUnderALegBesideTheDeck() {
    BridgeSite site = soiled("beside", 40, 5, 30, 40);
    fill(site, 14, 26, 36, 38, -12, -8, CELLAR);

    assertStopsOverBuilt(site);
  }

  @Test
  void stopsOverWhatIsBuriedUnderTheRingOfAFootingBesideTheDeck() {
    BridgeSite site = soiled("ringed", 40, 5, 30, 40);
    fill(site, 14, 26, 36, 38, -12, -8, CELLAR);

    assertStopsOverBuilt(site);
  }

  @Test
  void stopsAPierInAGapOfTheDeckOverWhatIsBuried() {
    BridgeSite site = soiled("stub", 40, 5, 30, 40);
    site.bridge.put("gaps", List.of(Map.of("from", 17L, "to", 23L)));
    fill(site, 14, 26, 36, 38, -12, 12, CELLAR);

    assertStopsOverBuilt(site);
  }

  @Test
  void stopsAPierOnSoilOverATunnelWhoseRoadCrossesNames() {
    BridgeSite site = soiled("soiled", 40, 5, 28, 40);
    fill(site, 16, 24, 32, 38, -14, 14, CELLAR);
    fill(site, 17, 23, 33, 37, -14, 14, "minecraft:air");
    fill(site, 17, 23, 32, 32, -14, 14, "minecraft:gray_concrete");
    site.road.put("line", List.of(new Position(20, 32, -14), new Position(20, 32, 14)));
    site.road.put("width", 7L);
    site.bridge.put("crosses", List.of("road"));

    assertStopsOverBuilt(site);
  }

  @Test
  void keepsOneBlockOfGroundBetweenACapAndWhatIsBuriedUnderIt() {
    long low = lowestLaid(soiled("capped", 40, 9, 30, 62), 20, 0);
    BridgeSite covered = soiled("capped", 40, 9, 30, 62);
    cellar(covered, 20, low - 2, 0);
    BridgeSite bare = soiled("capped", 40, 9, 30, 62);
    cellar(bare, 20, low - 1, 0);

    assertEquals(soiled("capped", 40, 9, 30, 62).solved().summary(), covered.solved().summary());
    assertStopsAt(bare, "[20, " + (low - 1) + ", 0]");
  }

  @Test
  void movesASupportWhoseCapWouldReachDownToWhatIsBuried() {
    BridgeSite site = soiled("std_bents", 40, 9, 30, 62);
    cellar(site, 13, 61, 0);

    Solution solution = site.solved();

    assertTrue(solution.summary().contains("neither known natural ground"), solution.summary());
  }

  @ParameterizedTest
  @ValueSource(longs = {-1, 1})
  void stopsARibThatWouldLieOnOrGoThroughWhatIsBuried(long from) {
    long low = lowestLaid(soiled("ribbed", 42, 5, 30, 62), 4, 0);
    BridgeSite site = soiled("ribbed", 42, 5, 30, 62);
    cellar(site, 4, low + from, 0);

    assertStopsAt(site, "[4, " + (low + from) + ", 0]");
  }

  @Test
  void letsWhatIsBuriedUnderARibBeWhereGroundLiesBetween() {
    long low = lowestLaid(soiled("ribbed", 42, 5, 30, 62), 4, 0);
    BridgeSite site = soiled("ribbed", 42, 5, 30, 62);
    cellar(site, 4, low - 2, 0);

    assertEquals(soiled("ribbed", 42, 5, 30, 62).solved().summary(), site.solved().summary());
  }

  /// The pier starts 7 under the deck, and what is built over its top has ground over it.
  @Test
  void stopsOverWhatIsBuriedAboveTheTopOfASupport() {
    BridgeSite site = soiled("stub", 40, 5, 30, 40);
    fill(site, 14, 26, 60, 60, -2, 2, CELLAR);
    fill(site, 14, 26, 61, 61, -2, 2, "minecraft:dirt");

    assertStopsOverBuilt(site);
  }

  /// The rib cuts through the soil at station 4 into the roof of a road's cut under it.
  @Test
  void letsARibPassOverABuriedRoadThatCrossesNames() {
    long low = lowestLaid(soiled("ribbed", 42, 5, 30, 62), 4, 0);
    BridgeSite site = soiled("ribbed", 42, 5, 30, 62);
    fill(site, 3, 5, low - 7, low - 1, -14, 14, "minecraft:air");
    fill(site, 3, 5, low - 8, low - 8, -14, 14, "minecraft:gray_concrete");
    site.road.put("line", List.of(new Position(4, low - 8, -14), new Position(4, low - 8, 14)));
    site.road.put("width", 3L);
    site.bridge.put("crosses", List.of("road"));

    site.solved();
  }

  @Test
  void letsAPierStandOverABuriedRoadThatCrossesNames() {
    BridgeSite site = soiled("soiled", 40, 5, 28, 40);
    fill(site, 17, 23, 32, 32, -14, 14, "minecraft:gray_concrete");
    site.road.put("line", List.of(new Position(20, 32, -14), new Position(20, 32, 14)));
    site.road.put("width", 7L);
    site.bridge.put("crosses", List.of("road"));

    site.solved();
  }

  /// The rib runs beside the deck here, and no pier stands at station 4.
  @ParameterizedTest
  @ValueSource(longs = {39, 41})
  void passesOverWhatStandsBesideTheDeckUnderARib(long y) {
    BridgeSite site = soiled("beside_rib", 42, 5, 30, 40);
    cellar(site, 4, y, 3);

    assertEquals(soiled("beside_rib", 42, 5, 30, 40).solved().summary(), site.solved().summary());
  }

  @Test
  void stopsWhereARibBesideTheDeckWouldTakeSomethingBuilt() {
    long low = lowestLaid(soiled("beside_rib", 42, 5, 30, 40), 4, 3);
    BridgeSite site = soiled("beside_rib", 42, 5, 30, 40);
    cellar(site, 4, low, 3);

    assertStopsAt(site, "[4, " + low + ", 3]");
  }

  /// The cap ends 5 from the middle of the deck, far above the street.
  @Test
  void passesOverAStreetFarBelowACapThatReachesPastTheDeck() {
    BridgeSite site = reaching("overhung", 40, 5);
    fill(site, -4, 44, 40, 40, 3, 8, "minecraft:gray_concrete");

    assertEquals(reaching("overhung", 40, 5).solved().summary(), site.solved().summary());
  }

  /// A street stands in the open nearer the deck than the block that the cap would take, and would
  /// be named first if it were in the way.
  @Test
  void stopsWhereACapPastTheDeckWouldTakeSomethingBuilt() {
    long low = lowestLaid(soiled("overhung_once", 40, 5, 30, 39), 20, 4);
    BridgeSite site = soiled("overhung_once", 40, 5, 30, 39);
    cellar(site, 20, 40, 3);
    cellar(site, 20, low, 4);

    assertStopsAt(site, "[20, " + low + ", 4]");
  }

  /// The same, with a cellar directly under the cap and the soil that covers it where the cap goes.
  @Test
  void stopsWhereACapPastTheDeckWouldTakeWhatCoversACellar() {
    long low = lowestLaid(soiled("overhung_once", 40, 5, 30, 39), 20, 4);
    BridgeSite site = soiled("overhung_once", 40, 5, 30, 39);
    cellar(site, 20, 40, 3);
    cellar(site, 20, low - 1, 4);
    fill(site, 20, 20, low, low + 1, 4, 4, "minecraft:dirt");

    assertStopsAt(site, "[20, " + (low - 1) + ", 4]");
  }

  /// A road in a cut under the cap, with walls in the soil beside it and a roof over it that stands
  /// in the open below the cap.
  @Test
  void letsACapPassOverTheLiningOfARoadThatCrossesNames() {
    BridgeSite site = reaching("propped", 40, 9);
    for (long z : new long[] {-2, 2}) {
      fill(site, 10, 30, 41, 45, z, z, CELLAR);
      fill(site, 10, 30, 46, 46, z, z, "minecraft:dirt");
    }
    fill(site, 10, 30, 45, 45, -1, 1, CELLAR);
    fill(site, 10, 30, 40, 40, -1, 1, "minecraft:gray_concrete");
    site.road.put("line", List.of(new Position(10, 40, 0), new Position(30, 40, 0)));
    site.road.put("width", 3L);
    site.bridge.put("crosses", List.of("road"));

    site.solved();
  }

  /// The road that the bridge carries comes back under station 7, where the rib cuts through the
  /// soil over it.
  @Test
  void letsARibPassOverTheRoadThatItsBridgeCarries() throws IOException {
    long low = lowestLaid(loopingBack(), 7, 0);
    BridgeSite site = loopingBack();
    fill(site, 5, 9, 45, low - 1, -2, 2, "minecraft:air");

    site.solved();
  }

  /// A bridge over the first 40 stations of a road that comes back under it at height 44.
  private static BridgeSite loopingBack() throws IOException {
    BridgeSite site = soiled("ribbed", 40, 5, 40, 62);
    site.road.put(
        "line",
        List.of(
            new Position(0, 64, 0),
            new Position(60, 64, 0),
            new Position(60, 44, 60),
            new Position(7, 44, 60),
            new Position(7, 44, -20)));
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.bridge.put("from", 0L);
    site.bridge.put("to", 40L);
    fill(site, 5, 9, 44, 44, -10, 10, "minecraft:gray_concrete");

    var formation = Formation.builder();
    for (int x = 5; x <= 9; x++) {
      for (int z = -10; z <= 10; z++) {
        formation.hold(x, z, 44, 44, new BlockState("minecraft:gray_concrete", Map.of()));
      }
    }
    var bytes = new ByteArrayOutputStream();
    formation.writeTo(bytes);
    site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));
    return site;
  }

  /// The judge of the support sees it before the layout does, so the support can go elsewhere.
  @Test
  void movesASupportOffWhereItsCapPastTheDeckWouldTakeWhatCoversACellar() {
    long low = lowestLaid(soiled("overhung", 40, 5, 30, 39), 13, 4);
    BridgeSite site = soiled("overhung", 40, 5, 30, 39);
    cellar(site, 13, low - 1, 4);
    fill(site, 13, 13, low, low + 1, 4, 4, "minecraft:dirt");

    String summary = site.solved().summary();

    assertTrue(summary.contains("The support wanted at station 14 stands at station 15"), summary);
  }

  @Test
  void stopsOverAStreetWithACellarUnderItAndNamesTheStreet() {
    BridgeSite site = piers();
    cellar(site, 4, 39, 0);
    cellar(site, 4, 41, 0);

    assertStopsAt(site, "[4, 41, 0]");
  }

  @Test
  void letsWhatIsBuriedUnderAnEndWithoutAnAbutmentBe() {
    BridgeSite site = reaching("open_ended", 40, 3);
    cellar(site, 40, 39, 0);

    assertEquals(reaching("open_ended", 40, 3).solved().summary(), site.solved().summary());
  }

  @Test
  void takesABlockThatTheSiteListsForGroundOverWhatIsBuried() {
    BridgeSite site = piers();
    cellar(site, 4, 39, 0);
    site.blocks.put(new Position(4, 40, 0), "minecraft:smooth_stone");
    assertStopsAt(site, "[4, 39, 0]");

    site.extraNatural.add("minecraft:smooth_stone");

    assertEquals(piers().solved().summary(), site.solved().summary());
  }

  /// Two tunnels that leave every pier a free place and no two of them a layout.
  @ParameterizedTest
  @ValueSource(strings = {"std_piers", "covered_bridge"})
  void namesABlockThatTookAPlaceWhereNoLayoutIsLeft(String type) {
    boolean piered = type.equals("std_piers");
    BridgeSite site = soiled(type, piered ? 38 : 42, 5, 30, 54);
    if (piered) {
      fill(site, 2, 6, 44, 50, -14, 14, CELLAR);
      fill(site, 14, 20, 44, 50, -14, 14, CELLAR);
    } else {
      fill(site, 4, 8, 44, 50, -14, 14, CELLAR);
    }

    String summary = site.stopped().summary();

    assertTrue(summary.contains(" In the way: " + CELLAR + " at ["), summary);
    assertTrue(summary.contains(piered ? "the least distance" : "max_span"), summary);
    assertTrue(summary.codePointCount(0, summary.length()) <= 200, summary);
  }
}
