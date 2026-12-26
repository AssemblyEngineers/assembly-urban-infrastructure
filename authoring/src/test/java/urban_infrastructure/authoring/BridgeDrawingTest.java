package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
    water(site, from, to, 41);
  }

  private static void water(BridgeSite site, long from, long to, long y) {
    for (long x = from; x <= to; x++) {
      for (long z = -4; z <= 4; z++) {
        site.blocks.put(new Position(x, y, z), "minecraft:water");
      }
    }
  }

  /// A bridge that carries a road 5 wide on a straight line at height 64 toward +x.
  private static BridgeSite carrying(String type, long length) {
    BridgeSite site = BridgeSite.straight(type, length);
    site.road.put("line", site.bridge.remove("path"));
    site.road.put("width", 5L);
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    return site;
  }

  /// The second road, which the bridge crosses at right angles.
  private static void crossedByLane(BridgeSite site, long x, long y, long width) {
    site.lane.put("line", List.of(new Position(x, y, -30), new Position(x, y, 30)));
    site.lane.put("width", width);
    site.bridge.put("crosses", List.of(site.laneName));
  }

  /// A band over the second road, where 4 blocks were asked for.
  private static SolvedDrawing.Band lane(int first, int last, long surface, long found) {
    return new SolvedDrawing.Band(
        "road", Optional.of(new Name("lane")), first, last, surface, 4, found);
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

  /// The deck of a line that climbs round a corner steps at other stations than the line as drawn.
  @Test
  void drawsTheDeckAndTheSupportsOfAClimbingCurveAtItsSteps() {
    var corners = List.of(new Position(0, 64, 30), new Position(0, 69, 0), new Position(30, 74, 0));
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (_, _) -> 50;
    site.bridge.put("path", corners);
    site.bridge.put("width", 15L);
    List<Position> even = LaidLine.of(corners, List.of(0L, 0L, 0L)).stations();
    List<Position> stepped = site.design().line().stations();

    SolvedDrawing drawing = drawn(site);

    for (int station = 0; station < stepped.size(); station++) {
      var top = OptionalLong.of(stepped.get(station).y());
      assertEquals(top, height(drawing, "deck_top", station), "deck_top " + station);
      assertEquals(top, height(drawing, "soffit", station), "soffit " + station);
    }
    var marks = drawing.marks().stream().filter(mark -> mark.outcome() == 0).toList();
    for (SolvedDrawing.Mark mark : marks) {
      assertEquals(stepped.get(mark.station()).y() - 1, mark.highest(), mark.toString());
    }
    assertTrue(
        marks.stream()
            .anyMatch(mark -> stepped.get(mark.station()).y() != even.get(mark.station()).y()),
        "no support stands where the steps moved the deck");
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

  /// The abutments of a bridge along z face south at its start and north at its end.
  @Test
  void facesTheSouthSideOfABlockAtOneEndAndTheNorthSideAtTheOther() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(0, 64, 40)));

    assertEquals(
        List.of(
            new SolvedDrawing.Line(
                "face", List.of(new Position(-1, 64, 1), new Position(2, 64, 1))),
            new SolvedDrawing.Line(
                "face", List.of(new Position(-1, 64, 40), new Position(2, 64, 40)))),
        drawn(site).lines());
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

  /// The deck of a carried road belongs to the road, and there is as much room under it as under a
  /// deck of the bridge's own.
  @ParameterizedTest
  @ValueSource(longs = {5, 8, 14})
  void givesTheClearHeightUnderACarriedDeckAsUnderItsOwn(long under) {
    var expected = List.of(lane(23, 27, 64 - under, under - 1));
    BridgeSite own = BridgeSite.straight("std_piers", 60);
    own.bridge.put("width", 5L);
    BridgeSite carried = carrying("std_piers", 60);

    for (BridgeSite site : List.of(own, carried)) {
      crossedByLane(site, 25, 64 - under, 5);
      assertEquals(expected, bands(drawn(site), "road"));
    }
  }

  @Test
  void givesNoClearHeightUnderTheCarriedDeckPastTheStructuresStretch() {
    BridgeSite site = carrying("std_piers", 60);
    site.bridge.put("from", 0L);
    site.bridge.put("to", 30L);
    crossedByLane(site, 45, 56, 5);

    assertEquals(List.of(), bands(drawn(site), "road"));
  }

  /// The table of strings takes 255 characters, and the Engine's names have no limit.
  @ParameterizedTest
  @ValueSource(ints = {255, 256})
  void leavesOutTheBandOfARoadWhoseNameTheFileCannotHold(int length) {
    BridgeSite site = BridgeSite.straight("std_piers", 60);
    site.laneName = "a".repeat(length);
    crossedByLane(site, 25, 56, 5);

    List<SolvedDrawing.Band> roads = bands(drawn(site), "road");

    assertEquals(
        length == 255 ? List.of(site.laneName) : List.of(),
        roads.stream().map(band -> band.name().orElseThrow().text()).toList());
  }

  /// A road over the deck that the chords of the bridge pass over in turn. The check holds the
  /// chords to the clear height over it, and it is not below the bridge.
  @Test
  void leavesOutARoadBetweenTheDeckAndAChordOverIt() {
    BridgeSite site = BridgeSite.straight("high", 40);
    site.types =
        site.types
            + "bridge_type high { abutments = none floating = yes guides = ["
            + "{ name = edge side = both },"
            + "{ name = chord side = both across = 1 up = 8 part = chord } ] }\n";
    crossedByLane(site, 24, 67, 3);

    assertEquals(List.of(), bands(drawn(site), "road"));
  }

  /// Inside the corner two columns of water touch, at stations 18 and 23.
  @Test
  void joinsTouchingColumnsAsManyStationsApartAsTheDeckIsWide() {
    BridgeSite site = BridgeSite.straight("std_piers", 20);
    site.bridge.put(
        "path", List.of(new Position(0, 64, 0), new Position(20, 64, 0), new Position(20, 64, 20)));
    site.bridge.put("width", 5L);
    site.blocks.put(new Position(18, 41, 2), "minecraft:water");
    site.blocks.put(new Position(18, 41, 3), "minecraft:water");

    List<SolvedDrawing.Band> water = bands(drawn(site), "water");

    assertEquals(List.of(18), water.stream().map(SolvedDrawing.Band::first).toList());
    assertEquals(List.of(23), water.stream().map(SolvedDrawing.Band::last).toList());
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

  /// Piers under a guide whose points take it farther out at its middle.
  ///
  /// @param middle which stations the piers between those at 1/4 and 3/4 stand at
  private static BridgeSite swung(String middle) {
    BridgeSite site = BridgeSite.straight("t", 80);
    site.types =
        """
        bridge_type t {
          abutment = abutment
          guides = [{ name = g side = both across = 2 base = soffit up = -4 from = 1/4 to = 3/4
            join = steps part = rib }]
          points = [{ guide = g at = 0 }, { guide = g at = 1/2 across = 6 }]
          supports = [
            { part = a at = 1/4 to = g side = both across = 2 long = 1 wide = 1 },
            { part = m %s to = g side = both across = 2 long = 1 wide = 1 },
            { part = b at = 3/4 within = 6 to = g side = both across = 2 long = 1 wide = 1 }
          ]
        }
        """
            .formatted(middle);
    return site;
  }

  private static List<Long> across(SolvedDrawing drawing, int station) {
    return drawing.marks().stream()
        .filter(mark -> mark.station() == station)
        .map(SolvedDrawing.Mark::z)
        .toList();
  }

  @Test
  void marksALegWhereTheGuideOverItHasTakenIt() {
    BridgeSite site = swung("at = 1/2");
    Solution solution = site.solved();
    site.build(site.accept(solution));

    SolvedDrawing drawing = DrawnSolve.of(solution.data());

    assertEquals(List.of(-9L, 9L), across(drawing, 40));
    assertTrue(site.changes().containsKey(new Position(40, 41, -9)));
    assertTrue(site.changes().containsKey(new Position(40, 41, 9)));
  }

  @Test
  void marksALegThatWasLeftOutWhereTheGuideWouldHaveHadIt() {
    BridgeSite site = swung("every = 10");
    site.bridge.put("keep", List.of(new Box(new Position(33, 0, -30), new Position(47, 50, 30))));

    SolvedDrawing drawing = drawn(site);

    assertEquals(
        List.of(SolvedSupport.SKIPPED, SolvedSupport.SKIPPED),
        drawing.marks().stream()
            .filter(mark -> mark.station() == 40)
            .map(SolvedDrawing.Mark::outcome)
            .toList());
    assertEquals(List.of(-9L, 9L), across(drawing, 40));
  }

  /// The pier at 3/4 moves 2 stations, which takes the guide's step past station 40.
  @Test
  void marksALegThatWasLeftOutUnderTheGuideAsAnotherSupportsMoveLeavesIt() {
    BridgeSite site = swung("every = 10");
    site.bridge.put(
        "keep",
        List.of(
            new Box(new Position(33, 0, -30), new Position(47, 50, 30)),
            new Box(new Position(57, 0, -30), new Position(61, 50, 30))));
    Solution solution = site.solved();
    site.build(site.accept(solution));

    SolvedDrawing drawing = DrawnSolve.of(solution.data());

    assertEquals(List.of(-3L, 3L), across(drawing, 40));
    assertTrue(site.changes().containsKey(new Position(40, 60, 3)));
    assertFalse(site.changes().containsKey(new Position(40, 60, 9)));
  }

  /// A pier kept off station 40 moves back behind the guide's step, which is farther in.
  @Test
  void marksAMovedLegInTheColumnsThatItCovers() {
    BridgeSite site = swung("every = 10");
    site.bridge.put("keep", List.of(new Box(new Position(36, 0, -30), new Position(44, 50, 30))));

    SolvedDrawing drawing = drawn(site);

    assertEquals(
        List.of(40, 40),
        drawing.marks().stream()
            .filter(mark -> mark.station() == 35)
            .map(SolvedDrawing.Mark::planned)
            .toList());
    assertEquals(List.of(-3L, 3L), across(drawing, 35));
  }

  /// A gap has ground under it and no deck, and what is below on its two sides is told apart.
  @Test
  void givesNoDeckAndNoClearHeightAtTheStationsOfAGap() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    water(site, 5, 25);
    site.bridge.put("in_water", 1);
    site.bridge.put("gaps", List.of(Map.of("from", 10L, "to", 12L)));

    SolvedDrawing drawing = drawn(site);

    for (int station = 10; station <= 12; station++) {
      assertEquals(OptionalLong.empty(), height(drawing, "deck_top", station), "" + station);
      assertEquals(OptionalLong.empty(), height(drawing, "soffit", station), "" + station);
      assertEquals(OptionalLong.of(40), height(drawing, "ground", station), "" + station);
    }
    for (int station : new int[] {9, 13}) {
      assertEquals(OptionalLong.of(64), height(drawing, "deck_top", station), "" + station);
      assertEquals(OptionalLong.of(64), height(drawing, "soffit", station), "" + station);
    }
    List<SolvedDrawing.Band> water = bands(drawing, "water");
    assertEquals(List.of(5, 13), water.stream().map(SolvedDrawing.Band::first).toList());
    assertEquals(List.of(9, 25), water.stream().map(SolvedDrawing.Band::last).toList());
  }

  /// Two legs of a path that lie side by side, 3 stations apart, with the gap at the turn.
  @Test
  void keepsTheTwoSidesOfAGapApartWhereTheirColumnsTouch() {
    BridgeSite site = BridgeSite.straight("std_piers", 10);
    site.bridge.put(
        "path",
        List.of(
            new Position(0, 64, 0),
            new Position(10, 64, 0),
            new Position(10, 64, 1),
            new Position(0, 64, 1)));
    water(site, 9, 10);
    BridgeDesign design = site.design();
    // The last is at a station of the gap, as a guide or brace that crosses one is.
    var under = List.of(new Position(9, 64, 0), new Position(9, 64, 1), new Position(10, 64, 0));

    for (List<TypeRequest.Gap> gaps :
        List.of(List.<TypeRequest.Gap>of(), List.of(new TypeRequest.Gap(10, 11)))) {
      var drawing =
          new StructureDrawing(
              design.line(), gaps, design.world(), design.ground(), design.declared());
      List<SolvedDrawing.Band> bands = drawing.water(under, 6, 3);
      assertEquals(gaps.isEmpty() ? 1 : 2, bands.size(), bands.toString());
      assertTrue(bands.stream().noneMatch(band -> drawing.gapped(band.first())), bands.toString());
    }
  }

  /// On a slant the gap takes the columns that the deck's rule gives its stations, which are not
  /// all nearest to them.
  @Test
  void givesNoClearHeightInAColumnThatAGapTakesFromADeckOnASlant() {
    BridgeSite site = BridgeSite.straight("std_piers", 30);
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(30, 64, 13)));
    for (long x = -4; x <= 34; x++) {
      for (long z = -4; z <= 17; z++) {
        site.blocks.put(new Position(x, 41, z), "minecraft:water");
      }
    }
    BridgeDesign design = site.design();
    StructureLine line = design.line();
    var abreast =
        new Abreast(line.corners(), line.radii(), line.stations(), line.first(), line.last());
    var under = new ArrayList<Position>();
    for (long x = 0; x <= 30; x++) {
      for (long z = x * 13 / 30 - 2; z <= x * 13 / 30 + 2; z++) {
        int station = abreast.station(new Position(x, 0, z));
        if (station >= 10 && station <= 14) {
          under.add(new Position(x, 64, z));
        }
      }
    }
    var drawing =
        new StructureDrawing(
            line,
            List.of(new TypeRequest.Gap(10, 14)),
            design.world(),
            design.ground(),
            design.declared());

    assertFalse(under.isEmpty());
    assertEquals(List.of(), drawing.water(under, 6, 3));
  }

  @ParameterizedTest
  @ValueSource(strings = {"none", "start", "end", "both"})
  void drawsAFaceOnlyAtAnEndThatHasAnAbutment(String ends) {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.types =
        site.types.replace(
            "bridge_type std_piers {",
            "bridge_type std_piers {\n  abutments = " + ends + " floating = yes");

    SolvedDrawing drawing = drawn(site);

    var expected = new ArrayList<Long>();
    if (ends.equals("start") || ends.equals("both")) {
      expected.add(1L);
    }
    if (ends.equals("end") || ends.equals("both")) {
      expected.add(40L);
    }
    assertEquals(
        expected,
        drawing.lines().stream().map(line -> line.positions().getFirst().x()).sorted().toList());
    assertEquals(OptionalLong.of(64), height(drawing, "soffit", 0));
    assertEquals(OptionalLong.of(64), height(drawing, "soffit", 40));
  }

  /// The pier is 4 blocks across. A deck 3 wide leaves one of its columns beside the deck, and one
  /// 5 wide has them all under it.
  private static BridgeSite hanging(long width) {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.bridge.put("width", width);
    site.types =
        site.types
            .replace(
                "bridge_type std_piers {",
                "bridge_type std_piers {\n  abutments = none floating = yes")
            .replace("part = pier every", "bearing = none down = 4 part = pier every");
    return site;
  }

  /// A leg that ends in the air is marked down to its end, and the clear height over water is to
  /// that end, as the check counts it.
  @ParameterizedTest
  @ValueSource(longs = {3, 5})
  void countsTheEndOfALegInTheAirOverWater(long width) {
    BridgeSite site = hanging(width);
    water(site, 0, 40);

    SolvedDrawing drawing = drawn(site);

    long end = drawing.marks().stream().mapToLong(SolvedDrawing.Mark::lowest).min().orElseThrow();
    assertTrue(end > 42 && end < 64, "the legs end at " + end);
    SolvedDrawing.Band water = bands(drawing, "water").getFirst();
    assertEquals(end - 42, water.found());
    assertEquals(OptionalLong.of(40), height(drawing, "ground", 20));
  }

  @Test
  void countsNoClearHeightUnderALegThatEndsInTheWater() {
    BridgeSite site = hanging(3);
    for (long y = 41; y <= 61; y++) {
      water(site, 0, 40, y);
    }
    site.bridge.put("in_water", 1);
    site.settings.put("clear_over_water", 2L);

    SolvedDrawing drawing = drawn(site);

    assertEquals(60, drawing.marks().getFirst().lowest());
    assertEquals(2, bands(drawing, "water").getFirst().found());
  }

  /// A deck that lies on water asks for no room over it and has none.
  @Test
  void drawsAClearHeightOfNoneWhereNoneIsAsked() {
    BridgeSite site = BridgeSite.straight("plank", 40);
    site.types = site.types + "bridge_type plank { abutments = none floating = yes }\n";
    site.ground = (_, _) -> 62;
    water(site, 5, 25, 63);
    site.settings.put("clear_over_water", 0L);

    assertEquals(
        List.of(new SolvedDrawing.Band("water", Optional.empty(), 5, 25, 63, 0, 0)),
        drawn(site).bands());
  }

  /// Where the deck lies on the ground, the ground is the block under it.
  @Test
  void drawsTheGroundUnderADeckThatLiesOnIt() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x >= 10 && x <= 30 ? 63 : 40;

    SolvedDrawing drawing = drawn(site);

    for (int station = 10; station <= 30; station++) {
      assertEquals(OptionalLong.of(64), height(drawing, "soffit", station), "" + station);
      assertEquals(OptionalLong.of(63), height(drawing, "ground", station), "" + station);
    }
    assertEquals(List.of(), drawing.bands());
    assertTrue(
        drawing.marks().stream()
            .filter(mark -> mark.station() > 10 && mark.station() < 30)
            .allMatch(mark -> mark.outcome() == SolvedSupport.SKIPPED),
        drawing.marks().toString());
  }

  @Test
  void takesTheLinesHeightForTheGroundThatRisesOverTheDeck() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x >= 10 && x <= 30 ? 66 : 40;

    SolvedDrawing drawing = drawn(site);

    for (int station = 10; station <= 30; station++) {
      assertEquals(OptionalLong.of(64), height(drawing, "ground", station), "" + station);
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
