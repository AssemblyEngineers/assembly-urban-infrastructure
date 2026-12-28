package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.IntPredicate;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Fixtures;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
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
  void theDefaultUsesRoadWithinAndKeepsTheSlotFacingWhereNeitherSideHasALane() {
    var lanes = lanes(-9, -8);
    lanes.removeIf(at -> at.x() == 8);
    var host = hostWithSlots(lanes, true);
    var omitted = atSlot(host, "arms");
    omitted.lamps.remove("faces");
    omitted.lamps.put("road_within", 3L);
    var shorter = atSlot(host, "arms");
    shorter.lamps.remove("faces");
    shorter.lamps.put("road_within", 2L);

    Solved solved = omitted.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(List.of("sign", "arms", "arms", "arms", "sign", "arms"), parts(solved));
    assertTrue(FixtureSite.set(solved, Fixtures.PART_TAG).contains(new Position(8, 45, -4)));
    assertTrue(parts(shorter.solvedFile()).stream().allMatch("arms"::equals));
    assertFalse(omitted.solved().summary().contains("road_within"));
    shorter.lamps.put("road_within", 0L);
    assertEquals("road_within", member((Stopped) shorter.solve()));
  }

  @Test
  void aHostWithAnEmptyLaneTableDefaultsToLineEvenWithADeck() {
    var site = atSlot(hostWithSlots(Set.of(), true), "sign");
    site.lamps.remove("faces");
    site.lamps.put("road_within", 0L);

    Solved solved = site.solvedFile();

    assertEquals(List.of(6L), boards(solved, 5));
    assertTrue(site.solved().summary().contains("road_within is not read"));
  }

  @Test
  void aBollardKeepsItsBlocksEvenWhenTheSlotIsInALane() {
    var host = hostWithSlots(lanes(-5, -5), true);
    var omitted = atSlot(host, "bollard");
    omitted.lamps.remove("faces");
    var line = atSlot(host, "bollard");
    line.lamps.put("faces", Fixtures.FACES_LINE);

    assertEquals(
        FixtureSite.set(line.solvedFile(), Fixtures.PART_TAG),
        FixtureSite.set(omitted.solvedFile(), Fixtures.PART_TAG));
    assertEquals(List.of(), FixtureSite.skips(omitted.solvedFile(), Fixtures.PART_ENTRY));
  }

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

  /// The side without a place asks for nothing, so its spacing does not bind `every` either.
  @Test
  void oneSideOfASlotMayHaveNoPlaceWhereTheOtherHasSome() {
    var slots =
        List.of(
            new Slot(new Name("lamps_left"), 0, 0, 8),
            new Slot(new Name("lamps_right"), 0, 0, 4, Optional.of(new Name("deck"))));
    List<List<SolvedSlotPoint>> points = List.of(List.of(), places(5));
    var road = file(line(slots, points, List.of(deck())));
    var all = atSlot(road, "bollard");
    var every = atSlot(road, "bollard");
    every.lamps.put("every", 4L);

    for (var site : List.of(all, every)) {
      assertEquals(
          List.of(5L, 5L, 5L),
          FixtureSite.set(site.solvedFile(), Fixtures.PART_TAG).stream().map(Position::z).toList());
    }
  }

  @Test
  void aPartThatFacesNothingStandsOnAWalkBesideTheLanesToo() {
    var site = beside("bollard", 13, lanes(-3, 3), 5);
    site.lamps.remove("faces");

    assertEquals(List.of(), FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void aHostFileWithCellsAndNoLineSaysNothingOfLanes() {
    var none = beside("sign", 5, null, 4);
    none.roadFile = null;
    var cells = beside("sign", 5, null, 4);
    var inputs = new SolvedInputs(new Name("road"), SolvedExample.digest(1));
    var deck = new SolvedCell(new Position(0, 40, 0), null, SolvedExample.DECK);
    cells.roadFile = SolvedWriter.write(1, inputs, null, null, List.of(deck));

    assertArrayEquals(bytes(none.solved().data()), bytes(cells.solved().data()));
  }

  @Test
  void aPartBesideALineStandsOnARaisedWalkBuiltOrNot() {
    var walks = walks(_ -> true, true);
    var unbuilt = onStreet(street(walks, lanes(-3, 3)), "sign");
    var built = onStreet(street(walks, lanes(-3, 3)), "sign");
    walks.forEach(cell -> built.put(cell.at(), cell.part().content()));

    Solved solved = unbuilt.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(42, lowest(solved));
    assertEquals(List.of(-4L), boards(solved, -5));
    assertEquals(List.of(4L), boards(solved, 5));
    assertArrayEquals(bytes(unbuilt.solved().data()), bytes(built.solved().data()));
  }

  /// The walks are flat and the ground lies under them, so nothing but the street's own blocks can
  /// carry a part before it is built.
  @Test
  void aPartOnAFlatWalkStandsOnTheStreetBuiltOrNot() {
    var walks = walks(_ -> true, false);
    var unbuilt = onStreet(street(walks, lanes(-3, 3)), "sign");
    var built = onStreet(street(walks, lanes(-3, 3)), "sign");
    var bare = onStreet(street(List.of(), lanes(-3, 3)), "sign");
    unbuilt.ground = (_, _) -> 39;
    built.ground = (_, _) -> 39;
    bare.ground = (_, _) -> 39;
    walks.forEach(cell -> built.put(cell.at(), cell.part().content()));

    assertEquals(List.of(), FixtureSite.skips(unbuilt.solvedFile(), Fixtures.PART_ENTRY));
    assertArrayEquals(bytes(unbuilt.solved().data()), bytes(built.solved().data()));
    assertEquals(
        "0 1 no_bearing", FixtureSite.skips(bare.solvedFile(), Fixtures.PART_ENTRY).getFirst());
  }

  /// A block of the host between two bollards, where no place of the row lies.
  @Test
  void aRunBesideALineKeepsOutOfTheHostsBlocksBuiltOrNot() {
    var cells = new ArrayList<SolvedCell>(walks(_ -> true, false));
    var post = new Position(4, 41, 5);
    cells.add(new SolvedCell(post, null, SolvedExample.RAIL));
    var unbuilt = onStreet(street(cells, lanes(-3, 3)), "bollard");
    var built = onStreet(street(cells, lanes(-3, 3)), "bollard");
    unbuilt.lamps.put("link", "cable");
    built.lamps.put("link", "cable");
    cells.forEach(cell -> built.put(cell.at(), cell.part().content()));

    List<String> skips = FixtureSite.skips(unbuilt.solvedFile(), Fixtures.RUN_ENTRY);

    assertEquals(1, skips.size(), skips.toString());
    assertTrue(skips.getFirst().endsWith("meets_block"), skips.toString());
    assertArrayEquals(bytes(unbuilt.solved().data()), bytes(built.solved().data()));
  }

  /// A block of the host where the board of one sign would be, four over its foot.
  @Test
  void anArmBesideALineKeepsOutOfTheHostsBlocksBuiltOrNot() {
    var cells = new ArrayList<SolvedCell>(walks(_ -> true, false));
    cells.add(new SolvedCell(new Position(8, 45, 4), null, SolvedExample.RAIL));
    var unbuilt = onStreet(street(cells, lanes(-3, 3)), "sign");
    var built = onStreet(street(cells, lanes(-3, 3)), "sign");
    cells.forEach(cell -> built.put(cell.at(), cell.part().content()));

    List<String> skips = FixtureSite.skips(unbuilt.solvedFile(), Fixtures.PART_ENTRY);

    assertEquals(1, skips.size(), skips.toString());
    assertTrue(skips.getFirst().endsWith("overlaps_built"), skips.toString());
    assertArrayEquals(bytes(unbuilt.solved().data()), bytes(built.solved().data()));
  }

  /// The host empties the cell where the board of one sign would be. A row on a flat walk has no
  /// place in a block of the host, and one on a raised walk has.
  @Test
  void whatAHostEmptiesCountsOnlyForARowWithAPlaceInItsBlocks() {
    var plant = new BlockState("minecraft:short_grass", Map.of());
    var flat = new ArrayList<SolvedCell>(walks(_ -> true, false));
    flat.add(new SolvedCell(new Position(8, 45, 4), plant, null));
    var raised = new ArrayList<SolvedCell>(walks(_ -> true, true));
    raised.add(new SolvedCell(new Position(8, 46, 4), plant, null));

    Solved onFlat = onStreet(street(flat, lanes(-3, 3)), "sign").solvedFile();
    Solved onRaised = onStreet(street(raised, lanes(-3, 3)), "sign").solvedFile();

    assertEquals(List.of(), FixtureSite.skips(onFlat, Fixtures.PART_ENTRY));
    List<String> skips = FixtureSite.skips(onRaised, Fixtures.PART_ENTRY);
    assertEquals(1, skips.size(), skips.toString());
    assertTrue(skips.getFirst().endsWith("overlaps_built"), skips.toString());
  }

  /// Another road wins the stations 12 to 23, so the street lays and saves nothing there.
  @Test
  void theFirstPlaceAfterABreakInARaisedWalkFacesTheLanesAndKeepsTheClearHeight() {
    IntPredicate kept = x -> x < 12 || x > 23;
    Set<Position> lanes = lanes(-3, 3);
    lanes.removeIf(column -> !kept.test((int) column.x()));
    ByteBuffer road = street(walks(kept, true), lanes);
    var sign = onStreet(road, "sign");
    var flag = onStreet(road, "flag");
    sign.lamps.put("to", 32L);
    flag.lamps.put("to", 32L);
    // A low board reaches over a lane only from the edge of the walk.
    flag.lamps.put("offset", 4L);

    Solved solved = sign.solvedFile();

    assertEquals(
        List.of("16 1 no_roadway_there", "16 2 no_roadway_there"),
        FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertTrue(
        FixtureSite.set(solved, Fixtures.PART_TAG)
            .containsAll(List.of(new Position(24, 46, -4), new Position(24, 46, 4))));
    assertTrue(
        FixtureSite.skips(flag.solvedFile(), Fixtures.PART_ENTRY)
            .containsAll(List.of("24 1 in_roadway", "24 2 in_roadway")));
  }

  /// A host that lays its deck cell by cell has no section for a slot to follow, and saves the
  /// places it worked out itself.
  @Test
  void aSlotThatFollowsNoSectionStandsItsPartsAsOneThatFollowsASection() {
    var followed = hostOfWalks(Optional.of(new Name("deck")));
    var unfollowed = hostOfWalks(Optional.empty());

    for (String part : List.of("sign", "flag")) {
      Solved one = atSlot(followed, part).solvedFile();
      Solved other = atSlot(unfollowed, part).solvedFile();

      assertEquals(
          FixtureSite.set(one, Fixtures.PART_TAG), FixtureSite.set(other, Fixtures.PART_TAG));
      assertEquals(
          FixtureSite.skips(one, Fixtures.PART_ENTRY),
          FixtureSite.skips(other, Fixtures.PART_ENTRY));
    }
    Solved signs = atSlot(unfollowed, "sign").solvedFile();
    assertEquals(42, lowest(signs));
    assertEquals(List.of(-3L), boards(signs, -4));
    assertEquals(List.of(3L), boards(signs, 4));
    assertEquals(
        "0 1 in_roadway",
        FixtureSite.skips(atSlot(unfollowed, "flag").solvedFile(), Fixtures.PART_ENTRY).getFirst());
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

  /// Parts on both sides of a street, over its walks, every 8 stations of the first 17.
  private static FixtureSite onStreet(ByteBuffer road, String part) {
    var site = beside(part, 13, null, 5);
    site.roadFile = road;
    return site;
  }

  /// The walks of a street, at z 4 to 6 on each side of its line: a block at height 40, and where
  /// raised, one more on it.
  ///
  /// @param laid the stations that have a walk
  private static List<SolvedCell> walks(IntPredicate laid, boolean raised) {
    var cells = new ArrayList<SolvedCell>();
    for (int x = 0; x <= LENGTH; x++) {
      for (int z = 4; z <= 6 && laid.test(x); z++) {
        for (int y = 40; y <= (raised ? 41 : 40); y++) {
          cells.add(new SolvedCell(new Position(x, y, -z), null, SolvedExample.RAIL));
          cells.add(new SolvedCell(new Position(x, y, z), null, SolvedExample.RAIL));
        }
      }
    }
    return cells;
  }

  /// A street as its solved file: cells beside a line that lays nothing, and its lanes.
  private static ByteBuffer street(List<SolvedCell> cells, Set<Position> lanes) {
    var line = line(List.of(), List.of(), List.of(new Key(new Place.Station(0), List.of())));
    return file(SolvedWriter.withLanes(line, lanes), cells);
  }

  /// A street with raised walks and a slot along each, whose places lie inside the upper block of
  /// the walk. The slots follow a section of one column on the line, or nothing, where that column
  /// is laid cell by cell.
  private static ByteBuffer hostOfWalks(Optional<Name> follows) {
    var slots =
        List.of("lamps_left", "lamps_right").stream()
            .map(name -> new Slot(new Name(name), 0, 0, 8, follows))
            .toList();
    var cells = new ArrayList<SolvedCell>(walks(_ -> true, true));
    if (follows.isEmpty()) {
      for (int x = 0; x <= LENGTH; x++) {
        cells.add(new SolvedCell(new Position(x, 40, 0), null, SolvedExample.DECK));
      }
    }
    Key key = follows.isPresent() ? deck() : new Key(new Place.Station(0), List.of());
    var line = line(slots, List.of(places(-4), places(4)), List.of(key));
    return file(SolvedWriter.withLanes(line, lanes(-3, 3)), cells);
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
    return file(line, List.of());
  }

  private static ByteBuffer file(SolvedLine line, List<SolvedCell> cells) {
    var inputs = new SolvedInputs(new Name("road"), SolvedExample.digest(1));
    return SolvedWriter.write(1, inputs, null, line, cells);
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

  private static long lowest(Solved solved) {
    return FixtureSite.set(solved, Fixtures.PART_TAG).stream()
        .mapToLong(Position::y)
        .min()
        .orElseThrow();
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
