package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Bridge;
import urban_infrastructure.Fixtures;
import urban_infrastructure.HostSlots;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.SolvedSupport;

/// Parts at the places of a slot: what is read of the host, where the parts stand and what is
/// refused.
final class FixtureSlotTest {
  /// The spacing of the slot of [#wall].
  private static final int EVERY = 4;

  @Test
  void theSlotsOfABridgeAreReadFromItsSolvedFile() throws LoweringRefusal {
    HostSlots slots = HostSlots.read(bridge().solved().data());

    assertEquals(
        List.of("parapet_left", "parapet_right"),
        slots.slots().stream().map(slot -> slot.name().text()).sorted().toList());
    assertEquals(41, slots.points(0).size());
    assertTrue(slots.forms().getFirst() instanceof Form.Sweep);
  }

  @Test
  void aPartStandsOverEachPlaceOfASlotOnBothItsSides() throws LoweringRefusal {
    ByteBuffer arch = bridge().solved().data();
    HostSlots slots = HostSlots.read(arch.duplicate());
    var site = lamps(arch, "parapet");
    site.lamps.put("every", 8L);

    var solution = site.solved();
    List<Position> set = FixtureSite.set(site.read(solution), Fixtures.PART_TAG);

    var expected = new ArrayList<String>();
    for (int slot = 0; slot < 2; slot++) {
      for (SolvedSlotPoint point : slots.points(slot)) {
        if (point.station() % 8 == 0) {
          expected.add(point.at().x() + " " + point.at().z());
        }
      }
    }
    assertEquals(
        expected.stream().sorted().toList(),
        set.stream().map(at -> at.x() + " " + at.z()).sorted().toList());
    // The kit of this bridge draws no parapet, so each place is free and its part stands in it.
    for (Position at : set) {
      assertEquals(point(slots, at).y(), at.y(), at.toString());
    }
    assertTrue(solution.summary().startsWith("12 of 12 places take a part."), solution.summary());
  }

  @Test
  void aSlotNamedWithItsSideIsThatSideAlone() {
    var site = lamps(bridge().solved().data(), "parapet_left");

    List<Position> set = FixtureSite.set(site.solvedFile(), Fixtures.PART_TAG);

    assertEquals(41, set.size());
    assertEquals(1, set.stream().map(Position::z).distinct().count());
  }

  @Test
  void theStretchChoosesAmongThePlacesOfASlot() {
    var site = lamps(wall(List.of()), "rail");
    site.lamps.put("from", 6L);
    site.lamps.put("to", 20L);

    assertEquals(
        List.of(8L, 12L, 16L, 20L),
        FixtureSite.set(site.solvedFile(), Fixtures.PART_TAG).stream().map(Position::x).toList());
  }

  @Test
  void everyChoosesAmongThePlacesAndIsAMultipleOfTheSlotsSpacing() {
    var site = lamps(wall(List.of()), "rail");
    site.lamps.put("every", 12L);
    assertEquals(
        List.of(0L, 12L, 24L),
        FixtureSite.set(site.solvedFile(), Fixtures.PART_TAG).stream().map(Position::x).toList());

    site.lamps.put("every", 6L);
    Stopped stopped = site.stopped();

    assertEquals("every", member(stopped));
    assertTrue(stopped.summary().contains("a multiple of 4"), stopped.summary());
  }

  @Test
  void aPartRisesToTheFirstFreeCellOverTheHostAndIsSkippedPastThree() {
    var over = new ArrayList<Position>();
    // Over the point at 4, one block more of the host than the point itself. Over the one at 8,
    // three more, and at 12 two more.
    over.add(at(4, 42, 0));
    LongStream.rangeClosed(42, 44).forEach(y -> over.add(at(8, y, 0)));
    LongStream.rangeClosed(42, 43).forEach(y -> over.add(at(12, y, 0)));
    var site = lamps(wall(over), "rail");
    site.lamps.put("to", 12L);

    Solved solved = site.solvedFile();

    assertEquals(
        List.of(at(0, 42, 0), at(4, 43, 0), at(12, 44, 0)),
        FixtureSite.set(solved, Fixtures.PART_TAG));
    assertEquals(List.of("8 0 no_room"), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
  }

  @Test
  void aPartStandsOnACellOfTheHostThatIsStillWater() {
    var site = lamps(wall(List.of()), "rail");
    var water = new BlockState("minecraft:water", java.util.Map.of("level", "0"));
    LongStream.iterate(0, x -> x <= 24, x -> x + 4)
        .forEach(x -> site.states.put(at(x, 41, 0), water));

    Solved solved = site.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(7, FixtureSite.set(solved, Fixtures.PART_TAG).size());
  }

  @Test
  void aPartKeepsOutOfACellThatTheHostClears() {
    // Right over the wall at 4, and higher up at 8, where the mast would pass through.
    var cleared = List.of(at(4, 42, 0), at(8, 44, 0));
    var site = lamps(wall(List.of(), 0, cleared), "rail");
    site.lamps.put("part", "mast");
    cleared.forEach(at -> site.blocks.put(at, "minecraft:oak_leaves"));
    site.lamps.put("to", 8L);

    Solved solved = site.solvedFile();

    assertTrue(
        FixtureSite.set(solved, Fixtures.PART_TAG).stream().allMatch(at -> at.x() == 0),
        solved.cells().toString());
    assertEquals(
        List.of("4 0 overlaps_built", "8 0 overlaps_built"),
        FixtureSite.skips(solved, Fixtures.PART_ENTRY));
  }

  /// Lamps on a wall that takes down a block of its own where the first of them goes.
  private static FixtureSite onALoweredWall() {
    var given = at(4, 42, 0);
    var site = lamps(wall(List.of(), 0, List.of(given, at(9, 45, 0))), "rail");
    site.blocks.put(given, "minecraft:stone_bricks");
    site.lamps.put("to", 8L);
    return site;
  }

  @Test
  void aPartStandsInACellThatItsHostBuiltAndTakesDown() {
    var site = onALoweredWall();
    site.builders.put(at(4, 42, 0), new Builder(new Name("arch"), false));

    Solved solved = site.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertTrue(FixtureSite.set(solved, Fixtures.PART_TAG).contains(at(4, 42, 0)));
    assertEquals(List.of(List.of(at(4, 42, 0))), site.asked);
  }

  @Test
  void aPartKeepsOutOfACellThatItsHostClearsAndDidNotBuild() {
    var placed = onALoweredWall();
    var others = onALoweredWall();
    others.builders.put(at(4, 42, 0), new Builder(new Name("grade"), false));

    for (FixtureSite site : List.of(placed, others)) {
      assertEquals(
          List.of("4 0 overlaps_built"), FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY));
    }
  }

  @Test
  void solvesAgainWhereItsAcceptedPartStandsWhereItsHostStillDoes() {
    var site = onALoweredWall();
    site.builders.put(at(4, 42, 0), new Builder(new Name("arch"), false));
    site.accept(site.solved());

    // Nothing is built yet, so the host's block still stands where the accepted part goes.
    assertTrue(FixtureSite.set(site.solvedFile(), Fixtures.PART_TAG).contains(at(4, 42, 0)));
    // With the host back as it was, which keeps the block there, the part is no longer wanted
    // there.
    site.arch = wall(List.of(at(4, 42, 0)));
    site.solved();
  }

  @Test
  void stopsAtABlockOfAnotherElementInACellThatItsAcceptedPartClaims() {
    var site = onALoweredWall();
    var at = at(4, 42, 0);
    site.builders.put(at, new Builder(new Name("arch"), false));
    site.accept(site.solved());
    site.blocks.put(at, "minecraft:gold_block");
    site.builders.put(at, new Builder(new Name("posts"), false));

    assertTrue(site.stopped().summary().contains("minecraft:gold_block"));
  }

  @Test
  void aPartStaysInACellOfItsOwnThatItsHostComesToEmpty() {
    var site = lamps(wall(List.of()), "rail");
    site.lamps.put("to", 8L);
    site.build(site.solved());
    site.arch = wall(List.of(), 0, List.of(at(4, 42, 0)));

    assertEquals(List.of(), FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void aPartKeepsOutOfGroundThatItsHostTakesAway() {
    var given = at(4, 42, 0);
    var site = lamps(wall(List.of(), "minecraft:dirt", 0, List.of(given)), "rail");
    site.blocks.put(given, "minecraft:dirt");
    site.lamps.put("to", 8L);
    site.builders.put(given, new Builder(new Name("arch"), false));

    assertEquals(
        List.of("4 0 overlaps_built"), FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void aCellThatTheHostClearsCarriesNoPart() {
    var under = at(4, 40, -1);
    var wall =
        wall(List.of(), "minecraft:stone_bricks", 0, List.of(under), List.of("rail", "rail_left"));
    var site = lamps(wall, "rail_left");
    site.blocks.put(under, "minecraft:oak_log");
    site.lamps.put("to", 8L);

    assertEquals(
        List.of("4 1 no_bearing"), FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void aStretchThatIsNotOneOfTheHostsLineStops() {
    var empty = lamps(wall(List.of()), "rail");
    empty.lamps.put("from", 8L);
    empty.lamps.put("to", 8L);
    assertEquals("from", member(empty.stopped()));

    var past = lamps(wall(List.of()), "rail");
    past.lamps.put("to", 25L);
    assertEquals("to", member(past.stopped()));
  }

  @Test
  void positionsChooseTheStretchOfASlotsLineAsStationsDo() {
    var site = lamps(wall(List.of()), "rail");
    // Neither position is at the height of the host, and neither is on its line.
    site.lamps.put("from_at", List.of(6L, 99L, 3L));
    site.lamps.put("to_at", List.of(20L, 0L, -16L));

    Solution solution = site.solved();

    assertEquals(
        List.of(8L, 12L, 16L, 20L),
        FixtureSite.set(site.read(solution), Fixtures.PART_TAG).stream().map(Position::x).toList());
    assertTrue(
        solution.summary().contains(" Stations from positions: from_at 6, to_at 20."),
        solution.summary());
  }

  /// The line turns south at x 16 with a radius of 8. The last position, inside the turn, is
  /// nearest to the arc. Against the sharp corner it would be at station 10, as near as to the
  /// other leg.
  @Test
  void positionsAreResolvedAlongTheRoundedCornerOfASlotsLine() {
    var corners = List.of(at(0, 40, 0), at(16, 40, 0), at(16, 40, 16));
    var site = lamps(wall(corners, List.of(0L, 8L, 0L)), "rail");
    site.lamps.put("from_at", List.of(2L, 40L, 0L));
    site.lamps.put("to_at", List.of(10L, 40L, 6L));

    Solution solution = site.solved();

    assertTrue(
        solution.summary().contains(" Stations from positions: from_at 2, to_at 15."),
        solution.summary());
  }

  @Test
  void aPositionAtASlotStopsAtItsMember() {
    var far = lamps(wall(List.of()), "rail");
    far.lamps.put("to_at", List.of(20L, 40L, 17L));
    Stopped stopped = far.stopped();
    assertEquals("to_at", member(stopped));
    assertTrue(stopped.summary().contains("is 17 blocks from arch"), stopped.summary());

    var both = lamps(wall(List.of()), "rail");
    both.lamps.put("from", 6L);
    both.lamps.put("from_at", List.of(6L, 40L, 0L));
    assertEquals("from_at", member(both.stopped()));

    var reversed = lamps(wall(List.of()), "rail");
    reversed.lamps.put("from_at", List.of(20L, 40L, 0L));
    reversed.lamps.put("to", 6L);
    Stopped crossed = reversed.stopped();
    assertEquals("from_at", member(crossed));
    assertTrue(
        crossed.summary().contains("from_at resolves to station 20 and to is station 6."),
        crossed.summary());
  }

  @Test
  void aSlotThatTheHostLacksStopsWithTheSlotsItHas() {
    Stopped stopped = lamps(bridge().solved().data(), "rail").stopped();

    assertEquals("slot", member(stopped));
    assertTrue(
        stopped.summary().contains("Its slots are parapet_left, parapet_right."),
        stopped.summary());
  }

  @Test
  void aHostWithoutASolvedFileOfSlotsIsRefused() {
    Stopped road = lamps(null, "parapet", "road").stopped();
    assertEquals("slot", member(road));
    assertTrue(road.summary().contains("road, which has no slots"), road.summary());

    Stopped unsolved = lamps(null, "parapet").stopped();
    assertEquals("carries", member(unsolved));
    assertTrue(unsolved.summary().contains("arch, which is not solved"), unsolved.summary());
  }

  @Test
  void whatWouldSayWhereAPlaceIsIsRefusedBesideASlot() {
    for (var given :
        List.of(
            List.of("side", Fixtures.SIDE_LEFT),
            List.of("offset", 1L),
            List.of("radius", List.of()),
            List.of("max_grade", 1L))) {
      var site = lamps(wall(List.of()), "rail");
      site.lamps.put((String) given.get(0), given.get(1));

      assertEquals(given.get(0), member(site.stopped()));
    }

    var own = lamps(wall(List.of()), "rail");
    own.lamps.put("path", List.of(at(0, 40, 0), at(8, 40, 0)));
    assertEquals("slot", member(own.stopped()));

    var alone = FixtureSite.path(8);
    alone.lamps.put("slot", "rail");
    assertEquals("slot", member(alone.stopped()));
  }

  @Test
  void aBlockOfTheHostWithNothingToStandOnCarriesNoPart() {
    List<Position> over = List.of(at(4, 42, 0), at(8, 42, 0));
    var carpet = lamps(wall(over, "minecraft:white_carpet", 0, List.of()), "rail");
    var lantern = lamps(wall(over, "minecraft:lantern", 0, List.of()), "rail");

    assertEquals(
        List.of("4 0 no_bearing", "8 0 no_bearing"),
        FixtureSite.skips(carpet.solvedFile(), Fixtures.PART_ENTRY));
    assertEquals(List.of(), FixtureSite.skips(lantern.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void aSlotOfTheNameComesBeforeTheTwoSidesOfIt() {
    var both =
        wall(List.of(), "minecraft:stone_bricks", 0, List.of(), List.of("rail", "rail_left"));

    List<Position> set = FixtureSite.set(lamps(both, "rail").solvedFile(), Fixtures.PART_TAG);

    assertTrue(!set.isEmpty() && set.stream().allMatch(at -> at.z() == 0), set.toString());
  }

  @Test
  void thePlacesAreSavedWithTheirColumnsBesideTheLine() throws LoweringRefusal {
    var site = lamps(bridge().solved().data(), "parapet");
    site.lamps.put("every", 8L);

    List<SolvedSupport> saved = site.solvedFile().line().supports();

    assertEquals(
        List.of(SolvedSupport.LEFT, SolvedSupport.RIGHT),
        saved.stream().limit(2).map(SolvedSupport::side).toList());
    for (SolvedSupport place : saved) {
      assertEquals(place.side() == SolvedSupport.LEFT, place.left() < 0, place.planned() + "");
    }
  }

  @Test
  void airThatTheHostSetsLeavesThePlaceFree() {
    var site = lamps(wall(List.of(at(4, 42, 0)), "minecraft:air", 0, List.of()), "rail");

    List<Position> set = FixtureSite.set(site.solvedFile(), Fixtures.PART_TAG);

    assertTrue(set.contains(at(4, 42, 0)), set.toString());
  }

  @Test
  void groundIsNotGivenBackWhereTheHostNowBuilds() {
    var site = lamps(wall(List.of()), "rail");
    site.build(site.solved());

    site.arch =
        wall(
            LongStream.iterate(0, x -> x <= 24, x -> x + EVERY)
                .mapToObj(x -> at(x, 42, 0))
                .toList());
    site.hosted = "raised";
    var cells = site.solvedFile().cells();

    assertTrue(cells.stream().noneMatch(cell -> cell.at().y() == 42), cells.toString());
    assertTrue(cells.stream().anyMatch(cell -> cell.at().y() == 43), cells.toString());
  }

  @Test
  void aColumnOfAPlantEndsUnderTheHost() {
    var site = lamps(wall(List.of(at(0, 44, 0))), "rail");
    var cane = new BlockState("minecraft:sugar_cane", java.util.Map.of());
    for (long y = 42; y <= 44; y++) {
      site.states.put(at(0, y, 0), cane);
    }

    var removed =
        site.solvedFile().cells().stream()
            .filter(cell -> cell.part() == null)
            .map(SolvedCell::at)
            .toList();

    assertEquals(List.of(at(0, 43, 0)), removed);
  }

  @Test
  void aSolutionIsStaleOnceTheHostChanges() {
    var site = lamps(wall(List.of()), "rail");
    Solution solution = site.solved();
    site.read(solution);

    site.hosted = "moved";

    var refused = assertThrows(AssertionError.class, () -> site.read(solution));
    assertEquals("stale_solution", refused.getCause().getMessage());
  }

  @Test
  void partsFollowTheSlotOfAHostThatMoved() {
    var site = lamps(wall(List.of()), "rail");
    site.build(site.solved());

    site.arch = wall(List.of(), 5);
    site.hosted = "moved";
    Solved moved = site.build(site.solved());

    assertTrue(
        FixtureSite.set(moved, Fixtures.PART_TAG).stream().allMatch(at -> at.z() == 5),
        moved.cells().toString());
    assertEquals("minecraft:air", site.block(at(0, 42, 0)));
  }

  /// A std_piers bridge of 40 stations past its first over a valley.
  private static BridgeSite bridge() {
    return BridgeSite.straight("std_piers", 40).valley(40);
  }

  static FixtureSite lamps(ByteBuffer arch, String slot) {
    return lamps(arch, slot, "arch");
  }

  private static FixtureSite lamps(ByteBuffer arch, String slot, String host) {
    var site = FixtureSite.carrying(host);
    site.arch = arch;
    site.lamps.put("slot", slot);
    return site;
  }

  private static Position point(HostSlots slots, Position part) {
    for (int slot = 0; slot < slots.slots().size(); slot++) {
      for (SolvedSlotPoint point : slots.points(slot)) {
        if (point.at().x() == part.x() && point.at().z() == part.z()) {
          return point.at();
        }
      }
    }
    throw new AssertionError("no place under " + part);
  }

  static ByteBuffer wall(List<Position> more) {
    return wall(more, 0);
  }

  private static ByteBuffer wall(List<Position> more, long z) {
    return wall(more, z, List.of());
  }

  /// The solved file of a host that another component could write: a wall 2 high along 24 stations,
  /// a slot `rail` on top of it at every fourth, the cells of `more`, and the blocks of stone
  /// bricks that it takes away.
  static ByteBuffer wall(List<Position> more, long z, List<Position> cleared) {
    return wall(more, "minecraft:stone_bricks", z, cleared);
  }

  private static ByteBuffer wall(List<Position> more, String of, long z, List<Position> cleared) {
    return wall(more, of, z, cleared, List.of("rail"));
  }

  /// The wall along other corners, with these radii at them.
  private static ByteBuffer wall(List<Position> corners, List<Long> radii) {
    return wall(List.of(), "minecraft:stone_bricks", corners, radii, List.of(), List.of("rail"));
  }

  private static ByteBuffer wall(
      List<Position> more, String of, long z, List<Position> cleared, List<String> slots) {
    var corners = List.of(at(0, 40, z), at(24, 40, z));
    return wall(more, of, corners, List.of(0L, 0L), cleared, slots);
  }

  /// @param slots the names of the slots, the first on the wall and each other one block farther to
  ///   its left
  private static ByteBuffer wall(
      List<Position> more,
      String of,
      List<Position> corners,
      List<Long> radii,
      List<Position> cleared,
      List<String> slots) {
    var cellsOfLine = new Path(corners, radii, Path.Laying.WALKED).cells(0);
    var added = Part.of(Bridge.BODY, "wall", new BlockState(of, java.util.Map.of()));
    var stone =
        Part.of(Bridge.BODY, "wall", new BlockState("minecraft:stone_bricks", java.util.Map.of()));
    var name = new Name("wall");
    var sweep =
        new Form.Sweep(
            corners.stream().<Anchor>map(Anchor.At::new).toList(),
            radii,
            Path.Laying.WALKED,
            List.of(),
            IntStream.range(0, slots.size())
                .mapToObj(i -> new Slot(new Name(slots.get(i)), -i, 1, EVERY, Optional.of(name)))
                .toList(),
            List.of(
                new Key(
                    new Place.Station(0), List.of(new Section(0, 1, 1, stone, Optional.of(name))))),
            List.of());
    var rows = new ArrayList<List<SolvedSlotPoint>>();
    for (int i = 0; i < slots.size(); i++) {
      var points = new ArrayList<SolvedSlotPoint>();
      for (int station = 0; station < cellsOfLine.size(); station += EVERY) {
        Position cell = cellsOfLine.get(station).at();
        points.add(new SolvedSlotPoint(station, at(cell.x(), 41, cell.z() - i), Side.EAST));
      }
      rows.add(points);
    }
    int stations = cellsOfLine.size();
    var line = new SolvedLine(stations, 0, stations - 1, sweep, List.copyOf(rows), List.of());
    var cells = new ArrayList<SolvedCell>();
    more.forEach(at -> cells.add(new SolvedCell(at, null, added)));
    cleared.forEach(at -> cells.add(new SolvedCell(at, added.content(), null)));
    var inputs = new SolvedInputs(new Name("wall_of_another"), digest("wall"));
    return SolvedWriter.write(1, inputs, null, line, cells);
  }

  private static ByteBuffer digest(String of) {
    try {
      return ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(of.getBytes()));
    } catch (NoSuchAlgorithmException missing) {
      throw new AssertionError(missing);
    }
  }

  private static String member(Stopped stopped) {
    return stopped.stops().getFirst().subject().orElseThrow().member().text();
  }

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }
}
