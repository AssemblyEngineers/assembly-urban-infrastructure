package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.LongStream;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Fixtures;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;

/// Parts along a line: where they stand, why a place gets none, and the runs between them.
final class FixtureSolverTest {
  @Test
  void partsStandEveryStretchOfTheLineFromItsStart() {
    var site = FixtureSite.path(48);
    site.lamps.put("every", 12L);

    Solved solved = site.solvedFile();

    assertEquals(
        List.of(at(0, 41, 0), at(12, 41, 0), at(24, 41, 0), at(36, 41, 0), at(48, 41, 0)),
        FixtureSite.set(solved, Fixtures.PART_TAG));
    assertEquals(5, solved.line().supports().size());
  }

  @Test
  void theSpacingIsTwentyFourWhenEveryIsLeftOut() {
    assertEquals(
        List.of(at(0, 41, 0), at(24, 41, 0), at(48, 41, 0)),
        FixtureSite.set(FixtureSite.path(48).solvedFile(), Fixtures.PART_TAG));
  }

  @Test
  void bothSidesStandTheOffsetFromTheLine() {
    var site = FixtureSite.path(24);
    site.lamps.put("side", Fixtures.SIDE_BOTH);
    site.lamps.put("offset", 2L);

    assertEquals(
        List.of(at(0, 41, -2), at(0, 41, 2), at(24, 41, -2), at(24, 41, 2)),
        FixtureSite.set(site.solvedFile(), Fixtures.PART_TAG));
  }

  @Test
  void leftIsTheLeftSeenAlongTheLine() {
    var site = FixtureSite.path(10);
    site.lamps.put("side", Fixtures.SIDE_LEFT);
    site.lamps.put("offset", 3L);

    assertEquals(List.of(at(0, 41, -3)), FixtureSite.set(site.solvedFile(), Fixtures.PART_TAG));
  }

  @Test
  void aPartTurnsItsForwardAlongTheLine() {
    var site = FixtureSite.path(10);
    site.lamps.put("path", List.of(at(0, 40, 0), at(0, 40, 10)));
    site.lamps.put("part", "nose");

    assertEquals(
        List.of(at(0, 41, 0), at(0, 41, 1)), FixtureSite.set(site.solvedFile(), Fixtures.PART_TAG));
  }

  @Test
  void aKeepBoxSkipsItsPlaceAndShiftsNoOther() {
    var site = FixtureSite.path(48);
    site.lamps.put("every", 12L);
    site.lamps.put("keep", List.of(new Box(at(22, 41, -1), at(25, 41, 1))));

    var solution = site.solved();
    Solved solved = site.read(solution);

    assertEquals(
        List.of(at(0, 41, 0), at(12, 41, 0), at(36, 41, 0), at(48, 41, 0)),
        FixtureSite.set(solved, Fixtures.PART_TAG));
    assertEquals(List.of("24 0 keep_box"), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertTrue(solution.summary().contains("Skipped: keep_box 1."), solution.summary());
  }

  @Test
  void eachPlaceThatCannotTakeItsPartSaysWhy() {
    var site = FixtureSite.path(56);
    site.lamps.put("every", 8L);
    site.protections.add(new Box(at(8, 41, 0), at(8, 41, 0)));
    site.ground = (x, _) -> x == 16 ? 39 : 40;
    site.blocks.put(at(24, 41, 0), "minecraft:water");
    site.blocks.put(at(32, 41, 0), "minecraft:oak_planks");
    site.blocks.put(at(40, 41, 0), "minecraft:oak_leaves");
    site.blocks.put(at(48, 40, 0), "minecraft:water");
    site.blocks.put(at(56, 40, 0), "minecraft:torch");

    Solved solved = site.solvedFile();

    assertEquals(List.of(at(0, 41, 0)), FixtureSite.set(solved, Fixtures.PART_TAG));
    assertEquals(
        List.of(
            "8 0 protected",
            "16 0 no_bearing",
            "24 0 in_water",
            "32 0 overlaps_built",
            "40 0 in_tree",
            "48 0 in_water",
            "56 0 no_bearing"),
        FixtureSite.skips(solved, Fixtures.PART_ENTRY));
  }

  @Test
  void aBlockThatIsWaterloggedCarriesAsADryOneDoes() {
    var wet = Map.of("waterlogged", "true");
    var slab = Map.of("waterlogged", "true", "type", "top");
    var stairs = Map.of("waterlogged", "true", "half", "top");
    var low = Map.of("waterlogged", "true", "type", "bottom");

    assertEquals(List.of(), skipsOn("stone_slab", slab));
    assertEquals(List.of(), skipsOn("oak_stairs", stairs));
    assertEquals(List.of(), skipsOn("chest", wet));
    assertEquals(List.of("24 0 no_bearing"), skipsOn("stone_slab", low));
    assertEquals(List.of("24 0 in_water"), skipsOn("water", Map.of()));
    assertEquals(List.of("24 0 in_water"), skipsOn("seagrass", Map.of()));
  }

  @Test
  void aPlaceWhoseUprootedPlantIsKeptIsSkippedAndTheRestStand() {
    var site = FixtureSite.path(48);
    site.states.put(at(24, 41, 0), plant("minecraft:tall_grass", "lower"));
    site.states.put(at(24, 42, 0), plant("minecraft:tall_grass", "upper"));
    site.lamps.put("keep", List.of(new Box(at(24, 42, 0), at(24, 42, 0))));

    Solved solved = site.solvedFile();

    assertEquals(List.of(at(0, 41, 0), at(48, 41, 0)), FixtureSite.set(solved, Fixtures.PART_TAG));
    assertEquals(List.of("24 0 keep_box"), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(List.of(), removed(solved));
  }

  @Test
  void aPlaceBesideTheLineAndOutsideTheSiteIsSkippedAndTheOthersStand() {
    var site = FixtureSite.path(48);
    site.lamps.put("path", List.of(at(0, 40, 62), at(48, 40, 62)));
    site.lamps.put("side", Fixtures.SIDE_BOTH);
    site.lamps.put("offset", 3L);

    Solved solved = site.solvedFile();

    assertEquals(
        List.of(at(0, 41, 59), at(24, 41, 59), at(48, 41, 59)),
        FixtureSite.set(solved, Fixtures.PART_TAG));
    assertEquals(
        List.of("0 2 outside_site", "24 2 outside_site", "48 2 outside_site"),
        FixtureSite.skips(solved, Fixtures.PART_ENTRY));
  }

  @Test
  void aSlantedLineSkipsOnlyThePlacesThatAreOutside() {
    var site = FixtureSite.path(48);
    site.lamps.put("path", List.of(at(0, 40, 36), at(48, 40, 60)));
    site.lamps.put("side", Fixtures.SIDE_RIGHT);
    site.lamps.put("offset", 8L);
    site.lamps.put("every", 12L);

    Solved solved = site.solvedFile();

    List<Position> set = FixtureSite.set(solved, Fixtures.PART_TAG);
    // The same line 40 blocks to the north, where the whole of the offset is inside.
    var north = FixtureSite.path(48);
    north.lamps.putAll(site.lamps);
    north.lamps.put("path", List.of(at(0, 40, -4), at(48, 40, 20)));
    List<Position> moved =
        FixtureSite.set(north.solvedFile(), Fixtures.PART_TAG).stream()
            .map(at -> at(at.x(), at.y(), at.z() + 40))
            .toList();
    assertEquals(moved.stream().filter(at -> at.z() <= 63).toList(), set);
    assertEquals(moved.size() - set.size(), FixtureSite.skips(solved, Fixtures.PART_ENTRY).size());
    assertTrue(!set.isEmpty() && set.size() < moved.size(), set + " of " + moved);
  }

  /// Two legs 4 blocks apart, so the right of the turn has no room for a line 8 blocks in.
  private static FixtureSite uTurn() {
    var site = FixtureSite.path(48);
    site.lamps.put("path", List.of(at(0, 40, 0), at(40, 40, 0), at(40, 40, 4), at(0, 40, 4)));
    site.lamps.put("radius", List.of(2L, 2L));
    site.lamps.put("side", Fixtures.SIDE_RIGHT);
    site.lamps.put("offset", 8L);
    return site;
  }

  @Test
  void aBendTooTightForTheOffsetLeavesThePlacesAwayFromItAsTheyWere() {
    var site = uTurn();

    Solved solved = site.solvedFile();

    // Stations 0 and 24 are on the first leg, and 48 and 72 run back along the second.
    // None of them is on a bend.
    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(
        List.of(at(0, 41, 8), at(24, 41, 8), at(12, 41, -4), at(36, 41, -4)),
        FixtureSite.set(solved, Fixtures.PART_TAG).stream()
            .sorted(java.util.Comparator.comparingLong(Position::z).reversed())
            .toList());
  }

  @Test
  void aTightBendLeavesThePlacesAtTheOtherBendsOfALongLineAsTheyWere() {
    var corners =
        List.of(
            at(3, 40, 3),
            at(12, 40, 3),
            at(12, 40, 14),
            at(28, 40, 14),
            at(28, 40, 28),
            at(24, 40, 28),
            at(24, 40, 22));
    var radii = List.of(0L, 0L, 0L, 2L, 2L);
    // The same line without the two bends at its end, which can be laid as a whole.
    Solved plain = bollards(corners.subList(0, 5), radii.subList(0, 3));
    Solved tight = bollards(corners, radii);

    // The posts at the first three bends and on the legs between them, 5 blocks from the line.
    List<Position> expected = northOfTheTurn(plain);
    assertEquals(expected, northOfTheTurn(tight));
    assertTrue(expected.stream().allMatch(at -> at.x() <= 23), expected.toString());
    assertTrue(
        FixtureSite.skips(tight, Fixtures.PART_ENTRY).stream()
            .anyMatch(skip -> skip.endsWith("tight_bend")));
  }

  @Test
  void saysWhyTheEngineCannotLowerTheParts() {
    var site = FixtureSite.path(12);
    site.refusal = List.of("unknown_block");

    String reason = site.stopped().summary();

    assertEquals("The fixtures lamps cannot be planned: unknown_block.", reason);
  }

  // Both lines run over their own track and have a bend too tight for the offset, so their places
  // are asked of pieces of them. The station asked about is in the middle of a straight run, where
  // the offset square off it is one cell, and only a piece that reaches the line's own end, or its
  // own start, has that run whole.

  @Test
  void nothingIsMissingFromAPieceWhereTheLineItselfEnds() {
    var corners =
        List.of(
            at(43, 40, -9),
            at(46, 40, -7),
            at(53, 40, 2),
            at(33, 40, 4),
            at(39, 40, 13),
            at(50, 40, 17),
            at(45, 40, 8));

    var posts = beside(corners, List.of(0L, 0L, 0L, 0L, 3L), Fixtures.SIDE_RIGHT, 7);

    assertEquals(at(43, 41, 21), posts.get(63));
  }

  @Test
  void nothingIsMissingFromAPieceWhereTheLineItselfStarts() {
    var corners =
        List.of(
            at(53, 40, 3),
            at(73, 40, 3),
            at(73, 40, -3),
            at(65, 40, -3),
            at(65, 40, 3),
            at(84, 40, 3),
            at(84, 40, 6));

    var posts = beside(corners, List.of(2L, 4L, 1L, 1L, 2L), Fixtures.SIDE_RIGHT, 8);

    assertEquals(at(65, 41, 11), posts.get(12));
  }

  /// The cell of the post at each station of a line, some blocks to a side.
  private static List<Position> beside(
      List<Position> corners, List<Long> radii, int side, long offset) {
    var site = FixtureSite.path(12);
    site.lamps.put("path", corners);
    site.lamps.put("radius", radii);
    site.lamps.put("side", side);
    site.lamps.put("offset", offset);
    site.lamps.put("every", 1L);
    return FixtureSpots.read(site.problem()).spots().stream().map(FixtureSpots.Spot::at).toList();
  }

  private static List<Position> northOfTheTurn(Solved solved) {
    return FixtureSite.set(solved, Fixtures.PART_TAG).stream().filter(at -> at.z() < 20).toList();
  }

  /// A post at each station of a line, five blocks to its right.
  private static Solved bollards(List<Position> corners, List<Long> radii) {
    var site = FixtureSite.path(12);
    site.lamps.put("path", corners);
    site.lamps.put("radius", radii);
    site.lamps.put("side", Fixtures.SIDE_RIGHT);
    site.lamps.put("offset", 5L);
    site.lamps.put("every", 1L);
    return site.solvedFile();
  }

  @Test
  void aPlaceOnABendTooTightForTheOffsetIsSkipped() {
    var site = uTurn();
    site.lamps.put("every", 2L);

    Solved solved = site.solvedFile();

    // Of the stations 0 to 84, those on the two rounded corners.
    assertEquals(
        List.of("40 2 tight_bend", "44 2 tight_bend"),
        FixtureSite.skips(solved, Fixtures.PART_ENTRY));
  }

  @Test
  void aSolveWithEveryPlaceOnATightBendStillSavesItsRecord() {
    var site = FixtureSite.carrying("road");
    site.road.put("line", List.of(at(0, 40, 0), at(40, 40, 0), at(40, 40, 4), at(0, 40, 4)));
    site.road.put("radius", List.of(2L, 2L));
    site.road.put("width", 3L);
    site.lamps.put("side", Fixtures.SIDE_RIGHT);
    site.lamps.put("offset", 8L);
    site.lamps.put("every", 40L);
    site.lamps.put("from", 39L);
    site.lamps.put("to", 41L);

    var solution = site.solved();

    assertTrue(solution.summary().startsWith("0 of 1 place takes a part."), solution.summary());
    assertEquals(
        List.of("40 2 tight_bend"), FixtureSite.skips(site.read(solution), Fixtures.PART_ENTRY));
  }

  @Test
  void twoRowsOfRunsThatTouchOnASlantAreBothLaid() {
    var site = FixtureSite.path(12);
    site.lamps.put("path", List.of(at(0, 40, 8), at(12, 40, 11)));
    site.lamps.put("every", 4L);
    site.lamps.put("side", Fixtures.SIDE_BOTH);
    site.lamps.put("offset", 1L);
    site.lamps.put("link", "cable");

    var solution = site.solved();

    assertTrue(
        solution.summary().startsWith("8 of 8 places take a part. Checked:"), solution.summary());
  }

  @Test
  void aBlockWithNothingToStandOnCarriesNoPart() {
    for (String block :
        List.of("air", "torch", "white_carpet", "rail", "cobweb", "lava", "grass")) {
      assertEquals(List.of("24 0 no_bearing"), skipsOn(block, Map.of()), block);
    }
    assertEquals(List.of("24 0 no_bearing"), skipsOn("farmland", Map.of()));
    assertEquals(List.of("24 0 no_bearing"), skipsOn("stone_slab", Map.of("type", "bottom")));
    assertEquals(List.of("24 0 no_bearing"), skipsOn("oak_stairs", Map.of("half", "bottom")));
    assertEquals(List.of("24 0 no_bearing"), skipsOn("piston", Map.of("facing", "up")));
  }

  @Test
  void aBlockThatNoRuleNamesCarriesAPart() {
    for (String block :
        List.of("barrel", "copper_grate", "chest", "oak_door", "lantern", "flower_pot")) {
      assertEquals(List.of(), skipsOn(block, Map.of()), block);
    }
    assertEquals(List.of(), skipsUnder(FixtureSite.path(48), "garden:crate"));
  }

  @Test
  void aBlockThatTheEngineHasAsGivingWayCarriesNoPart() {
    for (String block : List.of("garden:reeds", "garden:moss")) {
      var site = FixtureSite.path(48);
      site.replaceable.add(block);

      assertEquals(List.of("24 0 no_bearing"), skipsUnder(site, block), block);
    }
  }

  @Test
  void whereNothingHoldsTheCellsUpTheEngineHasNotSaidThatABlockGivesWay() {
    var site = FixtureSite.path(48);
    site.replaceable.add("garden:reeds");
    site.floating.add(at(24, 41, 0));

    assertEquals(List.of(), skipsUnder(site, "garden:reeds"));
  }

  @Test
  void aPartThatStandsKeepsItsPlaceOnceWhatWasBuiltHoldsItsCellsUp() {
    var site = FixtureSite.path(48);
    site.replaceable.add("garden:reeds");
    site.floating.add(at(24, 41, 0));
    site.states.put(at(24, 40, 0), new BlockState("garden:reeds", Map.of()));
    site.build(site.solved());
    site.floating.clear();
    site.queries.clear();

    Solved again = site.build(site.solved());

    assertEquals(List.of(), FixtureSite.skips(again, Fixtures.PART_ENTRY));
    assertEquals("minecraft:oak_fence", site.block(at(24, 41, 0)));
    assertEquals(List.of(), site.queries);
  }

  @Test
  void aPartThatStandsStaysWhenTheBlockUnderItIsSwappedForOneThatGivesWay() {
    var site = FixtureSite.path(48);
    site.states.put(at(24, 40, 0), new BlockState("minecraft:barrel", Map.of()));
    site.build(site.solved());
    site.replaceable.add("garden:reeds");

    assertEquals(List.of(), skipsUnder(site, "garden:reeds"));
  }

  @Test
  void aSavedFileThatIsDamagedSaysNothingOfWhereAPartStands() {
    var site = FixtureSite.path(48);
    site.states.put(at(24, 40, 0), new BlockState("minecraft:barrel", Map.of()));
    site.build(site.solved());
    site.replaceable.add("garden:reeds");
    // The checksum at the file's end no longer fits, and all before it still reads.
    ByteBuffer saved = site.files.get("solved");
    var damaged = ByteBuffer.allocate(saved.remaining()).put(saved.duplicate()).flip();
    damaged.put(damaged.limit() - 1, (byte) (damaged.get(damaged.limit() - 1) + 1));
    site.files.put("solved", damaged);

    assertEquals(List.of("24 0 no_bearing"), skipsUnder(site, "garden:reeds"));
  }

  @Test
  void aRunThatStoodOverABlockDoesNotCountAsAPartThatStoodThere() {
    var site = FixtureSite.path(48);
    site.replaceable.add("garden:reeds");
    site.states.put(at(24, 40, 0), new BlockState("garden:reeds", Map.of()));
    site.lamps.put("every", 48L);
    site.lamps.put("link", "cable");
    site.build(site.solved());
    assertEquals("minecraft:iron_bars", site.block(at(24, 41, 0)));
    site.lamps.put("every", 24L);
    site.lamps.remove("link");

    assertEquals(
        List.of("24 0 no_bearing"),
        FixtureSite.skips(site.build(site.solved()), Fixtures.PART_ENTRY));
  }

  @Test
  void theEngineIsAskedAgainWhereAPartStandsNoLonger() {
    var site = FixtureSite.path(48);
    site.states.put(at(24, 41, 0), new BlockState("minecraft:grass", Map.of()));
    site.build(site.solved());
    site.put(at(24, 41, 0), new BlockState("minecraft:air", Map.of()));
    site.replaceable.add("garden:reeds");

    assertEquals(List.of("24 0 no_bearing"), skipsUnder(site, "garden:reeds"));
  }

  @Test
  void onlyTheSandItselfSaysThatABlockGivesWay() {
    var site = FixtureSite.path(48);
    site.alsoLeft.add(at(10, 41, 0));

    assertEquals(List.of(), skipsUnder(site, "minecraft:barrel"));
  }

  @Test
  void eachLowestBlockOfAPartIsJudgedForItself() {
    var site = FixtureSite.path(48);
    site.lamps.put("part", "nose");
    site.paintedAt.put(new Position(1, 0, 0), "minecraft:torch");
    site.states.put(at(25, 40, 0), new BlockState("minecraft:chest", Map.of()));

    assertEquals(
        List.of("24 0 no_bearing"), FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void aRegistryWithoutSandHasNothingAsked() {
    var site = FixtureSite.path(48);
    site.unlisted.add("minecraft:sand");

    assertEquals(List.of(), skipsUnder(site, "minecraft:barrel"));
    assertEquals(List.of(), site.queries);
  }

  @Test
  void theEngineIsAskedOfNoCellOutsideTheSite() {
    var site = FixtureSite.path(48);
    site.lamps.put("path", List.of(at(0, 127, 0), at(48, 127, 0)));
    site.states.put(at(24, 127, 0), new BlockState("minecraft:barrel", Map.of()));

    site.solved();

    assertEquals(List.of(), site.queries);
  }

  @Test
  void concretePowderCarriesAPartWhereItRestsOnSomething() {
    var powder = "minecraft:gray_concrete_powder";
    var hung = FixtureSite.path(48);
    hung.states.put(at(24, 39, 0), new BlockState("minecraft:air", Map.of()));
    var soft = FixtureSite.path(48);
    soft.replaceable.add("garden:reeds");
    soft.states.put(at(24, 39, 0), new BlockState("garden:reeds", Map.of()));

    assertEquals(List.of(), skipsUnder(FixtureSite.path(48), powder));
    assertEquals(List.of("24 0 no_bearing"), skipsUnder(hung, powder));
    assertEquals(List.of("24 0 no_bearing"), skipsUnder(soft, powder));
  }

  @Test
  void theEngineIsAskedOfNoBlockThatIsListed() {
    var site = FixtureSite.path(48);

    skipsUnder(site, "minecraft:stone_bricks");

    assertEquals(List.of(), site.queries);
  }

  @Test
  void theEngineIsAskedWithSandOverABlockThatIsNotListed() {
    var site = FixtureSite.path(48);

    skipsUnder(site, "minecraft:barrel");

    var sand = new BlockState("minecraft:sand", Map.of());
    assertTrue(site.queries.contains(Map.of(at(24, 41, 0), sand)), site.queries.toString());
  }

  @Test
  void aPartWhoseFootNeedsTheBlockUnderItIsSkippedWhereThatHasNoFullTop() {
    var onBarrel = FixtureSite.path(48);
    onBarrel.painted = "minecraft:torch";
    var onChest = FixtureSite.path(48);
    onChest.painted = "minecraft:torch";

    assertEquals(List.of(), skipsUnder(onBarrel, "minecraft:barrel"));
    assertEquals(List.of("24 0 no_bearing"), skipsUnder(onChest, "minecraft:chest"));
  }

  @Test
  void aBlockThatPeopleBuildWithCarriesAPart() {
    for (String block :
        List.of(
            "stone_bricks",
            "oak_planks",
            "bricks",
            "white_concrete",
            "terracotta",
            "white_terracotta",
            "white_wool",
            "iron_block",
            "snow_block",
            "oak_log",
            "crimson_stem",
            "glass",
            "white_stained_glass",
            "sandstone",
            "polished_andesite",
            "deepslate_tiles",
            "quartz_pillar",
            "glowstone",
            "sea_lantern",
            "smooth_stone",
            "stone_brick_wall",
            "oak_fence",
            "gray_stained_glass_pane",
            "iron_bars",
            "bedrock",
            "obsidian")) {
      assertEquals(List.of(), skipsOn(block, Map.of()), block);
    }
    assertEquals(List.of(), skipsOn("stone_slab", Map.of("type", "top")));
    assertEquals(List.of(), skipsOn("stone_slab", Map.of("type", "double")));
    assertEquals(List.of(), skipsOn("oak_stairs", Map.of("half", "top")));
  }

  /// The skips of bollards along a line with a block of the world under its middle one.
  private static List<String> skipsUnder(FixtureSite site, String block) {
    site.states.put(at(24, 40, 0), new BlockState(block, Map.of()));
    return FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY);
  }

  private static List<String> skipsOn(String block, Map<String, String> properties) {
    var site = FixtureSite.path(48);
    site.states.put(at(24, 40, 0), new BlockState("minecraft:" + block, properties));
    return FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY);
  }

  /// Bollards along a line with a block of soil in the cell of the middle one, and on the soil a
  /// block that only it holds.
  private static FixtureSite onTheSoil(String block) {
    var site = FixtureSite.path(48);
    site.blocks.put(at(24, 41, 0), "minecraft:dirt");
    site.blocks.put(at(24, 42, 0), "minecraft:" + block);
    site.hung.put(at(24, 42, 0), List.of(at(24, 41, 0)));
    return site;
  }

  @Test
  void aPartDoesNotTakeWhatABuiltBlockStandsOn() {
    for (String block : List.of("torch", "rail", "wheat", "stone_button", "ladder", "vine")) {
      assertEquals(
          List.of("24 0 holds_block"),
          FixtureSite.skips(onTheSoil(block).solvedFile(), Fixtures.PART_ENTRY),
          block);
    }
  }

  @Test
  void aPartDoesNotTakeWhatABlockHangsOnByItsSide() {
    for (var hung :
        List.of(
            new BlockState("minecraft:wall_torch", Map.of("facing", "south")),
            new BlockState("minecraft:ladder", Map.of("facing", "south")),
            new BlockState("minecraft:oak_wall_sign", Map.of("facing", "south")),
            new BlockState("minecraft:lever", Map.of("face", "wall", "facing", "south")))) {
      var site = FixtureSite.path(48);
      site.blocks.put(at(24, 41, 0), "minecraft:dirt");
      site.states.put(at(24, 41, 1), hung);
      assertEquals(
          List.of("24 0 holds_block"),
          FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY),
          hung.block());
    }
  }

  @Test
  void aBlockThatHangsOnAnotherSideLeavesThePartItsPlace() {
    for (var beside :
        List.of(
            new BlockState("minecraft:wall_torch", Map.of("facing", "north")),
            new BlockState("minecraft:lever", Map.of("face", "floor", "facing", "south")),
            new BlockState("minecraft:stone_bricks", Map.of()))) {
      var site = FixtureSite.path(48);
      site.blocks.put(at(24, 41, 0), "minecraft:dirt");
      site.states.put(at(24, 41, 1), beside);
      assertEquals(
          List.of(), FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY), beside.toString());
    }
  }

  @Test
  void aPartDoesNotHoldWhatTheElementBuiltItself() {
    var site = FixtureSite.path(48);
    site.build(site.solved());
    // One block down, each bollard takes the ground that its old post stands on.
    site.lamps.put("path", List.of(at(0, 39, 0), at(48, 39, 0)));
    for (long x = 0; x <= 48; x += 24) {
      site.hung.put(at(x, 41, 0), List.of(at(x, 40, 0)));
    }

    assertEquals(List.of(), FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void aChangedPartOnALoweredSlopeDoesNotHoldWhatTheElementBuiltItself() {
    var site = FixtureSite.path(48);
    site.ground = (x, z) -> 40 + x / 24;
    site.lamps.put("path", List.of(at(0, 40, 0), at(48, 42, 0)));
    var built = site.build(site.solved());
    for (Position post : FixtureSite.set(built, Fixtures.PART_TAG)) {
      site.hung.put(post, List.of(at(post.x(), post.y() - 1, post.z())));
    }
    site.lamps.put("path", List.of(at(0, 39, 0), at(48, 41, 0)));
    site.lamps.put("part", "mast");

    assertEquals(List.of(), FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void aPlantThatWouldBeLeftWithNothingToHoldItIsCleared() {
    var site = FixtureSite.path(48);
    site.blocks.put(at(24, 41, 0), "minecraft:stone");
    site.blocks.put(at(24, 39, 0), "minecraft:hanging_roots");
    site.blocks.put(at(24, 40, 0), "minecraft:stone");
    site.hung.put(at(24, 39, 0), List.of(at(24, 41, 0)));

    Solved solved = site.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(List.of("39 minecraft:hanging_roots"), removed(solved));
  }

  @Test
  void aBlockPutOnABuiltPartDoesNotTakeItsPlaceAway() {
    var site = FixtureSite.path(48);
    site.blocks.put(at(24, 41, 0), "minecraft:dirt");
    site.build(site.solved());
    site.blocks.put(at(24, 42, 0), "minecraft:torch");
    site.hung.put(at(24, 42, 0), List.of(at(24, 41, 0)));

    assertEquals(List.of(), FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY));
  }

  /// A line of bollards that is built, with blocks on two of them, and then moved aside.
  private static FixtureSite movedFromUnder(String block, long... posts) {
    FixtureSite site = FixtureSite.path(48);
    site.build(site.solved());
    for (long x : posts) {
      site.put(at(x, 42, 0), new BlockState(block, Map.of()));
      site.hung.put(at(x, 42, 0), List.of(at(x, 41, 0)));
    }
    site.lamps.put("path", List.of(at(0, 40, 10), at(48, 40, 10)));
    return site;
  }

  /// The block that a solved file puts at a cell, or `none` where it clears the cell, or nothing
  /// where it has no cell there.
  private static Optional<String> writes(Solved solved, Position at) {
    return solved.cells().stream()
        .filter(cell -> cell.at().equals(at))
        .findFirst()
        .map(cell -> cell.part() == null ? "none" : cell.part().content().block());
  }

  @Test
  void aBlockOnAPartThatMovesAwayIsCountedAndLeftToThePlan() {
    FixtureSite site = movedFromUnder("minecraft:torch", 24);

    Solution moved = site.solved();

    assertTrue(
        moved
            .summary()
            .endsWith(
                " 1 block that is not its own would lose what holds it here, the minecraft:torch at"
                    + " [24, 42, 0]. The plan judges it."),
        moved.summary());
    Solved solved = site.read(moved);
    assertEquals(Optional.empty(), writes(solved, at(24, 42, 0)));
    assertEquals(Optional.of("none"), writes(solved, at(24, 41, 0)));
  }

  @Test
  void theFirstBlockAlongXIsNamed() {
    FixtureSite site = movedFromUnder("minecraft:torch", 48, 0);

    String summary = site.solved().summary();

    assertTrue(
        summary.endsWith(
            " 2 blocks that are not its own would lose what holds them here, the first the"
                + " minecraft:torch at [0, 42, 0]. The plan judges them."),
        summary);
  }

  @Test
  void snowOnAPartThatMovesAwayGoesThoughTheEngineReportsNone() {
    FixtureSite site = movedFromUnder("minecraft:snow", 24);
    site.hung.clear();

    Solved solved = site.read(site.solved());

    assertEquals(Optional.of("none"), writes(solved, at(24, 42, 0)));
  }

  @Test
  void snowOnAPartInACellThatTheHostClearsIsTheHostsToSeeTo() {
    Position over = at(0, 43, 0);
    FixtureSite site = movedWithItsWall(over);
    site.put(over, new BlockState("minecraft:snow", Map.of()));

    Solved solved = site.solvedFile();

    assertEquals(Optional.empty(), writes(solved, over));
  }

  @Test
  void snowOnAPartWhereTheHostLaysItsBlockIsTheHostsToSeeTo() {
    Position over = at(0, 43, 0);
    FixtureSite site = movedWithItsWall();
    site.put(over, new BlockState("minecraft:snow", Map.of()));
    site.arch = FixtureSlotTest.wall(List.of(over), 1, List.of());

    Solved solved = site.solvedFile();

    assertEquals(Optional.empty(), writes(solved, over));
  }

  @Test
  void theEngineIsAskedWithTheSnowOfAPartGone() {
    FixtureSite site = movedFromUnder("minecraft:snow", 24);
    site.hung.clear();
    site.put(at(24, 43, 0), new BlockState("minecraft:torch", Map.of()));
    site.hung.put(at(24, 43, 0), List.of(at(24, 42, 0)));

    String summary = site.solved().summary();

    assertTrue(summary.contains(" 1 block that is not its own "), summary);
  }

  @Test
  void snowInAKeepBoxOverAPartThatMovesAwayGoesWithIt() {
    FixtureSite site = movedFromUnder("minecraft:snow", 24);
    site.hung.clear();
    site.lamps.put("keep", List.of(new Box(at(24, 42, 0), at(24, 42, 0))));

    Solved solved = site.read(site.solved());

    assertEquals(Optional.of("none"), writes(solved, at(24, 42, 0)));
  }

  @Test
  void aKeepBoxOverPartsTakesThemWithTheSnowThatLiesOnThemBesideABank() {
    FixtureSite site = FixtureSite.path(48);
    site.build(site.solved());
    site.put(at(24, 42, 0), new BlockState("minecraft:snow", Map.of()));
    site.put(at(24, 42, 1), new BlockState("minecraft:dirt", Map.of()));
    site.lamps.put("keep", List.of(new Box(at(0, 41, 0), at(48, 42, 0))));

    Solved solved = site.solvedFile();

    assertEquals(Optional.of("none"), writes(solved, at(24, 41, 0)));
    assertEquals(Optional.of("none"), writes(solved, at(24, 42, 0)));
  }

  @Test
  void snowInAProtectionOverAPartThatMovesAwayStays() {
    FixtureSite site = movedFromUnder("minecraft:snow", 24);
    site.hung.clear();
    site.protections.add(new Box(at(24, 42, 0), at(24, 42, 0)));

    Solved solved = site.read(site.solved());

    assertEquals(Optional.empty(), writes(solved, at(24, 42, 0)));
  }

  @Test
  void aVineOnAPartThatMovesAwayGoesThoughItTouchesAnotherBlock() {
    FixtureSite site = FixtureSite.path(48);
    site.build(site.solved());
    var vine = at(24, 41, 1);
    site.put(vine, new BlockState("minecraft:vine", Map.of("north", "true")));
    site.put(at(24, 41, 2), new BlockState("minecraft:bricks", Map.of()));
    site.lamps.put("path", List.of(at(0, 40, 10), at(48, 40, 10)));

    Solved solved = site.solvedFile();

    assertEquals(Optional.of("none"), writes(solved, vine));
  }

  @Test
  void seagrassAndKelpOverAPartThatMovesAwayGoAndLeaveTheirWater() {
    FixtureSite site = FixtureSite.path(48);
    site.build(site.solved());
    var water = new BlockState("minecraft:water", Map.of("level", "0"));
    for (long x : new long[] {0, 24}) {
      for (long y = 41; y <= 43; y++) {
        for (long z : new long[] {-1, 1}) {
          site.put(at(x, y, z), water);
        }
        site.put(at(x - 1, y, 0), water);
        site.put(at(x + 1, y, 0), water);
      }
    }
    site.put(at(0, 42, 0), new BlockState("minecraft:seagrass", Map.of()));
    site.put(at(0, 43, 0), water);
    site.put(at(24, 42, 0), new BlockState("minecraft:kelp_plant", Map.of()));
    site.put(at(24, 43, 0), new BlockState("minecraft:kelp", Map.of("age", "25")));
    site.lamps.put("path", List.of(at(0, 40, 10), at(48, 40, 10)));

    Solved solved = site.solvedFile();

    assertEquals(Optional.of("minecraft:water"), writes(solved, at(0, 42, 0)));
    assertEquals(Optional.of("minecraft:water"), writes(solved, at(24, 42, 0)));
    assertEquals(Optional.of("minecraft:water"), writes(solved, at(24, 43, 0)));
  }

  @Test
  void seagrassOverAPartThatIsSunkInTheGroundGoesWhereTheGroundWas() {
    FixtureSite site = FixtureSite.path(48);
    site.lamps.put("path", List.of(at(0, 39, 0), at(48, 39, 0)));
    var seagrass = at(24, 41, 0);
    var water = new BlockState("minecraft:water", Map.of("level", "0"));
    for (Position beside : List.of(at(23, 41, 0), at(25, 41, 0), at(24, 41, 1), at(24, 41, -1))) {
      site.put(beside, water);
    }
    site.put(seagrass, new BlockState("minecraft:seagrass", Map.of()));

    Solved solved = site.solvedFile();

    assertEquals(Optional.of("minecraft:water"), writes(solved, seagrass));
  }

  @Test
  void plantsOnGroundThatRestsOnWhatGoesGoWithThem() {
    FixtureSite site = movedFromUnder("minecraft:dirt", 24);
    site.put(at(24, 43, 0), new BlockState("minecraft:snow", Map.of()));

    Solved solved = site.read(site.solved());

    assertEquals(Optional.of("none"), writes(solved, at(24, 43, 0)));
  }

  @Test
  void snowOnACellThatOnlyTheHostTakesIsTheHostsToSeeTo() {
    Position other = at(1, 43, 0);
    FixtureSite site = movedWithItsWall(other);
    site.put(at(1, 44, 0), new BlockState("minecraft:snow", Map.of()));

    Solved solved = site.solvedFile();

    assertEquals(Optional.empty(), writes(solved, at(1, 44, 0)));
  }

  @Test
  void snowThatRestsOnAPartThatMovesAwayGoesWithIt() {
    FixtureSite site = movedFromUnder("minecraft:snow", 24);

    Solution moved = site.solved();

    assertFalse(moved.summary().contains("what holds"), moved.summary());
    assertEquals(Optional.of("none"), writes(site.read(moved), at(24, 42, 0)));
  }

  @Test
  void naturalBlocksThatHangTogetherWithABuiltOneStayWithIt() {
    FixtureSite site = movedFromUnder("minecraft:dirt", 24);
    // Held by the dirt alone, so it is found only once the dirt has been.
    site.put(at(24, 43, 0), new BlockState("minecraft:torch", Map.of()));
    site.hung.put(at(24, 43, 0), List.of(at(24, 42, 0)));

    Solution moved = site.solved();

    assertTrue(moved.summary().contains(" 2 blocks that are not its own "), moved.summary());
    Solved solved = site.read(moved);
    assertEquals(Optional.empty(), writes(solved, at(24, 42, 0)));
    assertEquals(Optional.empty(), writes(solved, at(24, 43, 0)));
  }

  @Test
  void snowOnAPartThatGoesGoesThoughABuiltBlockStandsBesideIt() {
    FixtureSite site = movedFromUnder("minecraft:snow", 24);
    site.put(at(23, 42, 0), new BlockState("minecraft:torch", Map.of()));
    site.hung.put(at(23, 42, 0), List.of(at(24, 41, 0)));

    Solution moved = site.solved();

    assertTrue(moved.summary().contains(" 1 block that is not its own "), moved.summary());
    Solved solved = site.read(moved);
    assertEquals(Optional.of("none"), writes(solved, at(24, 42, 0)));
    assertEquals(Optional.empty(), writes(solved, at(23, 42, 0)));
  }

  @Test
  void soilThatOnlySnowThatGoesJoinedToABuiltBlockGoesToo() {
    FixtureSite site = movedFromUnder("minecraft:snow", 24);
    site.put(at(23, 42, 0), new BlockState("minecraft:torch", Map.of()));
    site.hung.put(at(23, 42, 0), List.of(at(24, 41, 0)));
    site.put(at(25, 42, 0), new BlockState("minecraft:dirt", Map.of()));
    site.hung.put(at(25, 42, 0), List.of(at(24, 41, 0)));

    Solution moved = site.solved();

    assertTrue(moved.summary().contains(" 1 block that is not its own "), moved.summary());
    assertEquals(Optional.of("none"), writes(site.read(moved), at(25, 42, 0)));
  }

  @Test
  void aPlantWhoseSoilStaysStaysWithIt() {
    FixtureSite site = movedFromUnder("minecraft:dirt", 24);
    site.put(at(24, 43, 0), new BlockState("minecraft:poppy", Map.of()));
    site.hung.put(at(24, 43, 0), List.of(at(24, 42, 0)));
    site.put(at(23, 42, 0), new BlockState("minecraft:torch", Map.of()));
    site.hung.put(at(23, 42, 0), List.of(at(24, 41, 0)));

    Solution moved = site.solved();

    assertTrue(moved.summary().contains(" 3 blocks that are not its own "), moved.summary());
    assertEquals(Optional.empty(), writes(site.read(moved), at(24, 43, 0)));
  }

  @Test
  void theFirstBlockThatStaysIsNamedWhereSnowOfAnEarlierPieceGoes() {
    FixtureSite site = movedFromUnder("minecraft:snow", 24);
    // The snow on the post at x 24 has a torch beside it at x 25, and another torch stands apart.
    for (Position at : List.of(at(25, 42, 0), at(24, 41, 1))) {
      site.put(at, new BlockState("minecraft:torch", Map.of()));
      site.hung.put(at, List.of(at(24, 41, 0)));
    }

    String summary = site.solved().summary();

    assertTrue(summary.contains(" the first the minecraft:torch at [24, 41, 1]."), summary);
  }

  @Test
  void aRowOfSnowGoesThoughOnlyItsFarEndTouchesThePart() {
    FixtureSite site = movedFromUnder("minecraft:snow", 24);
    site.put(at(23, 42, 0), new BlockState("minecraft:snow", Map.of()));
    site.hung.put(at(23, 42, 0), List.of(at(24, 41, 0)));

    Solved solved = site.solvedFile();

    assertEquals(Optional.of("none"), writes(solved, at(23, 42, 0)));
  }

  @Test
  void leavesAndVinesOnAPartThatMovesAwayAreNotTaken() {
    FixtureSite site = movedFromUnder("minecraft:oak_leaves", 24);
    site.put(at(0, 42, 0), new BlockState("minecraft:vine", Map.of()));
    site.hung.put(at(0, 42, 0), List.of(at(0, 41, 0)));

    Solution moved = site.solved();

    assertTrue(moved.summary().contains(" 2 blocks that are not its own "), moved.summary());
    Solved solved = site.read(moved);
    assertEquals(Optional.empty(), writes(solved, at(24, 42, 0)));
    assertEquals(Optional.empty(), writes(solved, at(0, 42, 0)));
  }

  @Test
  void snowGoesWhereAPlantComesBackUnderIt() {
    var site = FixtureSite.path(48);
    site.blocks.put(at(24, 41, 0), "minecraft:short_grass");
    site.build(site.solved());
    site.lamps.put("path", List.of(at(0, 40, 10), at(48, 40, 10)));
    site.put(at(24, 42, 0), new BlockState("minecraft:snow", Map.of()));
    site.put(at(23, 42, 0), new BlockState("minecraft:torch", Map.of()));
    // The fake takes any block that is put as one that holds, so both hang on another post.
    site.hung.put(at(24, 42, 0), List.of(at(48, 41, 0)));
    site.hung.put(at(23, 42, 0), List.of(at(48, 41, 0)));

    Solved solved = site.solvedFile();

    assertEquals(Optional.of("minecraft:short_grass"), writes(solved, at(24, 41, 0)));
    assertEquals(Optional.of("none"), writes(solved, at(24, 42, 0)));
  }

  @Test
  void snowBesideAPartThatStoodOnSnowGoesWhereNeitherCanStand() {
    var site = FixtureSite.path(48);
    site.blocks.put(at(24, 41, 0), "minecraft:snow");
    site.build(site.solved());
    site.lamps.put("path", List.of(at(0, 40, 10), at(48, 40, 10)));
    site.put(at(23, 41, 0), new BlockState("minecraft:snow", Map.of()));
    site.hung.put(at(23, 41, 0), List.of(at(48, 41, 0)));
    site.hung.put(at(24, 41, 0), List.of(at(48, 41, 0)));

    Solved solved = site.solvedFile();

    assertEquals(Optional.of("none"), writes(solved, at(24, 41, 0)));
    assertEquals(Optional.of("none"), writes(solved, at(23, 41, 0)));
  }

  @Test
  void snowUnderEveryPartStaysAwayWhereTheHostTakesWhatHeldIt() {
    FixtureSite site = FixtureSlotTest.lamps(FixtureSlotTest.wall(List.of()), "rail");
    var coping = new ArrayList<Position>();
    for (long x = 0; x <= 24; x += 4) {
      coping.add(at(x, 41, 0));
      site.put(at(x, 42, 0), new BlockState("minecraft:snow", Map.of()));
    }
    site.build(site.solved());
    site.arch = FixtureSlotTest.wall(List.of(), 1, coping);
    for (Position at : coping) {
      site.hung.put(at(at.x(), 42, 0), List.of(at));
    }

    Solved solved = site.solvedFile();

    assertEquals(Optional.of("none"), writes(solved, at(0, 42, 0)));
  }

  @Test
  void aBlockThatNoPartThatGoesTouchesIsLeftToWhoeverTakesItsSupport() {
    FixtureSite site = movedFromUnder("minecraft:snow", 24);
    site.put(at(24, 50, 0), new BlockState("minecraft:snow", Map.of()));
    site.hung.put(at(24, 50, 0), List.of(at(24, 41, 0)));

    Solved solved = site.read(site.solved());

    assertEquals(Optional.empty(), writes(solved, at(24, 50, 0)));
  }

  @Test
  void aCellOfItsOwnNewPartIsNeverCounted() {
    FixtureSite site = movedFromUnder("minecraft:torch");
    site.lamps.put("path", List.of(at(0, 40, 1), at(48, 40, 1)));
    site.hung.put(at(0, 41, 1), List.of(at(24, 41, 0)));

    String summary = site.solved().summary();

    assertFalse(summary.contains("what holds"), summary);
  }

  @Test
  void aBlockThatItsNewPartWillHoldIsNotCounted() {
    FixtureSite site = movedFromUnder("minecraft:torch", 24);
    site.hung.put(at(24, 42, 0), List.of(at(24, 41, 0), at(24, 41, 1)));
    site.lamps.put("path", List.of(at(0, 40, 1), at(48, 40, 1)));

    String summary = site.solved().summary();

    assertFalse(summary.contains("what holds"), summary);
  }

  /// Lamps on the rail of a wall that is built, with a torch on the first of them, and the wall
  /// then written one block aside, taking some cells away.
  private static FixtureSite movedWithItsWall(Position... cleared) {
    FixtureSite site = FixtureSlotTest.lamps(FixtureSlotTest.wall(List.of()), "rail");
    site.build(site.solved());
    site.put(at(0, 43, 0), new BlockState("minecraft:torch", Map.of()));
    site.arch = FixtureSlotTest.wall(List.of(), 1, List.of(cleared));
    return site;
  }

  @Test
  void aBlockThatTheHostsNewBlockWillHoldIsNotCounted() {
    FixtureSite site = movedWithItsWall();
    site.hung.put(at(0, 43, 0), List.of(at(0, 42, 0), at(0, 41, 1)));

    String summary = site.solved().summary();

    assertFalse(summary.contains("what holds"), summary);
  }

  @Test
  void theHostsOwnBlocksAreNotTheFixturesToCount() {
    FixtureSite site = movedWithItsWall();
    // A host that another component writes may leave its own block on nothing, beside a lamp.
    site.arch = FixtureSlotTest.wall(List.of(at(0, 42, -1)), 1, List.of());
    site.hung.put(at(0, 42, -1), List.of(at(0, 42, 0)));

    String summary = site.solved().summary();

    assertFalse(summary.contains("what holds"), summary);
  }

  @Test
  void aBlockThatTheHostTakesTheOtherSupportOfIsCounted() {
    Position other = at(1, 43, 0);
    FixtureSite site = movedWithItsWall(other);
    site.put(other, new BlockState("minecraft:dirt", Map.of()));
    site.hung.put(at(0, 43, 0), List.of(at(0, 42, 0), other));

    String summary = site.solved().summary();

    assertTrue(summary.contains(" 1 block that is not its own "), summary);
  }

  @Test
  void theWaterThatFillsACellThatAPartLeavesHoldsWhatStoodOnIt() {
    FixtureSite site = movedFromUnder("minecraft:torch", 24);
    for (Position beside : List.of(at(23, 41, 0), at(25, 41, 0), at(24, 41, 1), at(24, 41, -1))) {
      site.put(beside, new BlockState("minecraft:water", Map.of("level", "0")));
    }

    Solution moved = site.solved();

    assertFalse(moved.summary().contains("what holds"), moved.summary());
    assertEquals(Optional.of("minecraft:water"), writes(site.read(moved), at(24, 41, 0)));
  }

  @Test
  void naturalBlocksPiledPastTheDeclaredBoxGoWithTheirPart() {
    FixtureSite site = movedFromUnder("minecraft:dirt", 24);
    for (long y = 43; y <= 47; y++) {
      site.put(at(24, y, 0), new BlockState("minecraft:dirt", Map.of()));
      site.hung.put(at(24, y, 0), List.of(at(24, y - 1, 0)));
    }

    Solved solved = site.solvedFile();

    assertEquals(Optional.of("none"), writes(solved, at(24, 47, 0)));
  }

  @Test
  void groundGivenBackThatCannotStandStaysAway() {
    var site = FixtureSite.path(48);
    site.states.put(at(0, 41, 0), plant("minecraft:tall_grass", "lower"));
    site.states.put(at(0, 42, 0), plant("minecraft:tall_grass", "upper"));
    site.build(site.solved());
    site.lamps.put("path", List.of(at(0, 40, 10), at(48, 40, 10)));
    // The grass would come back over a post that goes.
    site.hung.put(at(0, 41, 0), List.of(at(48, 41, 0)));
    site.hung.put(at(0, 42, 0), List.of(at(48, 41, 0)));

    Solution moved = site.solved();

    assertFalse(moved.summary().contains("what holds"), moved.summary());
    Solved solved = site.read(moved);
    assertEquals(Optional.of("none"), writes(solved, at(0, 41, 0)));
  }

  @Test
  void asksWithTheGroundThatItGivesBack() {
    var site = FixtureSite.path(48);
    site.states.put(at(0, 41, 0), plant("minecraft:tall_grass", "lower"));
    site.states.put(at(0, 42, 0), plant("minecraft:tall_grass", "upper"));
    site.build(site.solved());
    site.lamps.put("path", List.of(at(0, 40, 10), at(48, 40, 10)));
    site.queries.clear();

    site.solved();

    Map<Position, BlockState> last = site.queries.getLast();
    assertTrue(last.containsKey(at(0, 41, 0)) && last.containsKey(at(0, 42, 0)), last.toString());
  }

  @Test
  void nothingIsAskedOfWhatTheHostTakesWhereNoPartGoes() {
    FixtureSite site = movedWithItsWall();
    site.arch = FixtureSlotTest.wall(List.of(), 0, List.of(at(5, 41, 3)));
    site.queries.clear();

    site.solved();

    assertEquals(List.of(), site.queries);
  }

  @Test
  void nothingIsAskedOfWhatIsLeftWhereNoPartGoes() {
    FixtureSite site = movedFromUnder("minecraft:torch", 24);
    site.lamps.put("path", List.of(at(0, 40, 0), at(48, 40, 0)));
    site.queries.clear();

    site.solved();

    assertEquals(List.of(), site.queries);
  }

  @Test
  void aRunLeavesAPartFromTheTopNearestToTheNext() {
    var site = FixtureSite.path(16);
    site.lamps.put("part", "pylon");
    site.lamps.put("every", 8L);
    site.lamps.put("link", "cable");

    List<Position> run = FixtureSite.set(site.solvedFile(), Fixtures.LINK_TAG);

    // The arms reach to both sides of the line, and the run stays on it.
    assertTrue(!run.isEmpty() && run.stream().allMatch(at -> at.z() == 0), run.toString());
  }

  @Test
  void theDeclaredBoxReachesAnArmThatPointsAcrossTheWorld() {
    var site = FixtureSite.path(24);
    site.lamps.put("path", List.of(at(0, 40, 0), at(0, 40, 24)));
    site.lamps.put("part", "jib");

    // The line runs south, so the jib's arm points along z.
    List<Position> set = FixtureSite.set(site.solvedFile(), Fixtures.PART_TAG);

    // The last place is at the end of the line, so only the part's own reach takes the box past it.
    assertTrue(set.contains(at(0, 43, 28)), set.toString());
  }

  @Test
  void aPartThatReachesPastTheSiteIsSkipped() {
    var site = FixtureSite.path(10);
    site.lamps.put("path", List.of(at(181, 40, 0), at(191, 40, 0)));
    site.lamps.put("part", "nose");
    site.lamps.put("every", 10L);

    Solved solved = site.solvedFile();

    assertEquals(
        List.of(at(181, 41, 0), at(182, 41, 0)), FixtureSite.set(solved, Fixtures.PART_TAG));
    assertEquals(List.of("10 0 outside_site"), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
  }

  @Test
  void aPartWithAPieceOverNothingStopsAtTheCheck() {
    var site = FixtureSite.path(10);
    site.lamps.put("part", "float");

    String summary = site.stopped().summary();

    assertTrue(summary.contains("fail the check parts_stand."), summary);
  }

  @Test
  void aPartStandsOnABuiltBlock() {
    var site = FixtureSite.path(10);
    site.blocks.put(at(0, 41, 0), "minecraft:stone_bricks");
    site.lamps.put("path", List.of(at(0, 41, 0), at(10, 41, 0)));

    assertEquals(List.of(at(0, 42, 0)), FixtureSite.set(site.solvedFile(), Fixtures.PART_TAG));
  }

  @Test
  void aPartDoesNotStandInTheRoadwayOfTheRoadItFollows() {
    var site = FixtureSite.carrying("road");
    site.lamps.put("side", Fixtures.SIDE_BOTH);
    site.lamps.put("offset", 2L);

    Solved solved = site.solvedFile();

    assertEquals(List.of(), FixtureSite.set(solved, Fixtures.PART_TAG));
    assertEquals(6, FixtureSite.skips(solved, Fixtures.PART_ENTRY).size());
    assertEquals("0 1 in_roadway", FixtureSite.skips(solved, Fixtures.PART_ENTRY).getFirst());
  }

  @Test
  void partsBesideARoadFollowItsLineOverTheStretch() {
    var site = FixtureSite.carrying("road");
    site.lamps.put("side", Fixtures.SIDE_RIGHT);
    site.lamps.put("offset", 3L);
    site.lamps.put("every", 10L);
    site.lamps.put("from", 5L);
    site.lamps.put("to", 30L);

    assertEquals(
        List.of(at(10, 41, 3), at(20, 41, 3), at(30, 41, 3)),
        FixtureSite.set(site.solvedFile(), Fixtures.PART_TAG));
  }

  @Test
  void ofTwoPartsThatWouldOverlapTheFirstStands() {
    var site = FixtureSite.path(3);
    site.lamps.put("part", "nose");
    site.lamps.put("every", 1L);

    Solved solved = site.solvedFile();

    assertEquals(
        List.of(at(0, 41, 0), at(1, 41, 0), at(2, 41, 0), at(3, 41, 0)),
        FixtureSite.set(solved, Fixtures.PART_TAG));
    assertEquals(
        List.of("1 0 overlaps_part", "3 0 overlaps_part"),
        FixtureSite.skips(solved, Fixtures.PART_ENTRY));
  }

  @Test
  void aRunHangsBetweenTheTopsOfNeighboringParts() {
    var site = masts(64, 32);

    Solved solved = site.solvedFile();
    List<Position> run = FixtureSite.set(solved, Fixtures.LINK_TAG);
    List<Position> first = run.stream().filter(cell -> cell.x() < 32).toList();

    // Two blocks of sag for 32 blocks, level with each top where it meets the mast.
    assertEquals(44, first.stream().mapToLong(Position::y).min().orElseThrow());
    assertEquals(List.of(at(1, 46, 0)), first.stream().filter(cell -> cell.x() == 1).toList());
    assertEquals(List.of(at(31, 46, 0)), first.stream().filter(cell -> cell.x() == 31).toList());
    assertEquals(
        LongStream.rangeClosed(1, 31).boxed().toList(),
        first.stream().map(Position::x).distinct().toList());
    assertTrue(joined(first), "the cells of a run share faces");
    assertEquals(run.size(), 2 * first.size());
  }

  @Test
  void theSagIsAtMostThreeBlocks() {
    var site = masts(80, 80);

    assertEquals(
        43,
        FixtureSite.set(site.solvedFile(), Fixtures.LINK_TAG).stream()
            .mapToLong(Position::y)
            .min()
            .orElseThrow());
  }

  @Test
  void noRunPassesASkippedSpot() {
    var site = masts(48, 16);
    site.lamps.put("keep", List.of(new Box(at(16, 41, 0), at(16, 41, 0))));

    Solved solved = site.solvedFile();

    assertTrue(
        FixtureSite.set(solved, Fixtures.LINK_TAG).stream()
            .allMatch(cell -> cell.x() > 32 && cell.x() < 48));
    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.RUN_ENTRY));
  }

  @Test
  void aRunThatWouldMeetABlockIsStraight() {
    var site = masts(32, 32);
    site.blocks.put(at(16, 44, 0), "minecraft:stone");

    List<Position> run = FixtureSite.set(site.solvedFile(), Fixtures.LINK_TAG);

    assertEquals(31, run.size());
    assertTrue(run.stream().allMatch(cell -> cell.y() == 46), run.toString());
  }

  @Test
  void aRunThatMeetsABlockBothWaysIsLeftOutAndRecorded() {
    var site = masts(32, 32);
    site.blocks.put(at(16, 44, 0), "minecraft:stone");
    site.blocks.put(at(16, 46, 0), "minecraft:stone");

    var solution = site.solved();
    Solved solved = site.read(solution);

    assertEquals(List.of(), FixtureSite.set(solved, Fixtures.LINK_TAG));
    assertEquals(List.of("0 0 meets_block"), FixtureSite.skips(solved, Fixtures.RUN_ENTRY));
    assertTrue(solution.summary().contains("Runs left out: meets_block 1."), solution.summary());
  }

  @Test
  void aRunKeepsOutOfAKeepBox() {
    var site = masts(32, 32);
    site.lamps.put("keep", List.of(new Box(at(16, 43, 0), at(16, 47, 0))));

    Solved solved = site.solvedFile();

    assertEquals(List.of(), FixtureSite.set(solved, Fixtures.LINK_TAG));
    assertEquals(List.of("0 0 keep_box"), FixtureSite.skips(solved, Fixtures.RUN_ENTRY));
  }

  @Test
  void aRunDoesNotSagThroughAPart() {
    var site = masts(48, 48);
    site.lamps.put("part", "jib");

    List<Position> run = FixtureSite.set(site.solvedFile(), Fixtures.LINK_TAG);

    assertEquals(47, run.size());
    assertTrue(run.stream().allMatch(cell -> cell.y() == 44), run.toString());
  }

  @Test
  void aRunMeetsPartsThatTouchAtTheirFeet() {
    var site = masts(4, 2);
    site.lamps.put("part", "shoe");

    assertEquals(
        List.of(at(1, 42, 0), at(3, 42, 0)), FixtureSite.set(site.solvedFile(), Fixtures.LINK_TAG));
  }

  @Test
  void partsThatMoveGiveBackWhatTheyCovered() {
    var site = FixtureSite.path(24);
    site.build(site.solved());
    assertEquals("minecraft:oak_fence", site.block(at(24, 41, 0)));
    site.lamps.put("path", List.of(at(0, 40, 4), at(24, 40, 4)));

    Solved moved = site.build(site.solved());

    assertEquals(List.of(at(0, 41, 4), at(24, 41, 4)), FixtureSite.set(moved, Fixtures.PART_TAG));
    assertEquals("minecraft:air", site.block(at(0, 41, 0)));
    assertEquals("minecraft:air", site.block(at(24, 41, 0)));
    // Built parts are the element's own, so a solve over them places them again.
    assertEquals(
        List.of(at(0, 41, 4), at(24, 41, 4)),
        FixtureSite.set(site.solvedFile(), Fixtures.PART_TAG));
  }

  @Test
  void aPlantOfTwoBlocksGoesWholeWhenAPartTakesOneHalf() {
    var site = FixtureSite.path(10);
    site.states.put(at(0, 41, 0), plant("minecraft:tall_grass", "lower"));
    site.states.put(at(0, 42, 0), plant("minecraft:tall_grass", "upper"));

    Solved solved = site.solvedFile();

    assertEquals(List.of(at(0, 41, 0)), FixtureSite.set(solved, Fixtures.PART_TAG));
    assertEquals(List.of("42 minecraft:tall_grass"), removed(solved));
  }

  @Test
  void theLowerHalfOfAPlantGoesWhenAnArmTakesTheUpperOne() {
    var site = FixtureSite.path(10);
    site.lamps.put("part", "pylon");
    site.blocks.put(at(0, 41, 1), "minecraft:stone");
    site.states.put(at(0, 42, 1), plant("minecraft:tall_grass", "lower"));
    site.states.put(at(0, 43, 1), plant("minecraft:tall_grass", "upper"));

    Solved solved = site.solvedFile();

    assertTrue(FixtureSite.set(solved, Fixtures.PART_TAG).contains(at(0, 43, 1)));
    assertEquals(List.of("42 minecraft:tall_grass"), removed(solved));
  }

  @Test
  void aPlantThatStandsOnACellThatAPartTakesGoesToo() {
    var site = FixtureSite.path(10);
    site.ground = (x, _) -> x == 0 ? 41 : 40;
    site.blocks.put(at(0, 42, 0), "minecraft:poppy");

    Solved solved = site.solvedFile();

    assertEquals(List.of(at(0, 41, 0)), FixtureSite.set(solved, Fixtures.PART_TAG));
    assertEquals(List.of("42 minecraft:poppy"), removed(solved));
  }

  @Test
  void aMemberThatCannotBeReadStopsAtThatMember() {
    stopsAt("offset", "side", Fixtures.SIDE_CENTER, "offset", 2L);
    stopsAt("offset", "offset", 2L);
    stopsAt("offset", "side", Fixtures.SIDE_LEFT, "offset", -1L);
    stopsAt("offset", "side", Fixtures.SIDE_BOTH, "offset", 0L);
    stopsAt("side", "side", Fixtures.SIDE_BOTH);
    stopsAt("every", "every", 0L);
    stopsAt("part", "part", "gate");
    stopsAt("link", "link", "rope");
    stopsAt("from", "from", 1L);
  }

  @Test
  void positionsChooseTheStretchOfACarriedRoad() {
    var site = FixtureSite.carrying("road");
    site.lamps.put("side", Fixtures.SIDE_LEFT);
    site.lamps.put("offset", 4L);
    site.lamps.put("every", 8L);
    site.lamps.put("from_at", List.of(7L, 40L, 0L));
    site.lamps.put("to_at", List.of(25L, 40L, 0L));

    Solution solution = site.solved();

    assertEquals(
        List.of(8L, 16L, 24L),
        FixtureSite.set(site.read(solution), Fixtures.PART_TAG).stream()
            .map(Position::x)
            .sorted()
            .toList());
    assertTrue(
        solution.summary().contains(" Stations from positions: from_at 7, to_at 25."),
        solution.summary());
  }

  @Test
  void aStretchWithNoPlaceStopsAtEvery() {
    var site = FixtureSite.carrying("road");
    site.lamps.put("from", 1L);
    site.lamps.put("to", 10L);
    site.lamps.put("every", 24L);

    assertEquals("every", member(site.stopped()));
  }

  /// Left out, the spacing is 24, and the design writes neither it nor a path to stop at.
  @Test
  void aStretchWithNoPlaceAndNoEveryStopsAtWhatItCarries() {
    var site = FixtureSite.carrying("road");
    site.lamps.put("from", 1L);
    site.lamps.put("to", 10L);

    assertEquals("carries", member(site.stopped()));
  }

  @Test
  void theSameSiteSolvesToTheSameBytes() {
    assertEquals(masts(64, 32).solved().data(), masts(64, 32).solved().data());
  }

  private static void stopsAt(String member, Object... members) {
    var site = FixtureSite.path(24);
    for (int i = 0; i < members.length; i += 2) {
      site.lamps.put((String) members[i], members[i + 1]);
    }
    assertEquals(member, member(site.stopped()), Map.of(members[0], members[1]).toString());
  }

  private static String member(Stopped stopped) {
    StopSubject subject = stopped.stops().getFirst().subject().orElseThrow();
    assertEquals(new Name("lamps"), subject.element());
    return subject.member().text();
  }

  /// Masts, whose top is 46, along a path with a run of `cable` between them.
  private static FixtureSite masts(long length, long every) {
    var site = FixtureSite.path(length);
    site.lamps.put("part", "mast");
    site.lamps.put("every", every);
    site.lamps.put("link", "cable");
    return site;
  }

  private static boolean joined(List<Position> cells) {
    var left = new HashSet<>(cells);
    var next = new ArrayDeque<Position>(List.of(cells.getFirst()));
    left.remove(cells.getFirst());
    while (!next.isEmpty()) {
      Position at = next.remove();
      for (Position face :
          List.of(
              at(at.x() + 1, at.y(), at.z()),
              at(at.x() - 1, at.y(), at.z()),
              at(at.x(), at.y() + 1, at.z()),
              at(at.x(), at.y() - 1, at.z()),
              at(at.x(), at.y(), at.z() + 1),
              at(at.x(), at.y(), at.z() - 1))) {
        if (left.remove(face)) {
          next.add(face);
        }
      }
    }
    return left.isEmpty();
  }

  private static List<String> removed(Solved solved) {
    return solved.cells().stream()
        .filter(cell -> cell.part() == null)
        .map(cell -> cell.at().y() + " " + expected(cell))
        .toList();
  }

  private static String expected(SolvedCell cell) {
    return cell.expected().block();
  }

  private static BlockState plant(String block, String half) {
    return new BlockState(block, Map.of("half", half));
  }

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }
}
