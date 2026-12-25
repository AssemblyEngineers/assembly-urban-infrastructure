package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.util.List;
import java.util.function.LongBinaryOperator;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/// Whole solves of arches and suspension bridges between banks level with the road and on lines on
/// a slant or a gentle bend, where rock stands over the deck beside it or the line of a cable
/// passes its tower by a block. The deck is at height 64 and the bed at 34.
final class BankAndSlantTest {
  private static final long BED = 34;

  @ParameterizedTest
  @CsvSource({
    "54, 34, 9, 12, 64",
    "54, 34, 5, 12, 64",
    "87, 51, 9, 30, 64",
    "54, 34, 5, 12, 63",
    "87, 51, 9, 30, 63"
  })
  void aSlantedSuspensionBridgeSolvesBetweenBanksAtItsDeck(
      long x, long z, long width, long bank, long rock) {
    Position from = at(14, 14);
    Position to = at(x, z);

    solves("std_suspension", List.of(from, to), width, banks(from, to, bank, rock));
  }

  /// The same where the bridge carries a road, which lies on rock a block under its surface.
  @ParameterizedTest
  @CsvSource({"54, 34, 5, 12", "54, 34, 9, 12", "87, 51, 7, 30"})
  void aCarriedSlantSolvesBetweenBanksABlockUnderItsDeck(long x, long z, long width, long bank) {
    Position from = at(14, 14);
    Position to = at(x, z);
    BridgeSite site = site("std_suspension", List.of(from, to), width);
    site.road.put("line", site.bridge.remove("path"));
    site.road.put("width", site.bridge.remove("width"));
    site.bridge.put("carries", "road");
    site.ground = banks(from, to, bank, 63);

    assertInstanceOf(Solution.class, told(site));
  }

  @ParameterizedTest
  @CsvSource({"64", "65", "66", "67", "68"})
  void aSuspensionBridgeSolvesWhereTheRockAtItsEndsStandsOverTheDeck(long rock) {
    solves(
        "std_suspension",
        List.of(at(4, 20), at(104, 20)),
        5,
        (x, _) -> x < 16 || x > 92 ? rock : BED);
  }

  @ParameterizedTest
  @CsvSource({"82, 60", "70, 52", "58, 44"})
  void aCableThatPassesItsTowerOnASlantIsHeldThroughTheStay(long x, long z) {
    solves("std_suspension", List.of(at(14, 14), at(x, z)), 9, (_, _) -> BED);
  }

  @Test
  void theSameOnAGentleBend() {
    BridgeSite site = site("std_suspension", List.of(at(70, 10), at(45, 27), at(13, 60)), 7);
    site.bridge.put("radius", List.of(278L));

    assertInstanceOf(Solution.class, told(site));
  }

  @ParameterizedTest
  @CsvSource({"26, 63", "26, 64", "27, 64", "28, 63", "28, 64"})
  void aShortArchSolvesBetweenBanksLevelWithItsDeck(long to, long rock) {
    solves("std_arch", List.of(at(20, 20), at(to, 20)), 5, (x, _) -> x < 21 || x > 25 ? rock : BED);
  }

  private static Position at(long x, long z) {
    return new Position(x, 64, z);
  }

  /// Rock up to `rock` for a number of stations at each end of a straight line, and the bed
  /// between.
  private static LongBinaryOperator banks(Position from, Position to, long bank, long rock) {
    long dx = to.x() - from.x();
    long dz = to.z() - from.z();
    long stations = dx + dz;
    return (x, z) -> {
      double along =
          (double) ((x - from.x()) * dx + (z - from.z()) * dz) / (dx * dx + dz * dz) * stations;
      return along < bank || along > stations - bank ? rock : BED;
    };
  }

  private static BridgeSite site(String type, List<Position> path, long width) {
    BridgeSite site = BridgeSite.straight(type, 40);
    site.bridge.put("path", path);
    site.bridge.put("width", width);
    site.bounds = new Box(new Position(-64, 0, -64), new Position(191, 127, 127));
    site.engine = forms -> EngineLowering.lower(EngineSite.BOX, forms);
    return site;
  }

  private static void solves(
      String type, List<Position> path, long width, LongBinaryOperator ground) {
    BridgeSite site = site(type, path, width);
    site.ground = ground;

    assertInstanceOf(Solution.class, told(site));
  }

  /// What the solve gives, with the reason of a stop in the message of a failure.
  private static Object told(BridgeSite site) {
    Object outcome = site.solve();
    if (outcome instanceof Stopped stopped) {
      throw new AssertionError(stopped.summary());
    }
    return outcome;
  }
}
