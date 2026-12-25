package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureForms;

/// The clear height that a bridge is drawn with is the one that its solve holds it to: a site that
/// asks for just that much still solves, and one that asks for a block more does not. The types
/// here hang something below their deck.
final class DrawnHeightTest {
  /// A rib that hangs under each span, a column outside the deck.
  private static final String AQUEDUCT =
      """
      bridge_type aqueduct {
        guides = [
          { name = edge side = both },
          { name = rib side = both across = 1 over = span up = -9 up_middle = -3 part = rib }
        ]
        supports = [ { part = pier every = 14 footing = footing } ]
        slots = [ { name = parapet follows = edge up = 1 } ]
      }
      """;

  /// Ribs that rise high over the deck from its ends.
  private static final String OVERHEAD =
      """
      bridge_type overhead {
        guides = [
          { name = edge side = both },
          { name = rib side = both over = span up = 0 up_middle = 8 part = rib }
        ]
        supports = [ { part = pier every = 64 footing = footing } ]
        slots = [ { name = parapet follows = edge up = 1 } ]
      }
      """;

  /// The most that the setting can ask for.
  private static final long MOST = 64;

  @ParameterizedTest
  @CsvSource({
    "std_truss, 5, 64, 30",
    "std_truss, 5, 70, 0",
    "std_truss, 9, 68, 41",
    "std_suspension, 5, 64, 30",
    "std_suspension, 5, 70, 0",
    "std_suspension, 9, 68, 41"
  })
  void drawsTheClearHeightOverARoadThatTheSolveHoldsItTo(
      String type, long width, long height, long z) {
    Position end = new Position(60, height, z);

    assertHeld("road", () -> overRoad(type, width, end, 30, 3));
  }

  /// The road runs across a level bend and ends under the outer column of the trusses, where a
  /// joining block hangs a block lower than the deck.
  @Test
  void drawsTheClearHeightOverARoadUnderAHangingJoint() {
    assertHeld("road", () -> underABend("std_truss", -3, 22));
  }

  /// Each figure is held to the blocks that the solve laid, as they are in the columns of its road.
  @ParameterizedTest
  @CsvSource({"std_truss, 30, 3", "std_suspension, 23, 1"})
  void drawsEachBandWithTheRoomThatTheLaidBlocksLeave(String type, long x, long across) {
    BridgeSite site = overRoad(type, 5, new Position(60, 69, 23), x, across);
    var solution = assertInstanceOf(Solution.class, site.solve());
    Solved solved = site.accept(solution);
    var laid =
        (Lowered)
            EngineLowering.lower(
                EngineSite.BOX, StructureForms.forms(solved.line().sweep(), solved.cells()));
    SolvedDrawing drawing = DrawnSolve.of(solution.data());
    var stations =
        HostLine.firstStations(
            site.design().line().stations(), solved.line().first(), solved.line().last());

    var free = new TreeMap<Integer, Long>();
    for (Position at : HostLine.read(site.problem().named(new Name("lane"))).roadway()) {
      laid.cells().entrySet().stream()
          .filter(cell -> cell.getValue().part().isPresent())
          .map(Map.Entry::getKey)
          .filter(cell -> cell.x() == at.x() && cell.z() == at.z() && cell.y() > at.y())
          .forEach(cell ->
              free.merge(
                  HostLine.nearest(new Position(at.x(), 0, at.z()), stations),
                  cell.y() - at.y() - 1,
                  Math::min));
    }
    for (SolvedDrawing.Band band : drawing.bands()) {
      long least =
          free.subMap(band.first(), true, band.last(), true).values().stream()
              .mapToLong(Long::longValue)
              .min()
              .orElseThrow();
      assertEquals(least, band.found(), "stations " + band.first() + " to " + band.last());
    }
  }

  @Test
  void drawsTheClearHeightOverWaterUnderARibOutsideTheDeck() {
    assertHeld("water", DrawnHeightTest::aqueduct);
  }

  @Test
  void drawsTheClearHeightOverARoadUnderARibOutsideTheDeck() {
    assertHeld(
        "road",
        () -> {
          BridgeSite site = aqueduct();
          across(site, -30, 30, 44, 28);
          return site;
        });
  }

  /// A road 2 over the deck, with the ribs higher still, passes the bridge another way.
  @Test
  void drawsNoBandForARoadOverTheDeckAndUnderARib() {
    BridgeSite site = engine(BridgeSite.straight("overhead", 40));
    site.types = TypeSources.library() + OVERHEAD;
    road(site, "lane", 20, 66, 1);
    site.bridge.put("crosses", List.of("lane"));

    var solution = assertInstanceOf(Solution.class, site.solve());

    assertEquals(List.of(), DrawnSolve.of(solution.data()).bands());
  }

  /// A bridge from the origin over a road that runs along z.
  private static BridgeSite overRoad(String type, long width, Position end, long x, long across) {
    BridgeSite site = engine(BridgeSite.straight(type, 60));
    site.bridge.put("path", List.of(new Position(0, 64, 0), end));
    site.bridge.put("width", width);
    road(site, "lane", x, 50, across);
    site.bridge.put("crosses", List.of("lane"));
    return site;
  }

  /// A level bridge with a bend, over a road 1 wide that runs along x.
  private static BridgeSite underABend(String type, long end, long z) {
    BridgeSite site = engine(BridgeSite.straight(type, 60));
    site.bridge.put(
        "path",
        List.of(new Position(0, 64, 0), new Position(0, 64, 38), new Position(-68, 64, 38)));
    site.bridge.put("radius", List.of(28L));
    site.bridge.put("width", 5L);
    across(site, -30, end, 50, z);
    return site;
  }

  /// A road 1 wide along x, which the bridge crosses.
  private static void across(BridgeSite site, long from, long to, long y, long z) {
    site.lane.put("line", List.of(new Position(from, y, z), new Position(to, y, z)));
    site.lane.put("width", 1L);
    for (long x = from; x <= to; x++) {
      site.blocks.put(new Position(x, y, z), "minecraft:gray_concrete");
      for (long up = 1; up <= 6; up++) {
        site.blocks.put(new Position(x, y + up, z), "minecraft:air");
      }
    }
    site.bridge.put("crosses", List.of("lane"));
  }

  /// An aqueduct that carries a road over a hump, above water 19 deep.
  private static BridgeSite aqueduct() {
    BridgeSite site = engine(BridgeSite.straight("aqueduct", 56));
    site.types = TypeSources.library() + AQUEDUCT;
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.road.put(
        "line", List.of(new Position(0, 64, 0), new Position(0, 67, 28), new Position(0, 64, 56)));
    site.road.put("width", 5L);
    site.bridge.put("carries", "road");
    site.bridge.put("from", 18L);
    site.bridge.put("to", 53L);
    site.bridge.put("in_water", 1);
    site.ground = (_, _) -> 22;
    for (long x = -6; x <= 6; x++) {
      for (long z = 0; z <= 56; z++) {
        for (long y = 23; y <= 41; y++) {
          site.blocks.put(new Position(x, y, z), "minecraft:water");
        }
      }
    }
    return site;
  }

  /// A road along z, under or over a bridge.
  private static void road(BridgeSite site, String name, long x, long y, long width) {
    var members = name.equals("lane") ? site.lane : site.road;
    members.put("line", List.of(new Position(x, y, -30), new Position(x, y, 80)));
    members.put("width", width);
    for (long across = x - width / 2; across <= x + width / 2; across++) {
      for (long z = -30; z <= 80; z++) {
        site.blocks.put(new Position(across, y, z), "minecraft:gray_concrete");
        for (long up = 1; up <= 6; up++) {
          site.blocks.put(new Position(across, y + up, z), "minecraft:air");
        }
      }
    }
  }

  private static BridgeSite engine(BridgeSite site) {
    site.bounds = new Box(new Position(-128, 0, -64), new Position(191, 127, 127));
    site.engine = forms -> EngineLowering.lower(EngineSite.BOX, forms);
    return site;
  }

  private static void assertHeld(String kind, Supplier<BridgeSite> design) {
    var solution = assertInstanceOf(Solution.class, design.get().solve());
    long drawn =
        DrawnSolve.of(solution.data()).bands().stream()
            .filter(band -> band.kind().equals(kind))
            .mapToLong(SolvedDrawing.Band::found)
            .min()
            .orElseThrow();

    BridgeSite justEnough = design.get();
    justEnough.settings.put("clear_over_" + kind, Math.min(drawn, MOST));
    assertInstanceOf(Solution.class, justEnough.solve(), "asked for the " + drawn + " drawn");
    if (drawn >= MOST) return;
    BridgeSite more = design.get();
    more.settings.put("clear_over_" + kind, drawn + 1);
    assertFalse(more.solve() instanceof Solution, "solves with a block more than the " + drawn);
  }
}
