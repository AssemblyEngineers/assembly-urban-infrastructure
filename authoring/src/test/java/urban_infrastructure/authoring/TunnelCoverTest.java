package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Tunnel;

/// A covered tunnel solved whole, over the stand-in site of the bridge tests. The line is level at
/// y 64, heading +x, from x 0 to 40. The bore is 5 wide and 7 high, so it is clear from y 65 to 71,
/// its roof is at y 72 and 73, its walls at z -3 and 3 and its floor at y 63 and 64. A covered one
/// needs 2 blocks over the roof, so the ground has to reach y 75.
final class TunnelCoverTest {
  private static final long END = 40;

  static BridgeSite tunnel(String type, long surface) {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(END, 64, 0)));
    site.bridge.put("clear_width", 5L);
    site.bridge.put("type", type);
    site.ground = (_, _) -> surface;
    return site;
  }

  @Test
  void aCoveredTunnelAsksForTheGroundItNeedsAndOpensItsClearSpace() {
    BridgeSite site = tunnel("std_covered", 74);

    Solution solution = solved(site);
    Formation.Decoded asked = formation(solution);

    assertEquals((END + 1) * 7, asked.rows().size());
    assertTrue(asked.rows().stream().allMatch(row -> row.topY() == 75 && row.faceMask() == 0));
    assertTrue(asked.rows().stream().allMatch(row -> row.clearAbove() == 0));
    assertEquals(List.of(), asked.openings());
    assertEquals(4, solution.others().getFirst().data().get(4));
    assertEquals((END + 1) * 5 * 7, kept(asked).size());
    assertTrue(kept(asked).stream().allMatch(at -> at.y() >= 65 && at.y() <= 71));
    assertTrue(
        solution.summary().startsWith("A covered tunnel of std_covered, 41 blocks long."),
        solution.summary());
    assertTrue(
        solution.summary().contains("The least cover is 2 blocks, at station 0"),
        solution.summary());
    assertTrue(
        solution.summary().contains("Method by station: 0 to 40: covered."), solution.summary());
    assertTrue(solution.summary().contains("up to Y by station: 0 to 40: 75."), solution.summary());
  }

  @Test
  void groundThatIsHighEnoughIsAskedForAsItIsWithAFaceOnEachSide() {
    Formation.Decoded asked = formation(solved(tunnel("std_covered", 80)));

    assertTrue(asked.rows().stream().allMatch(row -> row.topY() == 80 && row.faceMask() == 15));
    assertTrue(
        solved(tunnel("std_covered", 80)).summary().contains("The least cover is 7 blocks"),
        "the ground over the roof is what stands there");
  }

  @Test
  void theGroundOfTheWholeStationIsAskedForOverEachOfItsLowColumns() {
    BridgeSite site = tunnel("std_covered", 80);
    site.ground = (_, z) -> z == 2 ? 70 : 80;

    Solution solution = solved(site);
    Formation.Decoded asked = formation(solution);

    // The cover told of a station is its least, and the height its greatest.
    assertTrue(solution.summary().contains("Cover by station: 0 to 40: 2."), solution.summary());
    assertTrue(solution.summary().contains("up to Y by station: 0 to 40: 80."), solution.summary());
    assertEquals(Map.of(75, END + 1, 80, 6 * (END + 1)), tops(asked));
    assertTrue(
        asked.rows().stream().allMatch(row -> (row.faceMask() == 0) == (row.z() == 2)),
        "only the raised columns are not cut off");
  }

  @Test
  void eitherBoresWhereThereIsCoverAndCoversTheRest() {
    BridgeSite site = either(tunnel("both", 90));
    site.ground = (x, _) -> x < 20 ? 74 : 90;

    Solution solution = solved(site);

    assertTrue(
        solution.summary().startsWith("A tunnel of both, 41 blocks long."), solution.summary());
    assertTrue(
        solution.summary().contains("Method by station: 0 to 19: covered, 20 to 40: bored."),
        solution.summary());
    Formation.Decoded asked = formation(solution);
    assertTrue(asked.rows().stream().allMatch(row -> row.x() < 20 && row.topY() == 75));
    assertEquals(20 * 7, asked.rows().size());
    assertEquals((END + 1) * 5 * 7, kept(asked).size());
  }

  @Test
  void eitherWithCoverAllAlongIsBored() {
    Solution solution = solved(either(tunnel("both", 90)));

    assertTrue(solution.summary().startsWith("A bored tunnel of both"), solution.summary());
    assertEquals(List.of(), formation(solution).rows());
    assertEquals((END + 1) * 5 * 7, kept(formation(solution)).size());
  }

  @Test
  void theSolveOverWhatAnEarthworkPutThereAsksTheSame() {
    for (String type : List.of("std_covered", "both")) {
      BridgeSite site = either(tunnel(type, 74));
      Solution first = solved(site);
      site.build(accept(site, first));
      earthwork(site, formation(first));

      assertEquals(asked(first), asked(solved(site)), type);
    }
  }

  @Test
  void eitherKeepsAStationCoveredWhenTheLineOrTheCoverItNeedsIsLowered() {
    for (long line : List.of(63L, 61L, 64L)) {
      BridgeSite site = either(tunnel("both", 74));
      site.bridge.put("min_cover", 3L);
      Solution first = solved(site);
      assertEquals(Map.of(76, 7 * (END + 1)), tops(formation(first)));
      site.build(accept(site, first));
      earthwork(site, formation(first));

      site.bridge.put("path", List.of(new Position(0, line, 0), new Position(END, line, 0)));
      site.bridge.put("min_cover", 2L);
      Solution second = solved(site);

      String told = "line " + line + ": " + second.summary();
      assertTrue(second.summary().contains("0 to 40: covered."), told);
      // The ground that the earthwork put is what the columns ask for now.
      assertEquals(Map.of(76, 7 * (END + 1)), tops(formation(second)), told);
      assertTrue(
          second.summary().contains("The least cover is " + (3 + 64 - line) + " blocks"), told);
    }
  }

  @Test
  void eitherBoresAgainOnceMoreGroundLiesOverTheRoofThanWasAskedFor() {
    BridgeSite site = either(tunnel("both", 74));
    Solution first = solved(site);
    site.build(accept(site, first));
    earthwork(site, formation(first));

    site.ground = (_, _) -> 75;
    assertTrue(solved(site).summary().contains("0 to 40: covered."));

    site.ground = (_, _) -> 76;
    assertTrue(solved(site).summary().startsWith("A bored tunnel of both"));
  }

  @Test
  void aColumnOverGroundThatWasRaisedByAnotherGetsItsFaces() {
    BridgeSite site = tunnel("std_covered", 74);
    Solution first = solved(site);
    site.build(accept(site, first));
    earthwork(site, formation(first));

    site.ground = (_, _) -> 78;
    Formation.Decoded asked = formation(solved(site));

    assertTrue(asked.rows().stream().allMatch(row -> row.topY() == 78 && row.faceMask() == 15));
  }

  @Test
  void theCoverToldAfterTheLineIsLoweredIsWhatTheEarthworkLeaves() {
    // The box stands out of the ground, so that the lower one leaves cells that were air.
    BridgeSite site = tunnel("std_covered", 70);
    Solution first = solved(site);
    site.build(accept(site, first));
    earthwork(site, formation(first));

    site.bridge.put("path", List.of(new Position(0, 61, 0), new Position(END, 61, 0)));
    Solution second = solved(site);

    assertTrue(second.summary().contains("The least cover is 5 blocks"), second.summary());
    assertEquals(Map.of(75, 7 * (END + 1)), tops(formation(second)));
  }

  @Test
  void whatTheBoxLeftOverTheGroundIsNoCoverUntilAnEarthworkRuns() {
    BridgeSite site = tunnel("std_covered", 70);
    site.build(accept(site, solved(site)));

    site.bridge.put("path", List.of(new Position(0, 61, 0), new Position(END, 61, 0)));

    assertEquals(Map.of(72, 7 * (END + 1)), tops(formation(solved(site))));
  }

  @Test
  void plantsAndLeavesOverTheRoofAreNoGround() {
    BridgeSite site = tunnel("std_covered", 72);
    site.blocks.put(new Position(20, 76, 0), "minecraft:oak_leaves");
    site.blocks.put(new Position(21, 77, 0), "minecraft:oak_log");
    site.blocks.put(new Position(22, 76, 0), "minecraft:short_grass");

    Formation.Decoded asked = formation(solved(site));

    assertEquals(Map.of(75, 7 * (END + 1)), tops(asked));
  }

  @Test
  void theOtherHalfOfAPlantThatTheRoofTakesIsGivenToTheGroundOverIt() {
    BridgeSite site = tunnel("std_covered", 72);
    var at = new Position(20, 73, 0);
    var over = new Position(20, 74, 0);
    site.plants.put(at, new BlockState("minecraft:tall_grass", Map.of("half", "lower")));
    site.plants.put(over, new BlockState("minecraft:tall_grass", Map.of("half", "upper")));
    Solution first = solved(site);
    site.build(accept(site, first));
    assertEquals("minecraft:air", site.block(20, 74, 0));

    // The tunnel alone solves again before its earthwork, and after it, twice.
    Solution before = solved(site);
    assertEquals(asked(first), asked(before));
    site.build(accept(site, before));
    earthwork(site, formation(first));
    assertEquals("minecraft:stone", site.block(20, 74, 0));
    for (int again = 0; again < 2; again++) {
      Solution after = solved(site);
      assertEquals(asked(first), asked(after), "solve " + again);
      site.build(accept(site, after));
      assertEquals("minecraft:stone", site.block(20, 74, 0), "solve " + again);
    }

    // Moved away, it leaves the earthwork's block where the plant was.
    site.bridge.put("path", List.of(new Position(0, 64, 40), new Position(END, 64, 40)));
    site.build(accept(site, solved(site)));
    assertEquals("minecraft:stone", site.block(20, 74, 0));
    assertEquals("minecraft:air", site.block(20, 73, 0));
  }

  @Test
  void theOtherHalfOfAPlantIsGivenUpWhenTheEarthworkRanBeforeTheTunnelSolvedAgain() {
    BridgeSite site = tunnel("std_covered", 72);
    site.plants.put(
        new Position(20, 73, 0), new BlockState("minecraft:large_fern", Map.of("half", "lower")));
    site.plants.put(
        new Position(20, 74, 0), new BlockState("minecraft:large_fern", Map.of("half", "upper")));
    Solution first = solved(site);
    site.build(accept(site, first));
    earthwork(site, formation(first));

    assertEquals(asked(first), asked(solved(site)));
  }

  @Test
  void aCrossedRoadWithOpenAirUnderItNamesNothingOverTheCover() {
    BridgeSite site = tunnel("std_covered", 73);
    crossing(site, 75);
    site.bridge.put("min_cover", 3L);

    assertStops(
        site,
        "has 0 blocks of ground over its lining at station 30, at [30, 74, -3], and needs 3."
            + " Move the line deeper.",
        "path");
  }

  static void crossing(BridgeSite site, long surface) {
    site.road.put("line", List.of(new Position(30, surface, -20), new Position(30, surface, 20)));
    site.road.put("width", 1L);
    site.bridge.put("crosses", List.of("road"));
  }

  /// Gives the crossed road a formation that asks for the ground under its deck, as a road that
  /// stands on the ground there does.
  static void standing(BridgeSite site, long surface) {
    standing(site.roadFiles, 30, surface);
  }

  private static void standing(Map<String, ByteBuffer> files, int x, long surface) {
    var formation = Formation.builder();
    for (int z = -20; z <= 20; z++) {
      formation.column(x, z, Math.toIntExact(surface - 1), 9);
    }
    var bytes = new ByteArrayOutputStream();
    try {
      formation.writeTo(bytes);
    } catch (IOException impossible) {
      throw new UncheckedIOException(impossible);
    }
    files.put("formation", ByteBuffer.wrap(bytes.toByteArray()));
  }

  /// The tunnel states what the road states, with its own passage, before the ground under the road
  /// is there and after, so that no earthwork lays the road's ground into its clear space.
  @Test
  void aColumnUnderARoadThatStandsAsksTheSameBeforeAndAfterTheGroundIsThere() {
    BridgeSite site = tunnel("std_covered", 73);
    crossing(site, 75);
    standing(site, 75);

    Formation.Decoded before = formation(solved(site));
    assertEquals(Map.of(74, 7L, 75, 7 * END), tops(before));
    assertTrue(before.rows().stream().allMatch(row -> (row.topY() == 74) == (row.x() == 30)));
    assertTrue(
        before.rows().stream().filter(row -> row.x() == 30).allMatch(row -> row.faceMask() == 0));
    assertEquals(
        5 * 7,
        kept(before).stream()
            .filter(opening -> opening.x() == 30 && opening.y() >= 65 && opening.y() <= 71)
            .count());

    site.ground = (_, _) -> 74;
    Formation.Decoded after = formation(solved(site));
    assertEquals(
        before.rows().stream().filter(row -> row.x() == 30).toList(),
        after.rows().stream().filter(row -> row.x() == 30).toList());
    assertEquals(
        kept(before).stream().filter(opening -> opening.x() == 30).sorted().toList(),
        kept(after).stream().filter(opening -> opening.x() == 30).sorted().toList());

    crossing(site, 74);
    standing(site, 74);
    site.ground = (_, _) -> 73;
    assertStops(site, "has 1 block of ground over its lining at station 30", "path");
  }

  /// The check looks at the clear space of a column that asks for nothing too.
  @Test
  void aColumnThatAsksForNothingHandsTheCheckItsClearSpace() {
    BridgeSite site = tunnel("std_covered", 73);
    crossing(site, 76);
    site.ground = (_, _) -> 75;

    var read = new TunnelStructure[1];
    new StructureSolver((problem, before) -> read[0] = TunnelStructure.read(problem, before))
        .solve(site.problem(), null);

    var silent =
        read[0].bore().orElseThrow().covered().stream()
            .filter(column -> column.at().x() == 30 && column.from() <= column.to())
            .toList();
    assertEquals(5, silent.size());
    assertTrue(
        silent.stream()
            .allMatch(column -> !column.asks() && column.from() == 65 && column.to() == 71));
  }

  /// A column that asks nothing may be clear twice, as where the line climbs round over itself
  /// under a road. The ground between the two rooms is no block in either.
  @Test
  void aSilentColumnThatIsClearTwiceIsNotHeldToTheGroundBetween() {
    BridgeSite site = tunnel("std_covered", 63);
    site.bridge.put(
        "path",
        List.of(
            new Position(0, 40, 0),
            new Position(90, 40, 0),
            new Position(90, 40, 30),
            new Position(10, 52, 30),
            new Position(10, 52, -12)));
    // The road lies over the ground where it says nothing of it, so these columns ask nothing.
    site.road.put("line", List.of(new Position(10, 64, -20), new Position(10, 64, 20)));
    site.road.put("width", 9L);
    site.bridge.put("crosses", List.of("road"));

    var asked = formation(solved(site));

    assertTrue(asked.rows().stream().noneMatch(row -> row.x() == 10 && row.z() == 0));
  }

  /// A road laid over a column that had faces takes them away, so that its slopes can meet the
  /// column.
  @Test
  void aColumnThatARoadNewlyStandsOnLosesItsFaces() {
    BridgeSite site = tunnel("std_covered", 73);
    site.ground = (_, _) -> 75;
    Solution open = solved(site);
    assertTrue(formation(open).rows().stream().allMatch(row -> row.faceMask() != 0));
    site.build(accept(site, open));

    crossing(site, 76);
    standing(site, 76);

    var under = formation(solved(site)).rows().stream().filter(row -> row.x() == 30).toList();
    assertEquals(7, under.size());
    assertTrue(under.stream().allMatch(row -> row.topY() == 75 && row.faceMask() == 0));
  }

  /// A road that a bridge carries, or one that says nothing of the ground, has air under it. The
  /// columns under it ask for no ground up to it, and the same before and after theirs is there.
  @Test
  void aColumnUnderADeckWithAirNeverAsksForGroundUpToIt() {
    BridgeSite site = tunnel("std_covered", 73);
    crossing(site, 78);

    Solution first = solved(site);
    Formation.Decoded before = formation(first);
    assertEquals(Map.of(75, 7 * (END + 1)), tops(before));
    site.build(accept(site, first));

    site.ground = (_, _) -> 75;
    Formation.Decoded after = formation(solved(site));
    assertEquals(before.rows(), after.rows());
    assertEquals(kept(before), kept(after));

    // Ground that reaches the deck is not asked for, whoever put it there.
    crossing(site, 76);
    after = formation(solved(site));
    assertTrue(after.rows().stream().noneMatch(row -> row.x() == 30));
    assertTrue(kept(after).stream().anyMatch(at -> at.x() == 30));

    // Here the least cover would reach the deck, so it cannot be made up.
    crossing(site, 75);
    site.ground = (_, _) -> 73;
    assertStops(site, "has 0 blocks of ground over its lining at station 30", "path");
  }

  /// The road row has its original reach. The passage stays open at any depth.
  @Test
  void aBoredColumnCloseUnderARoadThatStandsKeepsItsGroundOutOfTheClearSpace() {
    BridgeSite site = either(tunnel("both", 88));
    crossing(site, 89);
    standing(site, 89);

    Solution first = solved(site);
    assertTrue(first.summary().startsWith("A bored tunnel of both"), first.summary());
    Formation.Decoded asked = formation(first);
    assertEquals(Map.of(88, 5L), tops(asked));
    assertTrue(asked.rows().stream().allMatch(row -> row.x() == 30 && row.faceMask() == 0));
    assertEquals(
        5 * 7,
        kept(asked).stream()
            .filter(opening -> opening.x() == 30 && opening.y() >= 65 && opening.y() <= 71)
            .count());
    site.build(accept(site, first));
    assertEquals(asked(first), asked(solved(site)));

    BridgeSite deeper = either(tunnel("both", 89));
    crossing(deeper, 90);
    standing(deeper, 90);
    Formation.Decoded deep = formation(solved(deeper));
    assertEquals(List.of(), deep.rows());
    assertEquals((END + 1) * 5 * 7, kept(deep).size());
  }

  /// Rebuilds a saved formation with the openings an older tunnel wrote. Its store and solved file
  /// still describe the same built tunnel.
  @Test
  void anEarlierOpeningUnderARoadStillReadsAsBored() throws IOException {
    BridgeSite site = either(tunnel("both", 88));
    crossing(site, 89);
    standing(site, 89);
    Solution first = solved(site);
    site.build(accept(site, first));
    var old = Formation.builder();
    for (Formation.Row row : formation(first).rows()) {
      old.column(row.x(), row.z(), row.topY(), row.clearAbove());
      old.opening(row.x(), row.z(), 65, 71);
    }
    for (Formation.Claim claim : formation(first).claims()) {
      if (claim.keptOpen()) {
        old.clear(claim.x(), claim.z(), claim.fromY(), claim.toY(), claim.original());
      } else {
        old.hold(claim.x(), claim.z(), claim.fromY(), claim.toY(), claim.original());
      }
    }
    var bytes = new ByteArrayOutputStream();
    old.writeTo(bytes);
    site.files.put("formation", ByteBuffer.wrap(bytes.toByteArray()));

    Solution next = solved(site);

    assertTrue(next.summary().startsWith("A bored tunnel of both"), next.summary());
    assertEquals(asked(first), asked(next));
    assertTrue(formation(next).openings().isEmpty());
    assertEquals(List.of(), accept(site, next).cells());
  }

  /// A road over a bore makes its columns ask for the ground, which takes nothing from the cover
  /// that they hold over a dry cave: one that the bore runs through, its roof over the lining, or a
  /// hollow two high on the roof.
  @Test
  void aBoredTunnelUnderARoadSolvesOverADryCave() {
    for (List<Long> cave : List.of(List.of(60L, 78L), List.of(74L, 75L))) {
      BridgeSite site = tunnel("std_bored", 82);
      crossing(site, 85);
      standing(site, 85);
      for (long x = 20; x <= 36; x++) {
        for (long z = -5; z <= 5; z++) {
          for (long y = cave.getFirst(); y <= cave.getLast(); y++) {
            site.blocks.put(new Position(x, y, z), "minecraft:air");
          }
        }
      }

      Solution first = solved(site);
      assertTrue(formation(first).openings().isEmpty(), cave.toString());
      site.build(accept(site, first));
      earthwork(site, formation(first));
      assertEquals(asked(first), asked(solved(site)), cave.toString());
    }
  }

  @Test
  void aColumnUnderEachOfTwoRoadsThatStandAsksForItsGround() {
    BridgeSite site = tunnel("std_covered", 73);
    crossing(site, 75);
    standing(site, 75);
    site.lane.put("line", List.of(new Position(10, 76, -20), new Position(10, 76, 20)));
    site.lane.put("width", 1L);
    site.bridge.put("crosses", List.of("road", "lane"));
    standing(site.laneFiles, 10, 76);

    Formation.Decoded asked = formation(solved(site));

    assertEquals(7, asked.rows().stream().filter(row -> row.x() == 30 && row.topY() == 74).count());
    assertEquals(7, asked.rows().stream().filter(row -> row.x() == 10 && row.topY() == 75).count());
  }

  @Test
  void aRoadWithADamagedFormationCountsAsOneWithAirUnderIt() {
    BridgeSite site = tunnel("std_covered", 73);
    crossing(site, 78);
    String none = asked(solved(site));
    site.roadFiles.put("formation", ByteBuffer.wrap(new byte[] {1, 2, 3}));

    assertEquals(none, asked(solved(site)));
  }

  /// Ground that lies over a gap is more than an earthwork can fill up to the road, so the column
  /// has the cover that stands on its roof and not the depth of the deck.
  @Test
  void aColumnUnderARoadThatNoEarthworkCanFillTellsTheCoverThatStands() {
    BridgeSite site = tunnel("std_covered", 80);
    crossing(site, 82);
    standing(site, 82);
    for (long x = 0; x <= END; x++) {
      for (long z = -3; z <= 3; z++) {
        site.blocks.put(new Position(x, 76, z), "minecraft:air");
      }
    }

    String summary = solved(site).summary();

    assertTrue(summary.contains("Cover by station: 0 to 40: 2."), summary);
  }

  /// A deck on the lining leaves a bore one block of cover, and a tunnel needs two at least, so no
  /// such column reaches an earthwork.
  @Test
  void aBoreWithARoadDirectlyOnItsRoofStopsForItsCover() {
    BridgeSite site = tunnel("std_bored", 90);
    crossing(site, 74);
    standing(site, 74);

    assertStops(site, "has 1 block of ground over its lining at station 30", "path");
  }

  @Test
  void eitherBoresUnderADryCaveAndACoveredTunnelStopsThere() {
    BridgeSite site = either(tunnel("both", 90));
    for (long x = 0; x <= END; x++) {
      for (long z = -3; z <= 3; z++) {
        site.blocks.put(new Position(x, 74, z), "minecraft:air");
      }
    }

    assertTrue(solved(site).summary().startsWith("A bored tunnel of both"));

    site.bridge.put("type", "std_covered");
    assertStops(
        site,
        "has 0 blocks of ground over its lining at station 0, at [0, 74, -3], and needs 2. Above"
            + " that is a cave. Move the line deeper.",
        "path");
  }

  @Test
  void aCoveredTunnelThatFelledATreeSolvesThreeTimesAndBuildsTwiceTheSame() {
    BridgeSite site = tunnel("std_covered", 72);
    var leaf =
        new BlockState(
            "minecraft:oak_leaves",
            Map.of("distance", "1", "persistent", "false", "waterlogged", "false"));
    for (long y = 73; y <= 76; y++) {
      site.blocks.put(new Position(20, y, 0), "minecraft:oak_log");
    }
    for (Position at :
        List.of(
            new Position(19, 76, 0),
            new Position(21, 76, 0),
            new Position(20, 76, 1),
            new Position(20, 76, -1),
            new Position(20, 77, 0))) {
      site.plants.put(at, leaf);
    }
    Solution first = solved(site);
    assertTrue(first.summary().contains("Trees felled: 1."), first.summary());
    site.build(accept(site, first));
    earthwork(site, formation(first));

    Solution second = solved(site);
    assertEquals(asked(first), asked(second));
    Map<Position, String> built = site.changes();
    site.build(accept(site, second));
    assertEquals(built, site.changes());

    assertEquals(asked(first), asked(solved(site)));
  }

  @Test
  void waterOverACoveredBoxStopsNothing() {
    BridgeSite site = tunnel("std_covered", 74);
    for (long x = 0; x <= END; x++) {
      for (long y = 75; y <= 80; y++) {
        site.blocks.put(new Position(x, y, 0), "minecraft:water");
      }
    }

    Formation.Decoded asked = formation(solved(site));

    assertEquals(Map.of(75, 7 * (END + 1)), tops(asked));
  }

  @Test
  void aWaterPocketUnderTheGroundCannotBeCovered() {
    BridgeSite site = tunnel("std_covered", 75);
    site.blocks.put(new Position(20, 74, 0), "minecraft:water");

    assertStops(site, "has 0 blocks of ground over its lining at station 20", "path");
  }

  @Test
  void aBoxThatStandsOnTheSurfaceHasNoVoid() {
    Solution solution = solved(tunnel("std_covered", 62));

    // Over the box its roof, and before each mouth the floor, which the ground lies under.
    assertEquals(Map.of(75, 7 * (END + 1), 64, 52L), tops(formation(solution)));
  }

  @Test
  void aCoveredBoxWithNothingUnderItIsNamedAndStopsNothing() {
    BridgeSite site = tunnel("short_voids", 74);
    site.types += type("short_voids", "covered", "max_void = 4");
    hole(site, 10, 14);
    hole(site, 20, 20);

    Solution solution = solved(site);

    assertTrue(
        solution.summary().contains("Nothing is under the box at stations 10 to 14, 20."),
        solution.summary());
  }

  @Test
  void aBuiltBlockHighOverTheTrenchAsksTheSame() {
    BridgeSite site = tunnel("std_covered", 74);
    String bare = asked(solved(site));
    site.blocks.put(new Position(20, 90, 1), "minecraft:oak_planks");

    assertEquals(bare, asked(solved(site)));
  }

  @Test
  void theGroundAskedForMayReachTheTopOfTheSiteAndNoHigher() {
    BridgeSite site = tunnel("std_covered", 74);
    site.bridge.put("min_cover", 54L);
    assertEquals(Map.of(127, 7 * (END + 1)), tops(formation(solved(site))));

    site.bridge.put("min_cover", 55L);

    assertStops(
        site,
        "needs the ground over its roof up to Y 128 at [0, 127, -3], above the top of "
            + "the assembly.",
        "path");
  }

  @Test
  void aClimbThatCrossesTheGridIsCoveredAtEveryColumn() {
    // Without lamps, which the roof of a climbing line cannot take.
    BridgeSite site = tunnel("unlit", 62);
    site.types += type("unlit", "covered", "");
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 69, 16)));

    Solution solution = solved(site);

    assertTrue(solution.summary().contains("0 to "), solution.summary());
  }

  @Test
  void aLineThatPassesOverItselfKeepsBothRoomsOpen() {
    // Without lamps, which the roof of a climbing line cannot take.
    BridgeSite site = tunnel("unlit", 120);
    site.types += type("unlit", "covered", "");
    site.bridge.put(
        "path",
        List.of(
            new Position(0, 40, 0),
            new Position(40, 40, 0),
            new Position(40, 50, 20),
            new Position(20, 60, 20),
            new Position(20, 60, -20)));
    site.bridge.put("max_grade", new Rational(1, 1));

    var open = kept(formation(solved(site)));

    assertTrue(open.contains(new Position(20, 41, 0)));
    assertTrue(open.contains(new Position(20, 61, 0)));
    assertTrue(!open.contains(new Position(20, 50, 0)));
  }

  /// Tunnels over rough ground with holes under its surface, each with its own method, cover and
  /// width. What each solve asks is held against the blocks of the site, and solved again over what
  /// an earthwork puts there.
  @Test
  void randomDesignsAskForTheirCoverAndAskTheSameAgain() {
    var random = new Random(220);
    int solved = 0;
    for (int design = 0; design < 200; design++) {
      long width = 3 + 2 * random.nextInt(3);
      long minCover = 2 + random.nextInt(4);
      String type = random.nextBoolean() ? "std_covered" : "both";
      BridgeSite site = either(tunnel(type, 64 + random.nextInt(24)));
      site.bridge.put("clear_width", width);
      site.bridge.put("min_cover", minCover);
      rough(site, random);
      boolean covered = type.equals("std_covered");
      Outcome outcome = new StructureSolver(TunnelStructure::read).solve(site.problem(), null);
      if (outcome instanceof Stopped stopped) {
        // Only a gap under the ground of a covered station, with too little under it, stops one.
        assertTrue(
            holed(site, width / 2, minCover, covered), "design " + design + stopped.summary());
        continue;
      }
      solved++;
      var first = (Solution) outcome;
      String told = "design " + design + ": " + first.summary();
      assertTrue(!holed(site, width / 2, minCover, covered), told);
      Formation.Decoded asked = formation(first);
      requireAsked(site, asked, width / 2, minCover, covered, told);

      site.build(accept(site, first));
      earthwork(site, asked);
      assertEquals(asked(first), asked(solved(site)), told);
    }
    assertTrue(solved > 100 && solved < 200, "both ways: " + solved);
  }

  /// Whether a covered station has a column with a gap under its ground and less than the cover
  /// under the gap.
  private static boolean holed(BridgeSite site, long half, long minCover, boolean covered) {
    for (long x = 0; x <= END; x++) {
      for (long z = -half - 1; z <= half + 1; z++) {
        long run = run(site, x, z);
        if (coveredAt(site, x, half, minCover, covered)
            && run < minCover
            && surface(site, x, z) > 73 + run) {
          return true;
        }
      }
    }
    return false;
  }

  /// Whether a station is covered: of a covered type each one, and else one that a bored tunnel has
  /// too little over.
  private static boolean coveredAt(
      BridgeSite site, long x, long half, long minCover, boolean covered) {
    for (long z = -half - 1; z <= half + 1; z++) {
      if (bored(site, x, z, minCover) < minCover) {
        return true;
      }
    }
    return covered;
  }

  /// The cover of a bored column: the first run of the least cover or more over its roof, air
  /// passed over, or the longest run.
  private static long bored(BridgeSite site, long x, long z, long minCover) {
    long count = 0;
    long longest = 0;
    for (long y = 74; y <= 127; y++) {
      if (site.block(x, y, z).equals("minecraft:stone")) {
        longest = Math.max(longest, ++count);
      } else if (count >= minCover) {
        break;
      } else {
        count = 0;
      }
    }
    return longest;
  }

  /// The stone that lies on each other directly over the roof of a column.
  private static long run(BridgeSite site, long x, long z) {
    long run = 0;
    while (site.block(x, 74 + run, z).equals("minecraft:stone")) {
      run++;
    }
    return run;
  }

  private static long surface(BridgeSite site, long x, long z) {
    for (long y = 127; y > 73; y--) {
      if (site.block(x, y, z).equals("minecraft:stone")) {
        return y;
      }
    }
    return 73;
  }

  /// Lays ground that steps up and down along the line and across it, with a hole here and there
  /// over the roof.
  private static void rough(BridgeSite site, Random random) {
    long base = site.ground.applyAsLong(0, 0);
    var heights = new HashMap<Position, Long>();
    for (long x = 0; x <= END; x++) {
      for (long z = -5; z <= 5; z++) {
        long step = random.nextInt(8) == 0 ? random.nextInt(9) - 4 : random.nextInt(3) - 1;
        long height = Math.max(62, base + step + (x / 7 % 3));
        heights.put(new Position(x, 0, z), height);
        if (random.nextInt(300) == 0 && height > 75) {
          site.blocks.put(
              new Position(x, 74 + random.nextInt((int) height - 74), z), "minecraft:air");
        }
      }
    }
    site.ground = (x, z) -> heights.getOrDefault(new Position(x, 0, z), base);
  }

  /// Holds the rows and kept cells of a solve against the blocks of the site: a covered station has
  /// a row in each column of the box, its height is no less than the ground and makes up the cover,
  /// and a bored station has the cover that stands there.
  private static void requireAsked(
      BridgeSite site,
      Formation.Decoded asked,
      long half,
      long minCover,
      boolean covered,
      String told) {
    var rows = new HashMap<Position, Formation.Row>();
    asked.rows().forEach(row -> rows.put(new Position(row.x(), 0, row.z()), row));
    var open = kept(asked);
    for (long x = 0; x <= END; x++) {
      boolean station = rows.containsKey(new Position(x, 0, 0));
      assertEquals(coveredAt(site, x, half, minCover, covered), station, told + " at " + x);
      for (long z = -half - 1; z <= half + 1; z++) {
        var column = new Position(x, 0, z);
        assertEquals(station, rows.containsKey(column), told);
        long run = run(site, x, z);
        if (!station) {
          continue;
        }
        long top = rows.get(column).topY();
        assertTrue(top >= surface(site, x, z), told + " at " + column);
        assertTrue(run >= minCover || top - 73 >= minCover, told + " at " + column);
        if (Math.abs(z) <= half) {
          for (long y = 65; y <= 71; y++) {
            var at = new Position(x, y, z);
            assertTrue(open.contains(at), told);
          }
        }
      }
    }
  }

  /// Puts an earthwork's ground up to what each row asks, in the air under it.
  private static void earthwork(BridgeSite site, Formation.Decoded asked) {
    for (Formation.Row row : asked.rows()) {
      for (long y = row.topY(); y > 60; y--) {
        var at = new Position(row.x(), y, row.z());
        if (!site.now(at).block().equals("minecraft:air")) {
          break;
        }
        site.put(at, new BlockState("minecraft:stone", Map.of()));
      }
    }
  }

  static BridgeSite either(BridgeSite site) {
    site.types += type("both", "either", "");
    return site;
  }

  private static String type(String name, String method, String more) {
    return """

    tunnel_type %s {
      method = %s
      %s
      lining = [ { part = lining }, { part = lining where = roof }, { part = invert where = floor } ]
    }
    """
        .formatted(name, method, more);
  }

  /// A hole under the floor at each station of a run.
  private static void hole(BridgeSite site, long from, long to) {
    for (long x = from; x <= to; x++) {
      site.blocks.put(new Position(x, 62, 0), "minecraft:air");
    }
  }

  private static Map<Integer, Long> tops(Formation.Decoded asked) {
    return asked.rows().stream()
        .collect(Collectors.groupingBy(Formation.Row::topY, Collectors.counting()));
  }

  static Formation.Decoded formation(Solution solution) {
    return Formation.decode(solution.others().getFirst().data());
  }

  /// The cells kept open, regardless of how the original blocks split the claims into runs.
  static Set<Position> kept(Formation.Decoded asked) {
    var open = new HashSet<Position>();
    for (Formation.Claim claim : asked.claims()) {
      if (claim.keptOpen()) {
        for (long y = claim.fromY(); y <= claim.toY(); y++) {
          open.add(new Position(claim.x(), y, claim.z()));
        }
      }
    }
    return open;
  }

  /// The rows and kept cells of a solve, without the other claims.
  static String asked(Solution solution) {
    Formation.Decoded asked = formation(solution);
    return asked.rows() + " " + kept(asked).stream().sorted().toList();
  }

  private static Solution solved(BridgeSite site) {
    return switch (new StructureSolver(TunnelStructure::read).solve(site.problem(), null)) {
      case Solution solution -> solution;
      case Stopped stopped -> throw new AssertionError(stopped.summary());
      default -> throw new AssertionError("neither solved nor stopped");
    };
  }

  private static void assertStops(BridgeSite site, String words, String member) {
    var stopped = (Stopped) new StructureSolver(TunnelStructure::read).solve(site.problem(), null);
    assertTrue(stopped.summary().contains(words), stopped.summary());
    assertEquals(
        member,
        stopped.stops().getFirst().subject().orElseThrow().member().text(),
        stopped.summary());
  }

  /// Takes a solve as an editor does: its solved files and its store are the tunnel's from now on.
  static Solved accept(BridgeSite site, Solution solution) {
    ByteBuffer formation = solution.others().getFirst().data();
    Solved solved;
    try {
      solved =
          Solved.read(
              solution.data(),
              StructureRoles.ALL,
              Tunnel.inputs(site.problem().element()),
              formation);
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
    site.files.put("solved", solution.data());
    site.files.put("formation", formation);
    for (var store : solution.storeFiles()) {
      site.stores.put(store.name().filename(), store.data());
    }
    return solved;
  }
}
