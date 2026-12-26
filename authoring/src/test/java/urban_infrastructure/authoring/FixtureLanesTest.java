package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Fixtures;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSlotPoint;

/// Fixtures beside a host that saved its lanes, or a slot with no place left. The host runs along
/// +x at z 0, at height 40, and a sign reaches to its right, arms to both sides with the sign as
/// their `else`, and a bollard to neither.
final class FixtureLanesTest {
  private static final int LENGTH = 48;

  /// Where the board of a sign lies over its foot.
  private static final int TOP = 4;

  @Test
  void aLampOnASidewalkStandsAndFacesTheLanes() {
    var site = beside("sign", 13, lanes(-3, 3), 5);

    Solved solved = site.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(List.of(-4L), boards(solved, -5));
    assertEquals(List.of(4L), boards(solved, 5));
    // With no lanes said, the whole width is roadway, and the same lamps stand in it.
    assertEquals(
        List.of("0 1 in_roadway", "0 2 in_roadway"),
        FixtureSite.skips(beside("sign", 13, null, 5).solvedFile(), Fixtures.PART_ENTRY)
            .subList(0, 2));
  }

  @Test
  void aLampInALaneIsInTheRoadway() {
    var site = beside("bollard", 13, lanes(-3, 3), 3);

    assertEquals(
        List.of("0 1 in_roadway", "0 2 in_roadway"),
        FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY).subList(0, 2));
  }

  @Test
  void aTwoArmedLampOnAMedianReachesOverBothSides() {
    Set<Position> lanes = lanes(-8, -2);
    lanes.addAll(lanes(2, 8));
    var site = beside("arms", 21, lanes, 0);

    Solved solved = site.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(List.of("arms", "arms", "arms"), parts(solved));
    assertEquals(List.of(-1L, 1L), boards(solved, 0));
  }

  /// The line of the host is no road where its lanes leave it out, so a part on it that reaches to
  /// one side turns to the lanes beside it.
  @Test
  void aPartOnAMedianTurnsToTheNearerLanes() {
    Set<Position> lanes = lanes(-6, -4);
    lanes.addAll(lanes(2, 4));

    assertEquals(List.of(1L), boards(beside("sign", 13, lanes, 0).solvedFile(), 0));
  }

  /// Where the lanes leave the line out, a part beside it does not take the line for a road: one
  /// past the line from the only lanes turns to them, and one too far from them finds no road.
  @Test
  void aLineThatIsNoLaneIsNoRoadBesideAPart() {
    var solved = beside("sign", 25, lanes(8, 10), 5).solvedFile();

    assertEquals(List.of(6L), boards(solved, 5));
    assertEquals(List.of(), boards(solved, -5));
    assertEquals("0 1 no_roadway_there", FixtureSite.skips(solved, Fixtures.PART_ENTRY).getFirst());
  }

  @Test
  void anEmptyTableIsNoRoadwayAtAll() {
    var sign = beside("sign", 13, Set.of(), 0);
    var post = beside("bollard", 13, Set.of(), 0);

    assertEquals(
        "0 0 no_roadway_there",
        FixtureSite.skips(sign.solvedFile(), Fixtures.PART_ENTRY).getFirst());
    assertEquals(List.of(), FixtureSite.skips(post.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void aHostThatSaysNothingOfLanesKeepsTheRulesOfItsWholeWidth() {
    var none = beside("sign", 5, null, 4);
    none.roadFile = null;
    var unsolved = beside("sign", 5, null, 4);
    unsolved.roadFile = ByteBuffer.allocate(0);
    var another = beside("sign", 5, null, 4);
    another.roadFile = ByteBuffer.wrap("ROAD of another format".getBytes(StandardCharsets.UTF_8));
    var silent = beside("sign", 5, null, 4);

    byte[] expected = bytes(none.solved().data());

    for (var site : List.of(unsolved, another, silent)) {
      assertArrayEquals(expected, bytes(site.solved().data()));
    }
  }

  @Test
  void aSolvedFileOfTheHostThatCannotBeReadStops() {
    var site = beside("sign", 5, null, 4);
    site.roadFile = ByteBuffer.allocate(64).putInt(0, Solved.MAGIC);

    var stopped = (Stopped) site.solve();

    assertEquals("carries", member(stopped));
    assertTrue(
        stopped.summary().endsWith("cannot read the solved file of road. Solve road again."),
        stopped.summary());
  }

  @Test
  void aPartAtASlotFacesTheLanesOfTheHostAndNotItsDeck() {
    // Lanes past both slots, where the deck between them would turn each sign inward.
    Set<Position> lanes = lanes(-9, -7);
    lanes.addAll(lanes(7, 9));
    var site = atSlot(hostWithSlots(lanes, true), "sign");

    Solved solved = site.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(List.of(-6L), boards(solved, -5));
    assertEquals(List.of(6L), boards(solved, 5));
  }

  /// The columns of a slot's places are lanes where the host says so.
  @Test
  void aSlotInALaneIsInTheRoadway() {
    var site = atSlot(hostWithSlots(lanes(-5, -5), true), "bollard");
    site.lamps.put("faces", Fixtures.FACES_ROAD);

    List<String> skips = FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY);

    assertEquals("0 1 in_roadway", skips.getFirst());
    assertTrue(skips.stream().allMatch(skip -> skip.endsWith(" 1 in_roadway")), skips.toString());
  }

  @Test
  void aHostWithNoLanesHasNoRoadwayAtItsSlotsEither() {
    var site = atSlot(hostWithSlots(Set.of(), true), "sign");

    assertEquals(
        "0 1 no_roadway_there",
        FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY).getFirst());
  }

  @Test
  void oneSideOfASlotMayHaveNoPlaceWhereTheOtherHasSome() {
    var slots =
        List.of(
            new Slot(new Name("lamps_left"), 0, 0, 8),
            new Slot(new Name("lamps_right"), 0, 0, 8, Optional.of(new Name("deck"))));
    List<List<SolvedSlotPoint>> points = List.of(List.of(), places(5));
    var road = file(line(slots, points, List.of(deck())));
    var site = atSlot(road, "bollard");

    assertEquals(
        List.of(5L, 5L, 5L),
        FixtureSite.set(site.solvedFile(), Fixtures.PART_TAG).stream().map(Position::z).toList());
  }

  @Test
  void aSlotWithNoPlacesStopsAndSaysSo() {
    var site = atSlot(hostWithSlots(Set.of(), false), "bollard");

    var stopped = (Stopped) site.solve();

    assertEquals("slot", member(stopped));
    assertEquals(
        "The element lamps has no place for a part: slot lamps of road has no places.",
        stopped.summary());
  }

  @Test
  void aSlotThatAHostWithoutPlacesLacksIsStillUnknown() {
    var site = atSlot(hostWithSlots(Set.of(), false), "bollard");
    site.lamps.put("slot", "benches");

    var stopped = (Stopped) site.solve();

    assertTrue(
        stopped
            .summary()
            .endsWith(
                "names slot benches, which road does not have. Its slots are lamps_left,"
                    + " lamps_right."),
        stopped.summary());
  }

  /// Fixtures beside the host on both sides, or on its line with an offset of 0, every 8 stations
  /// of the first 17.
  ///
  /// @param lanes the lanes the host saves, or null where it says nothing of them
  private static FixtureSite beside(String part, long width, Set<Position> lanes, long offset) {
    var site = FixtureSite.carrying("road");
    site.road.put("width", width);
    var line = line(List.of(), List.of(), List.of(new Key(new Place.Station(0), List.of())));
    site.roadFile = file(lanes == null ? line : SolvedWriter.withLanes(line, lanes));
    site.lamps.put("part", part);
    site.lamps.put("faces", Fixtures.FACES_ROAD);
    if (offset > 0) {
      site.lamps.put("side", Fixtures.SIDE_BOTH);
      site.lamps.put("offset", offset);
    }
    site.lamps.put("every", 8L);
    site.lamps.put("to", 16L);
    return site;
  }

  private static FixtureSite atSlot(ByteBuffer road, String part) {
    var site = FixtureSite.carrying("road");
    site.roadFile = road;
    site.lamps.put("slot", "lamps");
    site.lamps.put("part", part);
    site.lamps.put("faces", Fixtures.FACES_ROAD);
    return site;
  }

  /// A host that lays no block, with a slot at z -5 and one at z 5.
  ///
  /// @param placed whether the slots have places, at every 8 stations, or none
  private static ByteBuffer hostWithSlots(Set<Position> lanes, boolean placed) {
    var follows = placed ? Optional.of(new Name("deck")) : Optional.<Name>empty();
    var slots =
        List.of("lamps_left", "lamps_right").stream()
            .map(name -> new Slot(new Name(name), 0, 0, 8, follows))
            .toList();
    List<List<SolvedSlotPoint>> points =
        List.of(List.of(), List.of()).stream().map(_ -> List.<SolvedSlotPoint>of()).toList();
    var key = new Key(new Place.Station(0), List.of());
    if (placed) {
      key = deck();
      points = List.of(places(-5), places(5));
    }
    return file(SolvedWriter.withLanes(line(slots, points, List.of(key)), lanes));
  }

  /// The key of the section that the placed slots follow.
  private static Key deck() {
    var deck = new Section(0, 0, 0, SolvedExample.DECK, Optional.of(new Name("deck")));
    return new Key(new Place.Station(0), List.of(deck));
  }

  private static List<SolvedSlotPoint> places(long z) {
    return List.of(0, 8, 16).stream()
        .map(x -> new SolvedSlotPoint(x, new Position(x, 41, z), Side.EAST))
        .toList();
  }

  private static SolvedLine line(
      List<Slot> slots, List<List<SolvedSlotPoint>> points, List<Key> keys) {
    List<Anchor> path =
        List.of(new Anchor.At(new Position(0, 40, 0)), new Anchor.At(new Position(LENGTH, 40, 0)));
    var sweep =
        new Form.Sweep(
            path, List.of(0L, 0L), Path.Laying.WALKED, List.of(), slots, keys, List.of());
    return new SolvedLine(LENGTH + 1, 0, LENGTH, sweep, points, List.of());
  }

  private static ByteBuffer file(SolvedLine line) {
    var inputs = new SolvedInputs(new Name("road"), SolvedExample.digest(1));
    return SolvedWriter.write(1, inputs, null, line, List.of());
  }

  /// The columns of the lanes from one z to another, along the whole host.
  private static Set<Position> lanes(int from, int to) {
    var columns = new LinkedHashSet<Position>();
    for (int z = from; z <= to; z++) {
      for (int x = 0; x <= LENGTH; x++) {
        columns.add(new Position(x, 40, z));
      }
    }
    return columns;
  }

  /// The z of each block that reaches from a post at a z, at its top.
  private static List<Long> boards(Solved solved, long post) {
    var found = new TreeSet<Long>();
    for (Position at : FixtureSite.set(solved, Fixtures.PART_TAG)) {
      if (at.y() > 40 + TOP && Math.abs(at.z() - post) == 1) {
        found.add(at.z());
      }
    }
    return List.copyOf(found);
  }

  private static List<String> parts(Solved solved) {
    return solved.line().supports().stream().map(record -> record.part()).toList();
  }

  private static String member(Stopped stopped) {
    return stopped.stops().getFirst().subject().orElseThrow().member().text();
  }

  private static byte[] bytes(ByteBuffer buffer) {
    var content = new byte[buffer.remaining()];
    buffer.duplicate().get(content);
    return content;
  }
}
