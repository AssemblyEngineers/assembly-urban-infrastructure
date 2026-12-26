package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Comparator;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Solution;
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
}
