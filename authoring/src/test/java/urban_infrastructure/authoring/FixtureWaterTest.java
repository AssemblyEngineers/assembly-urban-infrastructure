package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Fixtures;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;

/// Water that comes to stand in and around the blocks of fixtures: poured, broken into or there
/// where a part is sunk into the ground beside it.
final class FixtureWaterTest {
  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  private static final BlockState WATER = new BlockState("minecraft:water", Map.of("level", "0"));

  /// The stations of the bollards of [#row].
  private static final long[] POSTS = {0, 6, 12};

  /// Bollards at stations 0, 6 and 12 of a path on the rock, built.
  private static FixtureSite row() {
    FixtureSite site = FixtureSite.path(12);
    site.lamps.put("every", 6L);
    site.build(site.solved());
    return site;
  }

  private static List<Position> cells(long height, long z) {
    return LongStream.of(POSTS).mapToObj(x -> new Position(x, height, z)).toList();
  }

  static void waterlog(FixtureSite site, Position at, boolean wet) {
    BlockState now = site.state(at);
    var properties = new HashMap<>(now.properties());
    properties.put("waterlogged", Boolean.toString(wet));
    site.put(at, new BlockState(now.block(), properties));
  }

  /// Water on the rock all round the line, or the same taken away again.
  static void pond(FixtureSite site, boolean full) {
    for (long x = -3; x <= 15; x++) {
      for (long z = -3; z <= 3; z++) {
        var at = new Position(x, 41, z);
        BlockState now = site.state(at);
        if (now.block().equals(full ? "minecraft:air" : "minecraft:water")) {
          site.put(at, full ? WATER : AIR);
        } else if (now.properties().containsKey("waterlogged")) {
          waterlog(site, at, full);
        }
      }
    }
  }

  /// The block that the plan of a solve writes at a cell, as `name` or `name wet`, or null where
  /// the solve has nothing there.
  static String written(Solved solved, Position at) {
    return solved.cells().stream()
        .filter(cell -> cell.at().equals(at))
        .findFirst()
        .map(FixtureWaterTest::named)
        .orElse(null);
  }

  private static String named(SolvedCell cell) {
    if (cell.part() == null) {
      return "air";
    }
    BlockState state = cell.part().content();
    String name = state.block().substring("minecraft:".length());
    return state.property("waterlogged", "false").equals("true") ? name + " wet" : name;
  }

  private static void assertWritten(Solved solved, List<Position> cells, String block) {
    cells.forEach(at -> assertEquals(block, written(solved, at), at.toString()));
  }

  /// Solves, builds and solves once more, which has to leave the same parts.
  static Solved settle(FixtureSite site) {
    Solved solved = site.build(site.solved());
    site.build(site.solved());
    return solved;
  }

  /// Moves the line out of the water, where its parts stand dry, and checks what each old cell is
  /// given.
  private static void moveAway(FixtureSite site, long height, String given) {
    site.lamps.put("path", List.of(new Position(0, 40, 10), new Position(12L, 40, 10)));
    Solved moved = settle(site);
    assertWritten(moved, cells(height, 0), given);
    assertWritten(moved, cells(41, 10), "oak_fence");
  }

  /// Takes every part away with a keep box, and checks what each cell is given.
  private static Solved empty(FixtureSite site, long height, String given) {
    Box kept = new Box(new Position(-1, height, -1), new Position(13, height, 1));
    site.lamps.put("keep", List.of(kept));
    Solved emptied = settle(site);
    assertWritten(emptied, cells(height, 0), given);
    return emptied;
  }

  @Test
  void waterThatFilledABrokenPostsCellIsNotABlockOfTheFixtures() {
    FixtureSite site = row();
    var post = new Position(6, 41, 0);
    site.put(post, WATER);

    StructureRecord record = StructureRecord.ofFixtures(site.problem());

    assertTrue(record.wetted(post));
    assertFalse(record.owns(post));
  }

  @Test
  void keepsAPostThatHasBeenWaterloggedAndGivesItsWaterBack() {
    FixtureSite site = row();
    var wet = new Position(6, 41, 0);
    waterlog(site, wet, true);

    Solved again = settle(site);

    assertEquals("oak_fence wet", written(again, wet));
    assertEquals("oak_fence", written(again, new Position(0, 41, 0)));
    site.lamps.put("path", List.of(new Position(0, 40, 10), new Position(12L, 40, 10)));
    Solved moved = settle(site);
    assertEquals("water", written(moved, wet));
    assertEquals("air", written(moved, new Position(0, 41, 0)));
  }

  @Test
  void keepsItsPostsInAPondThatRisesAndFallsAroundThem() {
    FixtureSite site = row();
    pond(site, true);
    assertWritten(settle(site), cells(41, 0), "oak_fence wet");

    pond(site, false);
    assertWritten(settle(site), cells(41, 0), "oak_fence");
    pond(site, true);
    assertWritten(settle(site), cells(41, 0), "oak_fence wet");
    moveAway(site, 41, "water");
  }

  @Test
  void driesAPostThatIsDriedAfterOneSolveWroteItWet() {
    FixtureSite site = row();
    pond(site, true);
    site.build(site.solved());
    pond(site, false);

    Solved dried = site.build(site.solved());

    assertWritten(dried, cells(41, 0), "oak_fence");
    site.lamps.put("path", List.of(new Position(0, 40, 10), new Position(12L, 40, 10)));
    assertWritten(settle(site), cells(41, 0), "air");
  }

  @Test
  void putsBackAPostBrokenInCaveAirWhoseCellFilled() {
    FixtureSite site = FixtureSite.path(12);
    site.lamps.put("every", 6L);
    var broken = new Position(6, 41, 0);
    site.put(broken, new BlockState("minecraft:cave_air", Map.of()));
    site.build(site.solved());
    site.put(broken, WATER);

    assertEquals("oak_fence wet", written(settle(site), broken));
  }

  @Test
  void givesBackNoSourceWhereTheWaterThatTookABrokenPostsCellFlows() {
    FixtureSite site = row();
    var broken = new Position(6, 41, 0);
    site.put(broken, new BlockState("minecraft:water", Map.of("level", "3")));
    site.lamps.put("path", List.of(new Position(0, 40, 10), new Position(12L, 40, 10)));

    Solved moved = settle(site);

    assertEquals(null, written(moved, broken));
  }

  @Test
  void putsBackAPostDryInTheFlowingWaterThatTookItsCell() {
    FixtureSite site = row();
    var broken = new Position(6, 41, 0);
    site.put(broken, new BlockState("minecraft:water", Map.of("level", "3")));

    assertEquals("oak_fence", written(settle(site), broken));
  }

  @Test
  void givesBackTheOneSourceThatABrokenPostWasPutBackInto() {
    FixtureSite site = row();
    var broken = new Position(6, 41, 0);
    site.put(broken, WATER);
    assertEquals("oak_fence wet", written(settle(site), broken));

    site.lamps.put("path", List.of(new Position(0, 40, 10), new Position(12L, 40, 10)));

    assertEquals("water", written(settle(site), broken));
  }

  @Test
  void driesAPostThatOnlyItsOwnSolveWettedOnceTheWaterHasGone() {
    FixtureSite site = row();
    var post = new Position(6, 41, 0);
    // Water on every side, since a wet post would pour into any air beside it.
    var sides =
        List.of(
            new Position(6, 41, -1),
            new Position(6, 41, 1),
            new Position(5, 41, 0),
            new Position(7, 41, 0));
    sides.forEach(at -> site.put(at, WATER));
    assertEquals("oak_fence wet", written(settle(site), post));

    sides.forEach(at -> site.put(at, AIR));

    assertEquals("oak_fence", written(settle(site), post));
  }

  @Test
  void keepsTheOldPostsOfALineThatIsMovedBackBeforeThePlanThoughWaterHasRisen() {
    FixtureSite site = row();
    site.lamps.put("path", List.of(new Position(0, 40, 10), new Position(12L, 40, 10)));
    site.accept(site.solved());
    pond(site, true);
    site.lamps.put("path", List.of(new Position(0, 40, 0), new Position(12L, 40, 0)));

    Solved back = site.build(site.solved());

    assertWritten(back, cells(41, 0), "oak_fence wet");
  }

  @Test
  void takesNoCellThatThePlanHasEmptiedAndWaterHasFilledSince() {
    FixtureSite site = row();
    site.lamps.put("path", List.of(new Position(0, 40, 10), new Position(12L, 40, 10)));
    site.build(site.solved());
    pond(site, true);
    site.lamps.put("path", List.of(new Position(0, 40, 0), new Position(12L, 40, 0)));

    Solved back = site.solvedFile();

    assertEquals(3, FixtureSite.skips(back, Fixtures.PART_ENTRY).size());
  }

  @Test
  void takesNoCellThatItHasGivenBackToTheWater() {
    FixtureSite site = row();
    pond(site, true);
    settle(site);
    moveAway(site, 41, "water");
    site.lamps.put("path", List.of(new Position(0, 40, 0), new Position(12L, 40, 0)));

    Solved back = site.solvedFile();

    assertEquals(3, FixtureSite.skips(back, Fixtures.PART_ENTRY).size());
  }

  @Test
  void movesAndEmptiesADryLineThatWaterHasRisenAround() {
    for (boolean moved : new boolean[] {true, false}) {
      FixtureSite site = row();
      // Placed beside the posts and between them, the water has not got into their blocks.
      for (long x = -3; x <= 15; x++) {
        for (long z = -1; z <= 1; z++) {
          var at = new Position(x, 41, z);
          if (site.block(at).equals("minecraft:air")) {
            site.put(at, WATER);
          }
        }
      }
      if (moved) {
        moveAway(site, 41, "water");
      } else {
        empty(site, 41, "water");
      }
    }
  }

  /// A causeway one block wide with water on both sides, and posts sunk one deep into it.
  static FixtureSite causeway() {
    FixtureSite site = FixtureSite.path(12);
    site.lamps.put("path", List.of(new Position(0, 39, 0), new Position(12L, 39, 0)));
    site.lamps.put("every", 6L);
    // The second row of rock is where the line moves to.
    site.ground = (_, z) -> z == 0 || z == 10 ? 40 : 39;
    for (long x = -3; x <= 15; x++) {
      for (long z = -2; z <= 2; z++) {
        if (z != 0) {
          site.put(new Position(x, 40, z), WATER);
        }
      }
    }
    return site;
  }

  @Test
  void waterlogsAPostSunkBetweenTwoWaters() {
    FixtureSite site = causeway();

    Solved solved = settle(site);

    assertWritten(solved, cells(40, 0), "oak_fence wet");
    moveAway(site, 40, "stone");
  }

  @Test
  void putsBackASunkPostThatWasBrokenAndWhoseCellFilled() {
    FixtureSite site = causeway();
    site.build(site.solved());
    var broken = new Position(6, 40, 0);
    site.put(broken, WATER);

    Solved again = settle(site);

    assertWritten(again, cells(40, 0), "oak_fence wet");
    site.put(broken, WATER);
    Solved emptied = empty(site, 40, "stone");
    // The plan finds the water that is there, not the ground that it gives back.
    assertTrue(
        emptied.cells().stream()
            .anyMatch(cell -> cell.at().equals(broken) && cell.expected().equals(WATER)));
  }

  @Test
  void putsBackAPostSunkIntoGroundThatHasStates() {
    FixtureSite site = causeway();
    var broken = new Position(6, 40, 0);
    site.put(broken, new BlockState("minecraft:deepslate", Map.of("axis", "x")));
    site.build(site.solved());
    site.put(broken, WATER);

    assertWritten(settle(site), cells(40, 0), "oak_fence wet");
  }

  @Test
  void stillGivesBackTheGroundOfABrokenSunkPostWhenSolvedAgainBeforeThePlan() {
    FixtureSite site = causeway();
    site.build(site.solved());
    var broken = new Position(6, 40, 0);
    site.put(broken, WATER);
    site.lamps.put("keep", List.of(new Box(new Position(-1, 40, -1), new Position(13, 40, 1))));
    site.accept(site.solved());

    Solved again = site.build(site.solved());

    assertWritten(again, cells(40, 0), "stone");
    assertEquals("minecraft:stone", site.block(broken));
    site.solved();
  }

  /// The place of the middle post of the causeway.
  private static final Position MIDDLE = new Position(6, 40, 0);

  private static final List<Position> ROW_BOXED =
      List.of(new Position(-1, 40, -1), new Position(13, 40, 1));

  private static void moveToTheSecondRow(FixtureSite site) {
    site.lamps.put("path", List.of(new Position(0, 40, 10), new Position(12L, 40, 10)));
  }

  /// The causeway with its posts built, and the middle one broken so that its cell has filled.
  private static FixtureSite brokenCauseway() {
    FixtureSite site = causeway();
    site.build(site.solved());
    site.put(MIDDLE, WATER);
    return site;
  }

  /// A line that has moved off the causeway, solved and built once, so that no solve has seen the
  /// ground that its plan gave back. A keep box over the old row is added with the move, or not.
  private static FixtureSite givenBackAndBuilt(boolean kept) {
    FixtureSite site = brokenCauseway();
    moveToTheSecondRow(site);
    if (kept) {
      site.lamps.put("keep", List.of(new Box(ROW_BOXED.getFirst(), ROW_BOXED.getLast())));
    }
    site.build(site.solved());
    assertEquals("minecraft:stone", site.block(MIDDLE));
    return site;
  }

  @Test
  void leavesAChannelThatIsDugWhereItGaveGroundBack() {
    for (boolean kept : new boolean[] {false, true}) {
      FixtureSite site = givenBackAndBuilt(kept);
      site.put(MIDDLE, WATER);

      for (int solve = 0; solve < 2; solve++) {
        Solved after = site.build(site.solved());

        assertEquals(null, written(after, MIDDLE), "kept " + kept);
        assertEquals("minecraft:water", site.block(MIDDLE), "kept " + kept);
      }
    }
  }

  @Test
  void leavesWhatSomebodyPutsWhereItGaveGroundBack() {
    for (BlockState put : List.of(AIR, new BlockState("minecraft:cobblestone", Map.of()))) {
      FixtureSite site = givenBackAndBuilt(false);
      site.put(MIDDLE, put);

      Solved after = settle(site);

      assertEquals(null, written(after, MIDDLE), put.block());
      assertEquals(put.block(), site.block(MIDDLE));
    }
  }

  @Test
  void putsBackAPostWhoseCellFilledAfterAMoveThatGaveGroundBack() {
    FixtureSite site = givenBackAndBuilt(false);
    var post = new Position(6, 41, 10);
    site.put(post, WATER);

    assertEquals("oak_fence wet", written(site.solvedFile(), post));
  }

  /// A channel that is let go is no longer a cell of the element's, so a line that comes back finds
  /// water there as it would anywhere, and stands no new post in it.
  @Test
  void standsNoPostInAChannelThatItHasLetGo() {
    FixtureSite site = givenBackAndBuilt(false);
    site.put(MIDDLE, WATER);
    site.lamps.put("path", List.of(new Position(0, 39, 0), new Position(12L, 39, 0)));

    Solved back = site.solvedFile();

    assertEquals(null, written(back, MIDDLE));
    assertEquals(1, FixtureSite.skips(back, Fixtures.PART_ENTRY).size());
  }

  @Test
  void leavesAProtectedChannelWhereItGaveGroundBack() {
    FixtureSite site = givenBackAndBuilt(false);
    site.put(MIDDLE, WATER);
    site.protections.add(new Box(MIDDLE, MIDDLE));

    assertEquals(null, written(settle(site), MIDDLE));
  }

  @Test
  void givesBackGroundThatWaterTookBeforeThePlanWasBuilt() {
    FixtureSite site = causeway();
    site.build(site.solved());
    moveToTheSecondRow(site);
    site.accept(site.solved());
    site.put(MIDDLE, WATER);
    site.accept(site.solved());

    Solved again = site.build(site.solved());

    assertWritten(again, cells(40, 0), "stone");
    assertEquals("minecraft:stone", site.block(MIDDLE));
    // Built now, so a channel dug there stays.
    site.put(MIDDLE, WATER);
    assertEquals(null, written(settle(site), MIDDLE));
  }

  @Test
  void takesAPlanThatShowsGroundAndAnOldPostForOneBuiltInPart() {
    FixtureSite site = causeway();
    site.build(site.solved());
    moveToTheSecondRow(site);
    site.accept(site.solved());
    site.put(MIDDLE, WATER);
    // Ground where one post stood, while the post at station 12 still stands.
    site.put(new Position(0, 40, 0), new BlockState("minecraft:stone", Map.of()));

    assertEquals(null, written(site.solvedFile(), MIDDLE));
  }

  @Test
  void takesAPlanThatShowsANewPostAndAnOldOneForOneBuiltInPart() {
    FixtureSite site = causeway();
    site.build(site.solved());
    moveToTheSecondRow(site);
    site.accept(site.solved());
    site.put(MIDDLE, WATER);
    // The first new post stands, while the old ones still do.
    site.put(
        new Position(0, 41, 10),
        new BlockState("minecraft:oak_fence", Map.of("waterlogged", "false")));

    assertEquals(null, written(site.solvedFile(), MIDDLE));
  }

  /// Old posts that somebody clears away before the plan is built leave the ground as owed as it
  /// was, since no new post stands yet.
  @Test
  void givesBackItsGroundAfterTheOldPostsAreClearedByHandBeforeThePlanIsBuilt() {
    FixtureSite site = causeway();
    site.lamps.put("part", "mast");
    List<Position> old = FixtureSite.set(site.build(site.solved()), Fixtures.PART_TAG);
    site.put(MIDDLE, WATER);
    moveToTheSecondRow(site);
    site.accept(site.solved());
    old.stream().filter(at -> !at.equals(MIDDLE)).forEach(at -> site.put(at, AIR));

    assertEquals("stone", written(site.solvedFile(), MIDDLE));
  }

  @Test
  void leavesAChannelWhereOneOfTheNewPostsHasBeenBrokenSince() {
    FixtureSite site = givenBackAndBuilt(false);
    site.put(new Position(6, 41, 10), AIR);
    site.put(MIDDLE, WATER);

    assertEquals(null, written(site.solvedFile(), MIDDLE));
  }

  /// A new post that somebody breaks later is no sign that the plan was not built while the others
  /// stand.
  @Test
  void leavesAChannelAlongTheOldRowAfterOneNewPostIsBroken() {
    FixtureSite site = causeway();
    site.build(site.solved());
    moveToTheSecondRow(site);
    site.build(site.solved());
    var post = new Position(6, 41, 10);
    site.put(post, AIR);
    cells(40, 0).forEach(at -> site.put(at, WATER));

    Solved mended = site.solvedFile();

    assertEquals("oak_fence", written(mended, post));
    assertWritten(mended, cells(40, 0), null);
  }

  /// A plan is written from the bottom up, so a first stage can leave only the ground that it gives
  /// back.
  @Test
  void leavesAChannelWhereOnlyTheGroundOfItsPlanHasBeenBuilt() {
    FixtureSite site = causeway();
    site.build(site.solved());
    moveToTheSecondRow(site);
    site.accept(site.solved());
    cells(40, 0).forEach(at -> site.put(at, new BlockState("minecraft:stone", Map.of())));
    site.put(MIDDLE, WATER);

    assertEquals(null, written(site.solvedFile(), MIDDLE));
  }

  /// A line that comes back before any plan lays out on the ground that its plan writes where water
  /// has taken the cells, so the first solve gives what the next one does.
  @Test
  void standsItsPostsAtOnceWhereItComesBackOverBrokenOnesBeforeThePlan() {
    FixtureSite site = causeway();
    site.build(site.solved());
    moveToTheSecondRow(site);
    site.accept(site.solved());
    cells(40, 0).forEach(at -> site.put(at, WATER));
    site.lamps.put("path", List.of(new Position(0, 39, 0), new Position(12L, 39, 0)));

    Solved back = site.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(back, Fixtures.PART_ENTRY));
    assertWritten(back, cells(40, 0), "oak_fence wet");
  }

  /// Ground that water took before the plan was built is one that the history counts, so letting
  /// its cell go has to show the history the block with its states.
  @Test
  void letsGoOfGroundWithStatesThatWaterTookBeforeThePlan() {
    FixtureSite site = causeway();
    site.put(MIDDLE, new BlockState("minecraft:deepslate", Map.of("axis", "x")));
    site.build(site.solved());
    moveToTheSecondRow(site);
    site.accept(site.solved());
    site.put(MIDDLE, WATER);
    site.build(site.solved());
    site.put(MIDDLE, WATER);

    assertEquals(null, written(settle(site), MIDDLE));
  }

  /// A small dripleaf stands in water and is no plant that water washes away, but it goes by itself
  /// like any other when what holds it does.
  @Test
  void takesNoPlantThatWentByItselfForASignOfItsPlan() {
    for (String plant : List.of("minecraft:tall_grass", "minecraft:small_dripleaf")) {
      FixtureSite site = causeway();
      site.lamps.put("every", 64L);
      site.build(site.solved());
      var post = new Position(0, 40, 0);
      var lower = new Position(0, 41, 10);
      var upper = new Position(0, 42, 10);
      site.put(lower, new BlockState(plant, Map.of("half", "lower")));
      site.put(upper, new BlockState(plant, Map.of("half", "upper")));
      moveToTheSecondRow(site);
      site.accept(site.solved());
      site.put(post, WATER);
      site.put(lower, AIR);
      site.put(upper, AIR);

      assertEquals("stone", written(site.solvedFile(), post), plant);
    }
  }

  /// Grass that grows again where a post had taken it is no sign that the plan was built.
  @Test
  void takesNoPlantThatStandsAgainForASignOfItsPlan() {
    FixtureSite site = FixtureSite.path(12);
    site.lamps.put("path", List.of(new Position(0, 39, 0), new Position(12L, 39, 0)));
    site.lamps.put("every", 6L);
    var grass = new BlockState("minecraft:short_grass", Map.of());
    var last = new Position(12, 40, 0);
    // Two posts are sunk into the rock. The last stands on it, where it has taken grass.
    site.ground = (x, z) -> z == 0 && x == 12 ? 39 : 40;
    site.put(last, grass);
    site.build(site.solved());
    moveToTheSecondRow(site);
    site.accept(site.solved());
    site.put(new Position(0, 40, 0), WATER);
    site.put(MIDDLE, AIR);
    site.put(last, grass);

    assertEquals("stone", written(site.solvedFile(), new Position(0, 40, 0)));
  }

  @Test
  void keepsEachCellsOwnAnswerWhereNothingShowsWhetherItsPlanWasBuilt() {
    FixtureSite site = causeway();
    site.build(site.solved());
    site.lamps.put("keep", List.of(new Box(ROW_BOXED.getFirst(), ROW_BOXED.getLast())));
    site.accept(site.solved());
    // The other posts stand, so the plan shows as not applied and this ground is written again.
    site.put(MIDDLE, WATER);
    site.accept(site.solved());
    List<Position> others = List.of(new Position(0, 40, 0), new Position(12, 40, 0));
    others.forEach(at -> site.put(at, WATER));

    Solved solved = site.solvedFile();

    // Nothing stands now: ground that water had taken is still written, and other ground is not.
    assertEquals("stone", written(solved, MIDDLE));
    others.forEach(at -> assertEquals(null, written(solved, at), at.toString()));
  }

  @Test
  void takesRockWhereItsNewPostWouldBeSunkToMeanThatItsPlanWasNotBuilt() {
    FixtureSite site = causeway();
    site.build(site.solved());
    // One new post further along, so that no old post has a new one of its own.
    site.lamps.put("path", List.of(new Position(3, 39, 0), new Position(12L, 39, 0)));
    site.lamps.put("every", 64L);
    site.accept(site.solved());
    cells(40, 0).forEach(at -> site.put(at, WATER));

    assertWritten(site.solvedFile(), cells(40, 0), "stone");
  }

  @Test
  void putsBackAPostThatStoodInTheDryAndWhoseCellFilled() {
    FixtureSite site = row();
    pond(site, true);
    site.build(site.solved());
    var broken = new Position(6, 41, 0);
    site.put(broken, WATER);

    Solved again = settle(site);

    assertWritten(again, cells(41, 0), "oak_fence wet");
    site.put(broken, WATER);
    site.lamps.put("path", List.of(new Position(0, 40, 10), new Position(12L, 40, 10)));
    Solved moved = settle(site);
    assertEquals(null, written(moved, broken));
    assertWritten(moved, List.of(new Position(0, 41, 0), new Position(12, 41, 0)), "water");
  }

  @Test
  void keepsAPostWaterloggedAgainAfterItWasDriedAndSolvedOnce() {
    FixtureSite site = row();
    var post = new Position(6, 41, 0);
    waterlog(site, post, true);
    settle(site);
    settle(site);
    waterlog(site, post, false);
    site.build(site.solved());

    waterlog(site, post, true);

    assertEquals("oak_fence wet", written(settle(site), post));
  }

  /// Water flowing in the cell along the line from the post at station 6, and in the one under it.
  private static void dig(FixtureSite site) {
    var flowing = new BlockState("minecraft:water", Map.of("level", "1"));
    site.put(new Position(7, 40, 0), flowing);
    site.put(new Position(7, 39, 0), flowing);
  }

  @Test
  void keepsAWetPostBesideWhichSomebodyHasDug() {
    FixtureSite site = causeway();
    settle(site);
    dig(site);

    assertWritten(settle(site), cells(40, 0), "oak_fence wet");
  }

  @Test
  void leavesOutANewPlaceWhoseWaterWouldPourOut() {
    FixtureSite site = causeway();
    dig(site);

    Solved solved = settle(site);

    assertEquals(List.of("6 0 would_pour"), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertWritten(
        solved, List.of(new Position(0, 40, 0), new Position(12, 40, 0)), "oak_fence wet");
  }

  @Test
  void keepsADryPostDryWhereItsWaterWouldPourOut() {
    FixtureSite site = row();
    site.put(new Position(6, 41, -1), WATER);
    site.put(new Position(6, 41, 1), WATER);
    site.put(new Position(7, 41, 0), new BlockState("minecraft:water", Map.of("level", "1")));

    Solved solved = settle(site);

    assertWritten(solved, cells(41, 0), "oak_fence");
  }

  @Test
  void writesWaterInACellThatItEmptiesThoughTheWaterThereCouldPourOut() {
    FixtureSite site = row();
    settle(site);
    site.put(new Position(6, 41, -1), WATER);
    site.put(new Position(6, 41, 1), WATER);
    site.put(new Position(7, 41, 0), new BlockState("minecraft:water", Map.of("level", "1")));
    site.lamps.put("path", List.of(new Position(0, 40, 10), new Position(12L, 40, 10)));

    Solved solved = settle(site);

    assertEquals("water", written(solved, new Position(6, 41, 0)));
  }

  /// A cable between the tops of two high parts, long enough to sag by three blocks.
  private static FixtureSite sagging() {
    FixtureSite site = FixtureSite.path(48);
    site.lamps.put("part", "mast");
    site.lamps.put("every", 48L);
    site.lamps.put("link", "cable");
    return site;
  }

  @Test
  void leavesOutARunThatWouldPourOut() {
    // A cell of the run where it steps up, so that one cell beside it along the line is empty.
    List<Position> run = FixtureSite.set(sagging().solvedFile(), Fixtures.LINK_TAG);
    Position step =
        run.stream()
            .filter(at -> run.contains(new Position(at.x(), at.y() - 1, at.z())))
            .findFirst()
            .orElseThrow();
    FixtureSite site = sagging();
    site.put(new Position(step.x(), step.y(), -1), WATER);
    site.put(new Position(step.x(), step.y(), 1), WATER);

    Solved solved = settle(site);

    assertEquals(List.of("0 0 would_pour"), FixtureSite.skips(solved, Fixtures.RUN_ENTRY));
    assertEquals(List.of(), FixtureSite.set(solved, Fixtures.LINK_TAG));
  }

  @Test
  void stillStopsAtAPartThatChangedInMoreThanItsWater() {
    for (BlockState other :
        List.of(
            new BlockState("minecraft:stone", Map.of()),
            new BlockState("minecraft:oak_stairs", Map.of("waterlogged", "true")),
            new BlockState("minecraft:lava", Map.of("level", "0")))) {
      FixtureSite site = row();
      site.put(new Position(6, 41, 0), other);

      String reason = site.stopped().summary();

      assertTrue(reason.contains("changed since"), reason);
    }
  }

  @Test
  void waterlogsARunBetweenTwoWatersAndLeavesANewPartOutOfTheWater() {
    FixtureSite site = FixtureSite.path(12);
    site.lamps.put("every", 6L);
    site.lamps.put("link", "cable");
    // Water stands on the rock over the line's last station, and on both sides of station 3.
    site.put(new Position(12, 41, 0), WATER);
    site.put(new Position(3, 41, -1), WATER);
    site.put(new Position(3, 41, 1), WATER);

    Solved solved = settle(site);

    assertEquals("iron_bars wet", written(solved, new Position(3, 41, 0)));
    assertEquals("iron_bars", written(solved, new Position(2, 41, 0)));
    assertEquals(null, written(solved, new Position(12, 41, 0)));
    assertEquals(
        List.of("12 0 " + FixtureSkip.IN_WATER.token()),
        FixtureSite.skips(solved, Fixtures.PART_ENTRY));
  }
}
