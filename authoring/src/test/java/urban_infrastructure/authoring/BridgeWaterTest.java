package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureForms;

/// The piers of a bridge in wide water, whose column block can be waterlogged and whose footing is
/// a full block.
final class BridgeWaterTest {
  /// The highest water, over a flat bed of rock at 35.
  private static final long SURFACE = 40;

  private static final String PIER = "test:pier";
  private static final String FOOTING = "test:footing";

  static BridgeSite wideWater() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x <= 4 || x >= 36 ? 63 : 35;
    for (long x = 5; x <= 35; x++) {
      for (long y = 36; y <= SURFACE; y++) {
        for (long z = -6; z <= 6; z++) {
          site.blocks.put(new Position(x, y, z), "minecraft:water");
        }
      }
    }
    site.bridge.put("in_water", 1);
    site.defaults.put(PIER, Map.of("waterlogged", "false"));
    return site;
  }

  /// A pool one block deep over the bed, which a footing takes the place of.
  private static BridgeSite shallowPool() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x <= 0 || x >= 40 ? 63 : 35;
    for (long x = 1; x <= 39; x++) {
      for (long z = -6; z <= 6; z++) {
        site.blocks.put(new Position(x, 36, z), "minecraft:water");
      }
    }
    site.bridge.put("in_water", 1);
    return site;
  }

  /// Water that falls from `top` onto whatever is under `bottom`.
  private static void fall(BridgeSite site, long x, long z, long bottom, long top) {
    for (long y = bottom; y < top; y++) {
      site.plants.put(new Position(x, y, z), water(8));
    }
    site.plants.put(new Position(x, top, z), water(0));
  }

  /// A cell of the pool that a footing takes, beside the columns of its pier.
  private static final Position POOL_UNDER_FOOTING = new Position(7, 36, -1);

  private static BlockState water(int level) {
    return new BlockState("minecraft:water", Map.of("level", Integer.toString(level)));
  }

  /// The cells of one block in the finished bridge whose part says this of `waterlogged`, where a
  /// part that says nothing is dry.
  private static Set<Position> cells(
      BridgeSite site, Solved solved, String block, String waterlogged) {
    var parts = solved.cells().stream().filter(cell -> cell.expected() == null).toList();
    var lowered = (Lowered) site.asLowered(StructureForms.forms(solved.line().sweep(), parts));
    return lowered.cells().entrySet().stream()
        .filter(cell -> {
          BlockState content = cell.getValue().part().orElseThrow().content();
          return content.block().equals(block)
              && content.property("waterlogged", "false").equals(waterlogged);
        })
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }

  private static Set<Position> under(Set<Position> cells, long height) {
    return cells.stream().filter(at -> at.y() <= height).collect(Collectors.toSet());
  }

  private static Solved solve(BridgeSite site) {
    return site.accept(site.solved());
  }

  /// The lowest cell of a column block of the piers, which the footing is under.
  static Position foot(BridgeSite site) {
    return cells(site, solve(wideWater()), PIER, "true").stream()
        .min(
            Comparator.comparingLong(Position::y)
                .thenComparingLong(Position::x)
                .thenComparingLong(Position::z))
        .orElseThrow();
  }

  @Test
  void movesASupportOffAPlaceWhereItWouldTurnAFallOntoDryGround() {
    BridgeSite without = shallowPool();
    assertTrue(cells(without, solve(without), FOOTING, "false").contains(POOL_UNDER_FOOTING));
    BridgeSite site = shallowPool();
    fall(site, 7, -1, 37, 45);

    Solved solved = solve(site);

    Set<Position> footing = cells(site, solved, FOOTING, "false");
    assertFalse(footing.isEmpty());
    assertFalse(footing.contains(POOL_UNDER_FOOTING));
    assertEquals(TypeSupports.place(site.design()).outcome().answer(), site.trial().answer());
  }

  @Test
  void stopsWhereEveryPlaceOfASupportWouldTurnAFallOntoDryGround() {
    BridgeSite site = shallowPool();
    for (long x = 1; x <= 39; x += 2) {
      fall(site, x, -1, 37, 45);
    }

    var stop = site.stopped().stops().getFirst();
    var refused = assertInstanceOf(Supports.Answer.Refused.class, site.trial().answer());

    assertTrue(
        stop.reason()
            .contains(
                "a support would turn the water that falls at [7, 37, -1] into [7, 37, -2], which"
                    + " is dry now, with the block it puts at [7, 36, -1]."
                    + " Move the support or give the water a way."),
        stop.reason());
    assertEquals("turns_water", refused.rejections().getFirst().reason());
    assertEquals(stop.box(), refused.rejections().getFirst().box());
  }

  @Test
  void stopsADeckThatWouldTurnAFallOntoDryGroundAndSaysSoInATrial() {
    BridgeSite site = shallowPool();
    fall(site, 20, 0, 65, 75);

    var stop = site.stopped().stops().getFirst();
    var refused = assertInstanceOf(Supports.Answer.Refused.class, site.trial().answer());

    assertTrue(stop.reason().contains("turn the water that falls at [20, 65, 0]"), stop.reason());
    assertEquals("turns_water", refused.rejections().getFirst().reason());
    assertEquals(stop.box(), refused.rejections().getFirst().box());
  }

  /// The deck takes the cells of the stream over a pier, so the pier turns none of its water.
  @Test
  void keepsASupportUnderWaterThatTheDeckTakesThePlaceOf() {
    BridgeSite site = shallowPool();
    for (long z = -3; z <= 0; z++) {
      site.plants.put(new Position(8, 64, z), water((int) z + 4));
    }
    site.plants.put(new Position(8, 64, -4), water(0));

    assertEquals(shallowPool().trial().answer(), site.trial().answer());
  }

  /// A trial in place of a candidate sees what was in a cell before the candidate built there, also
  /// where only the water leads it to the cell.
  @Test
  void followsAFallUpToASourceThatTheCandidateBuiltOver() {
    BridgeSite site = shallowPool();
    fall(site, 20, 0, 65, 90);
    var source = new Position(20, 90, 0);
    site.put(source, new BlockState("minecraft:stone", Map.of()));
    assertInstanceOf(Supports.Answer.Placed.class, site.trial().answer());

    site.builders.put(source, new Builder(new Name("old"), false));
    site.firstBlocks.put(source, water(0));
    var trial = site.trial(Optional.of(new Name("old")));

    var refused = assertInstanceOf(Supports.Answer.Refused.class, trial.answer());
    assertEquals("turns_water", refused.rejections().getFirst().reason());
  }

  @Test
  void solvesToTheSameFileOnceASupportThatMovedForAFallStands() {
    BridgeSite site = shallowPool();
    fall(site, 7, -1, 37, 45);
    Solution first = site.solved();
    site.build(site.accept(first));

    Solution again = site.solved();

    assertEquals(first.data(), again.data());
    assertEquals(first.summary(), again.summary());
  }

  @Test
  void savesAWetCellInPlaceOfTheLayoutsCellThereAndNotBesideIt() {
    SolvedCell wet =
        solve(wideWater()).cells().stream()
            .filter(cell -> cell.part().content().property("waterlogged", "").equals("true"))
            .findFirst()
            .orElseThrow();
    Part laid = Part.of(wet.part().role(), wet.part().tag(), new BlockState(PIER, Map.of()));

    List<SolvedCell> saved =
        StructureWater.with(List.of(new SolvedCell(wet.at(), null, laid)), List.of(wet));

    assertEquals(List.of(wet), saved);
  }

  @Test
  void writesAColumnThatStandsInWaterWaterloggedUpToTheSurface() {
    BridgeSite site = wideWater();

    Solved solved = solve(site);

    Set<Position> wet = cells(site, solved, PIER, "true");
    Set<Position> dry = cells(site, solved, PIER, "false");
    assertFalse(wet.isEmpty());
    assertEquals(wet, under(wet, SURFACE));
    assertEquals(Set.of(), under(dry, SURFACE));
    assertFalse(dry.isEmpty());
    assertEquals(Set.of(), cells(site, solved, FOOTING, "true"));
    assertEquals(
        wet,
        solved.cells().stream()
            .filter(cell -> cell.part().content().property("waterlogged", "").equals("true"))
            .map(SolvedCell::at)
            .collect(Collectors.toSet()));
  }

  @Test
  void keepsTheWaterOfASourceThatSaysItsLevelAndOfAWaterPlant() {
    Position at = foot(wideWater());
    var above = new Position(at.x(), at.y() + 1, at.z());
    BridgeSite site = wideWater();
    site.plants.put(at, new BlockState("minecraft:seagrass", Map.of()));
    site.plants.put(above, water(0));

    Set<Position> wet = cells(site, solve(site), PIER, "true");

    assertTrue(wet.containsAll(Set.of(at, above)), wet.toString());
  }

  @Test
  void keepsTheWaterOfAWaterloggedPlant() {
    Position at = foot(wideWater());
    BridgeSite site = wideWater();
    site.plants.put(at, new BlockState("minecraft:big_dripleaf", Map.of("waterlogged", "true")));

    assertTrue(cells(site, solve(site), PIER, "true").contains(at));
  }

  @Test
  void writesAColumnDryWhereTheWaterWasFlowingOrFalling() {
    Position at = foot(wideWater());
    var above = new Position(at.x(), at.y() + 1, at.z());
    BridgeSite site = wideWater();
    // A stream, so that no two sources stand beside any cell of it.
    for (long x = 5; x <= 35; x++) {
      for (long z = -6; z <= 6; z++) {
        for (long y = at.y(); y <= above.y(); y++) {
          site.plants.put(new Position(x, y, z), water(y == at.y() ? 3 : 8));
        }
      }
    }

    Solved solved = solve(site);

    assertTrue(cells(site, solved, PIER, "false").containsAll(Set.of(at, above)));
  }

  @Test
  void fillsAColumnThatStandsInFlowingWaterBetweenTwoSources() {
    Position at = foot(wideWater());
    BridgeSite site = wideWater();
    site.plants.put(at, water(3));

    Solved solved = solve(site);

    assertTrue(cells(site, solved, PIER, "true").contains(at));
  }

  @Test
  void writesADoubleSlabAsItIsSinceItFillsItsCell() {
    BridgeSite site = wideWater();
    site.defaults.put(PIER, Map.of("waterlogged", "false", "type", "double"));

    Solved solved = solve(site);

    assertEquals(Set.of(), cells(site, solved, PIER, "true"));
  }

  @Test
  void solvesToTheSameFileOnceItStandsInStillAndFlowingWater() {
    Position at = foot(wideWater());
    BridgeSite site = wideWater();
    site.plants.put(at, water(3));
    Solution first = site.solved();
    site.build(site.accept(first));

    Solution again = site.solved();

    assertEquals(first.data(), again.data());
    assertEquals(first.summary(), again.summary());
  }

  @Test
  void keepsAColumnWetWhereItStoodInWaterBeforeAndStillDoes() {
    BridgeSite site = wideWater();
    Solved solved = solve(site);
    Set<Position> wet = cells(site, solved, PIER, "true");
    site.build(solved);
    site.bridge.put("span", 13L);

    Solved moved = solve(site);

    assertEquals(
        List.of(), cells(site, moved, PIER, "false").stream().filter(wet::contains).toList());
    assertFalse(cells(site, moved, PIER, "true").isEmpty());
  }

  @Test
  void writesAColumnWaterloggedWhereItStandsInSandUnderTheWater() {
    Position at = foot(wideWater());
    var above = new Position(at.x(), at.y() + 1, at.z());
    BridgeSite site = wideWater();
    // Sand holds no water, and the game would fill a wall in its place from the pool around it.
    site.blocks.put(at, "minecraft:sand");
    site.blocks.put(above, "minecraft:sand");

    Solved solved = solve(site);

    assertTrue(cells(site, solved, PIER, "true").containsAll(Set.of(at, above)));
  }

  @Test
  void leavesAColumnDryWhereTheRecordedWaterWasFlowing() {
    Position at = foot(wideWater());
    var above = new Position(at.x(), at.y() + 1, at.z());
    BridgeSite site = wideWater();
    for (long x = 5; x <= 35; x++) {
      for (long z = -6; z <= 6; z++) {
        for (long y = 36; y <= SURFACE; y++) {
          site.plants.put(new Position(x, y, z), water(y == SURFACE ? 8 : 3));
        }
      }
    }
    // Full blocks first, so that the finished bridge holds no water where it stood in the stream.
    site.defaults.remove(PIER);
    site.build(solve(site));
    site.defaults.put(PIER, Map.of("waterlogged", "false"));

    Solved moved = solve(site);

    assertTrue(cells(site, moved, PIER, "false").containsAll(Set.of(at, above)));
    assertEquals(Set.of(), cells(site, moved, PIER, "true"));
  }

  @Test
  void writesTheCellOfATrunkThatItClearsInAPoolAsWater() {
    Position at = foot(wideWater());
    // Between two piers and up through the room over the deck, which is at 64.
    var trunk = new Position(at.x() + 4, at.y(), at.z());
    BridgeSite site = wideWater();
    for (long y = 36; y <= 70; y++) {
      site.blocks.put(new Position(trunk.x(), y, trunk.z()), "minecraft:oak_log");
    }
    site.blocks.put(new Position(trunk.x(), 71, trunk.z()), "minecraft:oak_leaves");

    Solved solved = solve(site);

    var written =
        solved.cells().stream()
            .filter(cell -> cell.expected() != null && cell.part() != null)
            .filter(cell -> cell.expected().block().equals("minecraft:oak_log"))
            .filter(cell -> cell.part().content().block().equals("minecraft:water"))
            .map(SolvedCell::at)
            .collect(Collectors.toSet());
    var under = new HashSet<Position>();
    for (long y = 36; y <= SURFACE; y++) {
      var cell = new Position(trunk.x(), y, trunk.z());
      if (solved.cells().stream().anyMatch(it -> it.at().equals(cell) && it.expected() != null)) {
        under.add(cell);
      }
    }
    assertEquals(5, under.size());
    assertEquals(under, written);
  }

  private static Position west(Position at) {
    return new Position(at.x() - 1, at.y(), at.z());
  }

  /// The pool with a cell of a pier's foot that held no water, so that the plan makes a source
  /// there, and with a block beside it.
  static BridgeSite filledFoot(Position at, BlockState beside) {
    BridgeSite site = wideWater();
    site.blocks.put(at, "minecraft:sand");
    site.plants.put(west(at), beside);
    return site;
  }

  private static String pours(Position at, String clears, Position into, String advice) {
    return "The bridge arch would make a water source at "
        + BridgeCheck.told(at)
        + clears
        + " that could pour out into "
        + BridgeCheck.told(into)
        + ". Move the bridge or the support"
        + advice;
  }

  @Test
  void stopsWhereASourceThatItMakesCouldPourOut() {
    Position at = foot(wideWater());
    for (BlockState beside :
        List.of(
            new BlockState("minecraft:air", Map.of()),
            water(5),
            new BlockState("minecraft:vine", Map.of()))) {
      BridgeSite site = filledFoot(at, beside);

      assertEquals(
          pours(at, "", west(at), ", or use a kit whose supports are full blocks."),
          site.stopped().summary(),
          beside.block());
    }
    solve(filledFoot(at, new BlockState("minecraft:dirt", Map.of())));
    BridgeSite full = filledFoot(at, new BlockState("minecraft:air", Map.of()));
    full.defaults.remove(PIER);
    solve(full);
  }

  @Test
  void stopsWhereWaterThatTakesTheCellOfATrunkCouldPourOut() {
    Position foot = foot(wideWater());
    // The lowest water between two piers, on the rock of the bed.
    var at = new Position(foot.x() + 4, 36, foot.z());
    BridgeSite site = wideWater();
    // Up through the room over the deck, so that the whole trunk goes.
    for (long y = at.y(); y <= 70; y++) {
      site.blocks.put(new Position(at.x(), y, at.z()), "minecraft:oak_log");
    }
    site.blocks.put(new Position(at.x(), 71, at.z()), "minecraft:oak_leaves");
    site.blocks.put(west(at), "minecraft:air");

    assertEquals(pours(at, ", where it clears a block,", west(at), "."), site.stopped().summary());
  }

  /// The wide water with none in it: a dry canal.
  private static BridgeSite canal() {
    BridgeSite site = wideWater();
    site.blocks.clear();
    return site;
  }

  /// Fills the water's place up to the surface, or dries it, as the game and a sponge would: its
  /// empty cells, and the blocks there that can be waterlogged.
  private static void rewater(BridgeSite site, boolean wet) {
    for (long x = 5; x <= 35; x++) {
      for (long y = 36; y <= SURFACE; y++) {
        for (long z = -6; z <= 6; z++) {
          var at = new Position(x, y, z);
          BlockState now = site.now(at);
          if (now.block().equals(wet ? "minecraft:air" : "minecraft:water")) {
            site.put(at, wet ? water(0) : new BlockState("minecraft:air", Map.of()));
          } else if (now.properties().containsKey("waterlogged")) {
            var properties = new HashMap<>(now.properties());
            properties.put("waterlogged", Boolean.toString(wet));
            site.put(at, new BlockState(now.block(), properties));
          }
        }
      }
    }
  }

  /// What a solve leaves in the cells under the surface where it takes a wall away.
  private static Set<String> givenBack(Solved solved) {
    return solved.cells().stream()
        .filter(cell -> cell.expected() != null && cell.expected().block().equals(PIER))
        .filter(cell -> cell.at().y() <= SURFACE)
        .map(cell -> cell.part() == null ? "minecraft:air" : cell.part().content().block())
        .collect(Collectors.toSet());
  }

  /// The cells that a solve expects another block in than the world holds.
  private static List<Position> mistaken(BridgeSite site, Solved solved) {
    return solved.cells().stream()
        .filter(cell -> cell.expected() != null && !cell.expected().equals(site.now(cell.at())))
        .map(SolvedCell::at)
        .toList();
  }

  private static void moveAway(BridgeSite site) {
    site.bridge.put("path", List.of(new Position(0, 64, 30), new Position(40, 64, 30)));
  }

  @Test
  void solvesABridgeAgainOnceItsWaterHasChangedAndGivesBackWhatIsThereNow() {
    for (boolean filled : new boolean[] {true, false}) {
      for (String change : List.of("moved at once", "same design", "other span")) {
        String run = (filled ? "filled, " : "drained, ") + change;
        BridgeSite site = filled ? canal() : wideWater();
        site.build(solve(site));
        rewater(site, filled);
        if (change.equals("other span")) {
          site.bridge.put("span", 13L);
        }
        Set<String> now = Set.of(filled ? "minecraft:water" : "minecraft:air");

        if (!change.equals("moved at once")) {
          Solved again = solve(site);
          Set<Position> under = under(cells(site, again, PIER, filled ? "false" : "true"), SURFACE);
          assertEquals(Set.of(), under, run);
          if (change.equals("other span")) {
            assertEquals(now, givenBack(again), run);
          }
          site.build(again);
          // The history still says what stood there first, and the formation what does now.
          site.build(solve(site));
        }
        moveAway(site);
        Solved moved = solve(site);

        assertEquals(List.of(), mistaken(site, moved), run);
        assertEquals(now, givenBack(moved), run);
        // Once more before the plan is applied, with the bridge still where it stood.
        moved = solve(site);
        assertEquals(now, givenBack(moved), run);
        site.build(moved);
        solve(site);
      }
    }
  }

  @Test
  void keepsTheWaterThatSomebodyPoursIntoAWallAndGivesItBack() {
    // A dry canal, so that nothing but the wall itself holds water.
    Position at = foot(wideWater());
    BridgeSite site = canal();
    site.build(solve(site));
    var properties = new HashMap<>(site.now(at).properties());
    properties.put("waterlogged", "true");
    site.put(at, new BlockState(PIER, properties));

    Solved again = solve(site);
    assertTrue(cells(site, again, PIER, "true").contains(at));
    site.build(again);
    moveAway(site);
    Solved moved = solve(site);

    assertEquals(
        "minecraft:water",
        moved.cells().stream()
            .filter(cell -> cell.at().equals(at))
            .findFirst()
            .orElseThrow()
            .part()
            .content()
            .block());
  }

  @Test
  void bareWaterInABrokenWallsCellDoesNotRepeatTheWallsWaterlogging() {
    BridgeSite site = canal();
    Position at = foot(wideWater());
    site.build(solve(site));
    rewater(site, true);
    site.build(solve(site));
    site.put(at, water(0));

    StructureRecord record = StructureRecord.open(site.problem());

    assertEquals(water(0), record.claimedAt(at));
    assertFalse(record.wetted(at));
  }

  @Test
  void namesTheWallWettedAboveTheRiver() {
    BridgeSite site = wideWater();
    Solved built = solve(site);
    site.build(built);
    Position at =
        cells(site, built, PIER, "false").stream()
            .max(
                Comparator.comparingLong(Position::y)
                    .thenComparingLong(Position::x)
                    .thenComparingLong(Position::z))
            .orElseThrow();
    site.put(at, new BlockState(PIER, Map.of("waterlogged", "true")));

    String reason = site.stopped().summary();

    assertTrue(
        reason.contains("Water at [" + at.x() + ", " + at.y() + ", " + at.z() + "]"), reason);
  }

  @Test
  void stillStopsAtABlockOfItsOwnThatChangedInMoreThanItsWater() {
    BridgeSite site = wideWater();
    site.build(solve(site));
    Position at = foot(wideWater());
    // Somebody has put another block there, and it is dry.
    site.put(at, new BlockState("minecraft:oak_fence", Map.of("waterlogged", "false")));

    String reason = site.stopped().summary();

    assertTrue(reason.contains("changed since"), reason);
    assertTrue(reason.contains("captured minecraft:oak_fence {waterlogged=false}"), reason);
  }

  @Test
  void givesBackGroundThatWasNeitherWaterNorAirWhateverItsWaterDoes() {
    Position at = foot(wideWater());
    BridgeSite site = wideWater();
    site.blocks.put(at, "minecraft:sand");
    site.build(solve(site));
    rewater(site, false);
    site.build(solve(site));
    moveAway(site);

    Solved moved = solve(site);

    assertEquals(
        "minecraft:sand",
        moved.cells().stream()
            .filter(cell -> cell.at().equals(at))
            .findFirst()
            .orElseThrow()
            .part()
            .content()
            .block());
  }

  @Test
  void keepsAColumnWetThatTookALoneSourceWhenItIsSolvedAgain() {
    Position at = foot(wideWater());
    BridgeSite site = wideWater();
    // A stream with one source in it, which the game would not make again beside flowing water.
    for (long x = 5; x <= 35; x++) {
      for (long z = -6; z <= 6; z++) {
        for (long y = 36; y <= SURFACE; y++) {
          site.plants.put(new Position(x, y, z), water(3));
        }
      }
    }
    site.plants.put(at, water(0));
    site.build(solve(site));

    Solved again = solve(site);

    assertTrue(cells(site, again, PIER, "true").contains(at));
  }
}
