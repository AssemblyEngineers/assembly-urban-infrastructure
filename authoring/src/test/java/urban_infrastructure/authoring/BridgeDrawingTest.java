package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import urban_infrastructure.SolvedSupport;

/// What a solved bridge gives Studio to draw.
final class BridgeDrawingTest {
  /// Studio's own tests draw this file.
  private static final Path CROSSING = Path.of("tests/formats/aeui-v4-bridge.hex");

  /// A bridge of 41 stations over a road and water on level ground. A keep box leaves the first
  /// pier out, and the road and the least distance between supports move the other two that they
  /// meet.
  private static BridgeSite crossing() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    road(site, 24, 56);
    water(site, 5, 13);
    site.bridge.put("crosses", List.of("road"));
    site.bridge.put("keep", List.of(new Box(new Position(5, 38, -4), new Position(13, 45, 4))));
    return site;
  }

  /// A road 5 wide across the bridge's path, with its surface in the world.
  private static void road(BridgeSite site, long x, long y) {
    site.road.put("line", List.of(new Position(x, y, -30), new Position(x, y, 30)));
    site.road.put("width", 5L);
    paved(site, x, y);
  }

  private static void paved(BridgeSite site, long x, long y) {
    for (long across = x - 2; across <= x + 2; across++) {
      for (long z = -30; z <= 30; z++) {
        site.blocks.put(new Position(across, y, z), "minecraft:gray_concrete");
      }
    }
  }

  private static void water(BridgeSite site, long from, long to) {
    for (long x = from; x <= to; x++) {
      for (long z = -4; z <= 4; z++) {
        site.blocks.put(new Position(x, 41, z), "minecraft:water");
      }
    }
  }

  private static SolvedDrawing drawn(BridgeSite site) {
    return DrawnSolve.of(site.solved().data());
  }

  private static SolvedDrawing.Track track(SolvedDrawing drawing, String kind) {
    return drawing.tracks().stream()
        .filter(track -> track.kind().equals(kind))
        .findFirst()
        .orElse(null);
  }

  private static OptionalLong height(SolvedDrawing drawing, String kind, int station) {
    var track = track(drawing, kind);
    assertNotNull(track, kind);
    return track.heights().get(station - drawing.first());
  }

  private static List<SolvedDrawing.Band> bands(SolvedDrawing drawing, String kind) {
    return drawing.bands().stream().filter(band -> band.kind().equals(kind)).toList();
  }

  @Test
  void writesTheFileThatStudiosTestsDraw() throws IOException {
    Solution solution = crossing().solved();
    ByteBuffer data = solution.data().duplicate();
    var written = new byte[data.remaining()];
    data.get(written);
    String pinned = Files.readString(CROSSING).replaceAll("\\s", "");

    assertEquals(pinned, HexFormat.of().formatHex(written));
  }

  @Test
  void drawsItsStationsDeckAndGround() {
    SolvedDrawing drawing = drawn(crossing());

    assertEquals(0, drawing.first());
    assertEquals(41, drawing.stations().size());
    assertEquals(new Position(40, 0, 0), drawing.stations().get(40));
    assertEquals(OptionalLong.of(64), height(drawing, "deck_top", 20));
    assertEquals(OptionalLong.of(64), height(drawing, "soffit", 20));
    assertEquals(OptionalLong.of(40), height(drawing, "ground", 20));
  }

  /// A deck two blocks deep, so that its top and its underside differ.
  @Test
  void drawsTheUndersideOfADeepDeckUnderItsTop() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.bridge.put("section", "deep_3");

    SolvedDrawing drawing = drawn(site);

    assertEquals(OptionalLong.of(64), height(drawing, "deck_top", 20));
    assertEquals(OptionalLong.of(63), height(drawing, "soffit", 20));
  }

  @Test
  void marksEachSupportWhereItStandsAndOneLeftOutWhereItWasWanted() {
    List<SolvedDrawing.Mark> marks = drawn(crossing()).marks();

    assertEquals(
        List.of(
            new SolvedDrawing.Mark("support", 9, 9, 9, 0, 0, 2, "keep", 0, 0),
            new SolvedDrawing.Mark("support", 16, 17, 16, 0, 0, 1, "spacing", 41, 63),
            new SolvedDrawing.Mark("support", 20, 23, 20, 0, 0, 1, "over_road", 41, 63),
            new SolvedDrawing.Mark("support", 31, 31, 31, 0, 0, 0, "", 41, 63)),
        marks);
  }

  @Test
  void givesTheClearHeightAskedAndFoundOverEachRoadAndWater() {
    SolvedDrawing drawing = drawn(crossing());

    assertEquals(
        List.of(
            new SolvedDrawing.Band("road", Optional.of(new Name("road")), 22, 26, 56, 4, 7),
            new SolvedDrawing.Band("water", Optional.empty(), 5, 13, 41, 6, 22)),
        drawing.bands());
  }

  @Test
  void facesTheSideOfEachAbutmentTowardTheSpanAsOneLine() {
    assertEquals(
        List.of(
            new SolvedDrawing.Line(
                "face", List.of(new Position(1, 64, -1), new Position(1, 64, 2))),
            new SolvedDrawing.Line(
                "face", List.of(new Position(40, 64, -1), new Position(40, 64, 2)))),
        drawn(crossing()).lines());
  }

  @Test
  void givesABandForEachTimeARoadPassesUnder() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.road.put(
        "line",
        List.of(
            new Position(12, 56, -30),
            new Position(12, 56, 30),
            new Position(30, 56, 30),
            new Position(30, 56, -30)));
    site.road.put("width", 3L);
    for (long z = -30; z <= 30; z++) {
      for (long x : new long[] {11, 12, 13, 29, 30, 31}) {
        site.blocks.put(new Position(x, 56, z), "minecraft:gray_concrete");
      }
    }
    site.bridge.put("crosses", List.of("road"));

    List<SolvedDrawing.Band> roads = bands(drawn(site), "road");

    assertEquals(List.of(11, 29), roads.stream().map(SolvedDrawing.Band::first).toList());
    assertEquals(List.of(13, 31), roads.stream().map(SolvedDrawing.Band::last).toList());
  }

  /// The clear height is that of the column with the least room, and its surface is that column's.
  @Test
  void findsTheClearHeightInTheColumnWithTheLeastRoom() {
    BridgeSite site = crossing();
    site.blocks.put(new Position(23, 57, 0), "minecraft:gray_concrete");
    site.road.put("line", List.of(new Position(24, 57, -30), new Position(24, 57, 30)));
    paved(site, 24, 57);

    SolvedDrawing.Band road = bands(drawn(site), "road").getFirst();

    assertEquals(57, road.surface());
    assertEquals(6, road.found());
  }

  @Test
  void seesWaterThroughPlantsAndNotThroughGroundOrSomethingBuilt() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    water(site, 5, 25);
    for (long z = -4; z <= 4; z++) {
      for (long x = 5; x <= 9; x++) {
        site.blocks.put(new Position(x, 42, z), "minecraft:seagrass");
      }
      for (long x = 15; x <= 19; x++) {
        site.blocks.put(new Position(x, 45, z), "minecraft:stone");
      }
    }
    site.bridge.put("in_water", 1);

    List<SolvedDrawing.Band> water = bands(drawn(site), "water");

    assertEquals(List.of(5, 20), water.stream().map(SolvedDrawing.Band::first).toList());
    assertEquals(List.of(14, 25), water.stream().map(SolvedDrawing.Band::last).toList());
  }

  @Test
  void countsAPlantThatHoldsWaterAsWater() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    for (long z = -4; z <= 4; z++) {
      for (long x = 5; x <= 9; x++) {
        site.plants.put(
            new Position(x, 41, z),
            new BlockState("minecraft:oak_leaves", Map.of("waterlogged", "true")));
      }
    }

    List<SolvedDrawing.Band> water = bands(drawn(site), "water");

    assertEquals(List.of(5), water.stream().map(SolvedDrawing.Band::first).toList());
    assertEquals(List.of(9), water.stream().map(SolvedDrawing.Band::last).toList());
  }

  /// A road paved with slabs that hold water, which the supports stand clear of. A plant lies over
  /// the paving of the second stretch, which hides it as it does from the check.
  @Test
  void countsSomethingBuiltThatHoldsWaterOnlyWhereItIsSeenFirst() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.road.put("line", List.of(new Position(10, 41, -30), new Position(10, 41, 30)));
    site.road.put("width", 5L);
    site.lane.put("line", List.of(new Position(28, 41, -30), new Position(28, 41, 30)));
    site.lane.put("width", 5L);
    var slab = new BlockState("minecraft:oak_slab", Map.of("waterlogged", "true"));
    for (long x = -2; x <= 2; x++) {
      for (long z = -30; z <= 30; z++) {
        site.plants.put(new Position(10 + x, 41, z), slab);
        site.plants.put(new Position(28 + x, 41, z), slab);
        site.blocks.put(new Position(28 + x, 42, z), "minecraft:short_grass");
      }
    }
    site.bridge.put("crosses", List.of("road", "lane"));

    List<SolvedDrawing.Band> water = bands(drawn(site), "water");

    assertEquals(List.of(8), water.stream().map(SolvedDrawing.Band::first).toList());
    assertEquals(List.of(12), water.stream().map(SolvedDrawing.Band::last).toList());
  }

  /// A road's paving is neither rock nor soil and grows nowhere, so it hides the water under it as
  /// ground does.
  @Test
  void doesNotSeeWaterUnderARoad() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    road(site, 24, 56);
    water(site, 20, 30);
    site.bridge.put("crosses", List.of("road"));
    site.bridge.put("in_water", 1);

    List<SolvedDrawing.Band> water = bands(drawn(site), "water");

    assertEquals(List.of(20, 27), water.stream().map(SolvedDrawing.Band::first).toList());
    assertEquals(List.of(21, 30), water.stream().map(SolvedDrawing.Band::last).toList());
  }

  /// One side of the crossing has water 4 blocks higher than the rest, which its stations take.
  @Test
  void takesTheColumnWithTheLeastRoomWhereverItLiesAcross() {
    BridgeSite site = crossing();
    for (long x = 5; x <= 13; x++) {
      site.blocks.put(new Position(x, 45, 1), "minecraft:water");
    }

    SolvedDrawing.Band water = bands(drawn(site), "water").getFirst();

    assertEquals(45, water.surface());
    assertEquals(18, water.found());
  }

  @Test
  void leavesOutARoadThatPassesOverTheDeck() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    road(site, 24, 80);
    site.bridge.put("crosses", List.of("road"));

    assertEquals(List.of(), bands(drawn(site), "road"));
  }

  /// A support two stations long is moved past the middle of the bridge, from either side.
  @ParameterizedTest
  @ValueSource(longs = {23, 24, 25})
  void namesTheStationsOfAMovedSupportAsTheSummaryDoes(long x) {
    BridgeSite site = BridgeSite.straight("std_piers", 45);
    road(site, x, 50);
    site.bridge.put("crosses", List.of("road"));
    Solution solution = site.solved();

    for (SolvedDrawing.Mark mark : DrawnSolve.of(solution.data()).marks()) {
      if (mark.outcome() == SolvedSupport.MOVED) {
        String move = "at station " + mark.planned() + " stands at station " + mark.station() + ":";
        assertTrue(solution.summary().contains(move), move + " in " + solution.summary());
      }
    }
  }

  @Test
  void marksEachLegOfASupportWhereItStands() {
    BridgeSite site = BridgeSite.straight("std_bents", 40);
    site.bridge.put("width", 7L);

    List<SolvedDrawing.Mark> marks = drawn(site).marks();

    var left = marks.stream().filter(mark -> mark.side() == SolvedSupport.LEFT).toList();
    var right = marks.stream().filter(mark -> mark.side() == SolvedSupport.RIGHT).toList();
    assertEquals(left.size(), right.size());
    assertFalse(left.isEmpty());
    for (int i = 0; i < left.size(); i++) {
      assertEquals(left.get(i).station(), right.get(i).station());
      assertTrue(left.get(i).z() < 0 && right.get(i).z() > 0, left.get(i) + " " + right.get(i));
    }
  }

  @Test
  void takesTheDeckForTheGroundThatReachesIt() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);

    SolvedDrawing drawing = drawn(site);

    assertEquals(OptionalLong.of(63), height(drawing, "ground", 0));
    assertEquals(OptionalLong.of(43), height(drawing, "ground", 20));
  }
}
