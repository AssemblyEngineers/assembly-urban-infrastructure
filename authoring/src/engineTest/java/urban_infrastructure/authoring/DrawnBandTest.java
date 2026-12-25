package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// One pass of a road or a water under a bridge is one band, whichever way the two run to each
/// other, and two passes are two.
final class DrawnBandTest {
  @Test
  void givesOneBandToARoadThatPassesUnderASlantOnce() {
    BridgeSite site = bridge("std_piers", 5, new Position(0, 64, 0), new Position(60, 64, 60));
    road(site, 5, new Position(30, 50, -30), new Position(30, 50, 90));

    assertEquals(1, bands(site, "road").size());
  }

  @Test
  void givesOneBandToAWaterThatPassesUnderASlantOnce() {
    BridgeSite site = bridge("std_piers", 5, new Position(0, 64, 0), new Position(60, 64, 60));
    site.bridge.put("in_water", 1);
    for (long x = 28; x <= 33; x++) {
      for (long z = -30; z <= 90; z++) {
        site.blocks.put(new Position(x, 40, z), "minecraft:water");
      }
    }

    assertEquals(1, bands(site, "water").size());
  }

  @Test
  void givesOneBandToARoadThatPassesUnderABendOnce() {
    BridgeSite site =
        bridge(
            "std_piers",
            7,
            new Position(0, 64, 0),
            new Position(0, 64, 40),
            new Position(-50, 64, 40));
    site.bridge.put("radius", List.of(20L));
    road(site, 3, new Position(-40, 50, 0), new Position(30, 50, 70));

    assertEquals(1, bands(site, "road").size());
  }

  /// The trusses stand a column outside the deck, and only the crossbeams fill that column, so a
  /// road between two of them has columns under the two trusses and the deck that do not touch.
  @Test
  void givesOneBandToARoadThatPassesBetweenTwoCrossbeams() {
    BridgeSite site = bridge("std_truss", 5, new Position(0, 64, 0), new Position(60, 64, 0));
    road(site, 3, new Position(27, 45, -30), new Position(27, 45, 30));

    assertEquals(List.of(lane(26, 28, 45, 18)), bands(site, "road"));
  }

  /// A short road along the arch, under crossbeams over the deck and between those under it.
  @Test
  void countsTheCarriedDeckWhereItIsLowerThanTheBracingOverIt() {
    BridgeSite site = bridge("std_arch", 5, new Position(0, 64, 0), new Position(60, 64, 0));
    site.road.put("line", site.bridge.remove("path"));
    site.road.put("width", site.bridge.remove("width"));
    site.bridge.put("carries", "road");
    road(site, 3, new Position(29, 50, 0), new Position(30, 50, 0));

    assertEquals(List.of(lane(29, 30, 50, 13)), bands(site, "road"));
  }

  /// A band over the road that the bridge crosses, where 4 blocks were asked for.
  private static SolvedDrawing.Band lane(int first, int last, long surface, long found) {
    return new SolvedDrawing.Band(
        "road", Optional.of(new Name("lane")), first, last, surface, 4, found);
  }

  private static BridgeSite bridge(String type, long width, Position... path) {
    BridgeSite site = BridgeSite.straight(type, 60);
    site.bounds = new Box(new Position(-128, 0, -64), new Position(191, 127, 127));
    site.engine = forms -> EngineLowering.lower(EngineSite.BOX, forms);
    site.bridge.put("path", List.of(path));
    site.bridge.put("width", width);
    return site;
  }

  /// A road that the bridge crosses, paved in the world.
  private static void road(BridgeSite site, long width, Position... line) {
    site.lane.put("line", List.of(line));
    site.lane.put("width", width);
    for (Position at : HostLine.read(site.problem().named(new Name("lane"))).roadway()) {
      site.blocks.put(at, "minecraft:gray_concrete");
      for (long up = 1; up <= 6; up++) {
        site.blocks.putIfAbsent(new Position(at.x(), at.y() + up, at.z()), "minecraft:air");
      }
    }
    site.bridge.put("crosses", List.of("lane"));
  }

  private static List<SolvedDrawing.Band> bands(BridgeSite site, String kind) {
    var bands = new ArrayList<>(DrawnSolve.of(site.solved().data()).bands());
    bands.removeIf(band -> !band.kind().equals(kind));
    return bands;
  }
}
