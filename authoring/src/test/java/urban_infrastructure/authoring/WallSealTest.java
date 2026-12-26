package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Wall;

/// The solve of a wall that holds water, on the site of the bridge tests: rock up to y 40, and a
/// quay along x from 0 to 16 at z 0, 3 thick, whose front is toward high z. The element is called
/// `arch`.
final class WallSealTest {
  private static final Name ARCH = new Name("arch");
  private static final long GROUND = 40;

  /// A site that keeps the blocks of the parts, where the stand-in's own lowering gives each cell
  /// of a sweep one block.
  private static BridgeSite site() {
    var site = new BridgeSite();
    site.relaid =
        lowering -> {
          var lowered = (Lowered) lowering;
          var cells = new LinkedHashMap<Position, LoweredCell>(lowered.cells());
          cells.replaceAll((_, cell) ->
              cell.part().map(part -> new LoweredCell(part.content(), cell.part())).orElse(cell));
          return new Lowered(cells, lowered.slots());
        };
    return site;
  }

  private static BridgeSite wall(String type, long length) {
    BridgeSite site = site();
    site.bridge.put("path", List.of(new Position(0, GROUND, 0), new Position(length, GROUND, 0)));
    site.bridge.put("type", type);
    return site;
  }

  private static BridgeSite quay() {
    return wall("std_quay", 16);
  }

  private static BridgeSite typed(String members) {
    BridgeSite site = wall("held", 16);
    site.types += "wall_type held { " + members + " holds = water }\n";
    return site;
  }

  private static Outcome solve(BridgeSite site) {
    return new StructureSolver(WallStructure::read).solve(site.problem(), null);
  }

  private static Solution solved(BridgeSite site) {
    Outcome outcome = solve(site);
    if (outcome instanceof Stopped stopped) {
      throw new AssertionError(stopped.summary());
    }
    return (Solution) outcome;
  }

  private static Stop stopped(BridgeSite site) {
    Outcome outcome = solve(site);
    assertTrue(outcome instanceof Stopped, outcome.toString());
    Stop stop = ((Stopped) outcome).stops().getFirst();
    assertTrue(stop.reason().length() <= 200, stop.reason());
    return stop;
  }

  private static void assertStop(Stop stop, String reason, Name element, String member) {
    assertEquals(reason, stop.reason());
    assertEquals(new StopSubject(element, new Name(member)), stop.subject().orElseThrow());
  }

  private static Solved read(BridgeSite site, Solution solution) {
    try {
      return Solved.read(
          solution.data(),
          StructureRoles.ALL,
          Wall.inputs(site.problem().element()),
          solution.others().getFirst().data());
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
  }

  /// Takes a solve as an editor does and writes its blocks into the site's world.
  private static Solved accepted(BridgeSite site) {
    Solution solution = solved(site);
    Solved solved = read(site, solution);
    site.files.put("solved", solution.data());
    site.files.put("formation", solution.others().getFirst().data());
    for (var store : solution.storeFiles()) {
      site.stores.put(store.name().filename(), store.data());
    }
    site.build(solved);
    return solved;
  }

  private static Formation.Decoded formation(Solution solution) {
    return Formation.decode(solution.others().getFirst().data());
  }

  /// The runs of one column that seal, as `from..to`.
  private static String sealed(Solution solution, int x, int z) {
    var runs = new ArrayList<String>();
    for (Formation.Claim claim : formation(solution).claims()) {
      if (claim.sealing() && claim.x() == x && claim.z() == z) {
        for (int y = claim.fromY(); y <= claim.toY(); y++) {
          runs.add(Integer.toString(y));
        }
      }
    }
    runs.sort(null);
    return String.join(" ", runs);
  }

  private static List<Formation.Row> rows(Solution solution, int x, int z) {
    return formation(solution).rows().stream().filter(row -> row.x() == x && row.z() == z).toList();
  }

  @Test
  void aQuaySealsTheColumnsUnderItsTopUpToTheBlockUnderItsCoping() {
    Solution solution = solved(quay());

    assertTrue(solution.summary().contains("It holds water up to Y 40."), solution.summary());
    assertTrue(solution.summary().contains("sealed_face, ends_tied"), solution.summary());
    assertFalse(solution.summary().contains("flowing"), solution.summary());
    // Three courses down to the rock, from its lowest block to the level.
    for (int z = -2; z <= 0; z++) {
      assertEquals("38 39 40", sealed(solution, 8, z));
    }
    // The coping past it does not seal.
    assertEquals("", sealed(solution, 8, 1));
    assertEquals("", sealed(solution, 8, -3));
  }

  /// A quay of a type somebody writes with a footing past its face.
  private static BridgeSite footed() {
    return typed(
        "part = wall thick = 3 coping = coping coping_out = 1 footing = footing footing_deep = 2"
            + " faces = back");
  }

  @Test
  void aColumnOfAWallThatHoldsWaterIsHeldAtTheGroundAndItsToeAtItsTop() {
    Solution solution = solved(quay());

    assertEquals(List.of(new Formation.Row(8, 0, 40, 0, 0)), rows(solution, 8, 0));
    assertEquals(List.of(new Formation.Row(8, -2, 40, 0, 0)), rows(solution, 8, -2));
    // The shipped quay has no footing past its face, so that column is left to the ground.
    assertEquals(List.of(), rows(solution, 8, 1));
    // A footing in front is two blocks from 38, so a lake reaches over it to the wall. One with no
    // ground to hold behind it holds its footing at the ground, by itself, with a face on each
    // side.
    assertEquals(
        List.of(new Formation.Row(8, 1, 40, 0, 15)),
        rows(solved(typed("part = wall footing = footing footing_deep = 2")), 8, 1));
    assertEquals(List.of(new Formation.Row(8, 1, 39, 0, 0)), rows(solved(footed()), 8, 1));
    // Behind, the ground has a face toward the wall, as behind any wall that holds ground.
    assertTrue(rows(solution, 8, -3).getFirst().faceMask() != 0);
    // A coping that reaches past the wall is over the ground, so its column is left to the ground.
    assertEquals(
        List.of(),
        rows(solved(typed("part = wall coping = coping coping_out = 1 faces = back")), 8, 1));
    // One that holds no ground reads its top from both sides, and holds the column in front too.
    assertEquals(
        List.of(new Formation.Row(8, 1, 40, 0, 15)), rows(solved(typed("part = wall")), 8, 1));
  }

  @Test
  void aToeFarUnderTheGroundBehindIsHeldByItself() {
    // A footing one deep leaves the toe two blocks under the level behind, four columns away.
    Solution solution =
        solved(typed("part = wall thick = 3 footing = footing footing_deep = 1 faces = back"));

    assertEquals(List.of(new Formation.Row(8, 1, 38, 0, 15)), rows(solution, 8, 1));
  }

  @Test
  void aWallThatHoldsWaterGoesABlockIntoTheGround() {
    // A top from a line 6 over the ground would leave the wall standing on it.
    BridgeSite site = typed("part = wall top = line");
    site.bridge.put(
        "path", List.of(new Position(0, GROUND + 6, 0), new Position(16, GROUND + 6, 0)));
    site.ground = (x, _) -> x < 0 || x > 16 ? GROUND + 6 : GROUND;

    assertEquals("40 41 42 43 44 45 46", sealed(solved(site), 8, 0));
  }

  @Test
  void onASlantNoColumnUnderTheTopIsTakenForAToe() {
    // The ground in front stands over the top, which follows the ground behind alone.
    BridgeSite site = footed();
    site.bridge.put("path", List.of(new Position(0, GROUND, 0), new Position(16, GROUND, 16)));
    site.ground = (x, z) -> z > x ? GROUND + 6 : GROUND;

    Solution solution = solved(site);

    List<Position> under =
        formation(solution).claims().stream()
            .filter(Formation.Claim::sealing)
            .map(claim -> new Position(claim.x(), 0, claim.z()))
            .distinct()
            .toList();
    assertFalse(under.isEmpty());
    for (Position column : under) {
      int ground = (int) site.ground.applyAsLong(column.x(), column.z());
      assertTrue(
          rows(solution, (int) column.x(), (int) column.z()).stream()
              .allMatch(row -> row.topY() == ground),
          column + " " + rows(solution, (int) column.x(), (int) column.z()));
    }
  }

  @Test
  void theColumnsOfAReturnOfAWallThatHoldsWaterAreHeldToo() {
    BridgeSite site = quay();
    site.bridge.put("top", 1);
    site.ground = (_, z) -> z < -2 ? GROUND - 6 : GROUND;

    Solution solution = solved(site);

    // The return runs back from each end over the low ground, and no earthwork may dig under it.
    // The ground behind is to be raised, so the column is held by itself, with a face on each side.
    assertEquals(List.of(new Formation.Row(0, -4, (int) GROUND - 6, 0, 15)), rows(solution, 0, -4));
  }

  @Test
  void aWallThatHoldsNoWaterSealsNothing() {
    Solution solution = solved(wall("std_retaining", 16));

    assertTrue(formation(solution).claims().stream().noneMatch(Formation.Claim::sealing));
    assertFalse(solution.summary().contains("sealed_face"), solution.summary());
    assertFalse(solution.summary().contains("holds water"), solution.summary());
  }

  @Test
  void aWallSaysItselfThatItHoldsWater() {
    BridgeSite site = wall("std_retaining", 16);
    site.bridge.put("holds", 1);

    assertTrue(solved(site).summary().contains("It holds water up to Y 40."));

    BridgeSite none = quay();
    none.bridge.put("holds", 0);
    assertFalse(solved(none).summary().contains("holds water"));
  }

  @Test
  void aWaterLevelUnderTheTopSealsNoHigher() {
    BridgeSite site = quay();
    site.bridge.put("water_level", 39L);

    Solution solution = solved(site);

    assertTrue(solution.summary().contains("It holds water up to Y 39."), solution.summary());
    assertEquals("38 39", sealed(solution, 8, 0));
  }

  @Test
  void aWaterLevelOverWhatTheWallCanHoldStopsWithTheMostItCan() {
    BridgeSite site = quay();
    site.bridge.put("water_level", 41L);

    assertStop(
        stopped(site),
        "The water_level of arch is 41, and the wall can hold water up to Y 40 at the most, the"
            + " block under its coping at station 0. Write 40 or less, or raise the wall.",
        ARCH,
        "water_level");
  }

  @Test
  void aWallWhoseTopClimbsHoldsWaterUpToItsLowestTop() {
    BridgeSite site = quay();
    site.bridge.put("path", List.of(new Position(0, GROUND, 0), new Position(16, GROUND + 2, 0)));
    site.bridge.put("top", 1);

    Solution solution = solved(site);

    assertTrue(solution.summary().contains("It holds water up to Y 40."), solution.summary());
  }

  @Test
  void aWaterLevelOfAWallThatHoldsNoWaterStops() {
    BridgeSite site = wall("std_retaining", 16);
    site.bridge.put("water_level", 39L);

    assertStop(
        stopped(site),
        "The wall arch has a water_level and holds no water, as its type std_retaining says. Leave"
            + " water_level out, or use a wall that holds water.",
        ARCH,
        "water_level");
  }

  @Test
  void aPartThatWaterPassesStopsAndIsNamed() {
    BridgeSite site = typed("part = brick_stairs coping = coping");

    Stop stop = stopped(site);

    assertStop(
        stop,
        "The wall arch cannot hold water: [0, 38, -1], station 0, has test:brick_stairs, part"
            + " brick_stairs of kit test, which lets water by or falls. Use a full block.",
        new Name("held"),
        "part");
  }

  @Test
  void aPartThatCanFallStops() {
    Stop stop = stopped(typed("part = white_concrete_powder coping = coping"));

    assertTrue(
        stop.reason().contains("has test:white_concrete_powder, part white_concrete_powder"),
        stop.reason());
  }

  @Test
  void aCourseThatWaterPassesStopsAtItsRecordAndOneOverTheWaterDoesNot() {
    BridgeSite site = typed("part = wall courses = [ { part = iron_bars from = top offset = 1 } ]");

    Stop stop = stopped(site);

    assertTrue(stop.reason().contains("has test:iron_bars, part iron_bars"), stop.reason());
    assertEquals(
        new StopSubject(new Name("held"), new Name("courses"), 0, new Name("part")),
        stop.subject().orElseThrow());

    site.bridge.put("water_level", 38L);
    solved(site);
  }

  @Test
  void anEndWithLowerGroundPastItStopsWithItsFirstOpenCellAndHowMany() {
    BridgeSite site = quay();
    // The ground past the end is a block short of the level.
    site.ground = (x, _) -> x > 16 ? GROUND - 1 : GROUND;

    assertStop(
        stopped(site),
        "The end of the wall arch is open: [17, 40, -2] past it holds minecraft:air, the first of"
            + " 12 open cells up to Y 40. Take the line on, or write water_level = 39.",
        ARCH,
        "path");

    BridgeSite start = quay();
    start.ground = (x, _) -> x < 0 ? GROUND - 1 : GROUND;
    assertTrue(
        stopped(start).reason().startsWith("The start of the wall arch is open: [-1, 40, -2]"),
        stopped(start).reason());

    BridgeSite lower = quay();
    lower.ground = start.ground;
    lower.bridge.put("water_level", GROUND - 1);
    solved(lower);
  }

  @Test
  void anEndIsTiedByBlocksThatStandAndNotByATreeOrABlockWaterPasses() {
    var cells = new ArrayList<Position>();
    for (int x = 17; x <= 20; x++) {
      for (int z = -2; z <= 0; z++) {
        cells.add(new Position(x, GROUND, z));
      }
    }
    BridgeSite built = quay();
    built.ground = (x, _) -> x > 16 ? GROUND - 1 : GROUND;
    cells.forEach(at -> built.blocks.put(at, "minecraft:bricks"));
    solved(built);

    for (String open : List.of("minecraft:oak_log", "minecraft:brick_wall", "minecraft:water")) {
      BridgeSite site = quay();
      site.ground = built.ground;
      cells.forEach(at -> site.blocks.put(at, open));
      assertTrue(stopped(site).reason().contains("past it holds " + open), open);
    }

    // Gravel that rests on something is ground, and gravel over a hole is not.
    BridgeSite gravel = quay();
    for (long y = GROUND - 2; y <= GROUND; y++) {
      for (long z = -2; z <= 0; z++) {
        gravel.blocks.put(new Position(17, y, z), "minecraft:gravel");
      }
    }
    solved(gravel);
    for (long z = -2; z <= 0; z++) {
      gravel.blocks.put(new Position(17, GROUND - 3, z), "minecraft:air");
    }
    assertTrue(
        stopped(gravel)
            .reason()
            .contains("[17, 38, -2] past it holds minecraft:gravel, the first of 9"),
        stopped(gravel).reason());
  }

  @Test
  void fallingBlocksThatAreNoNaturalGroundTieNoEnd() {
    BridgeSite site = quay();
    for (long y = GROUND - 2; y <= GROUND; y++) {
      for (long z = -2; z <= 0; z++) {
        site.blocks.put(new Position(17, y, z), "minecraft:white_concrete_powder");
      }
    }

    assertTrue(
        stopped(site).reason().contains("past it holds minecraft:white_concrete_powder"),
        stopped(site).reason());
  }

  @Test
  void anEndIsTiedWhereWaterFromTheFrontCannotGetBehindTheWall() {
    // The front row past the end stands in a pool, and ground is behind it.
    BridgeSite front = quay();
    for (long y = GROUND - 2; y <= GROUND; y++) {
      front.blocks.put(new Position(17, y, 0), "minecraft:water");
    }
    solved(front);
    assertEquals(List.of(), front.asked);

    // Water gets down from the front row to the back one, though no height is open in all three.
    BridgeSite stair = quay();
    stair.blocks.put(new Position(17, GROUND, 0), "minecraft:air");
    stair.blocks.put(new Position(17, GROUND, -1), "minecraft:air");
    stair.blocks.put(new Position(17, GROUND - 1, -1), "minecraft:air");
    stair.blocks.put(new Position(17, GROUND - 1, -2), "minecraft:air");
    assertTrue(stopped(stair).reason().contains("the first of 4"), stopped(stair).reason());

    // It does not get up.
    BridgeSite up = quay();
    up.blocks.put(new Position(17, GROUND - 1, 0), "minecraft:air");
    up.blocks.put(new Position(17, GROUND - 1, -1), "minecraft:air");
    up.blocks.put(new Position(17, GROUND, -1), "minecraft:air");
    up.blocks.put(new Position(17, GROUND, -2), "minecraft:air");
    solved(up);
  }

  @Test
  void anOpenCellThatAnElementFollowingTheWallWroteDoesNotOpenAnEnd() {
    var poured = new ArrayList<Position>();
    for (long y = GROUND - 2; y <= GROUND; y++) {
      for (long z = -2; z <= 0; z++) {
        poured.add(new Position(17, y, z));
      }
    }
    BridgeSite site = quay();
    solved(site);
    assertEquals(List.of(), site.asked);
    poured.forEach(at -> site.blocks.put(at, "minecraft:water"));

    // Nobody built them, then an element that the wall does not come before, then the earthwork.
    assertTrue(stopped(site).reason().contains("the first of 9"), stopped(site).reason());
    poured.forEach(at -> site.builders.put(at, new Builder(new Name("other"), false)));
    assertTrue(stopped(site).reason().contains("the first of 9"), stopped(site).reason());
    poured.forEach(at -> site.builders.put(at, new Builder(new Name("grade"), true)));
    site.asked.clear();
    Solution solution = solved(site);

    assertTrue(solution.summary().contains("sealed_face, ends_tied"), solution.summary());
    assertEquals(
        List.of(Set.copyOf(poured)), site.asked.stream().map(cells -> Set.copyOf(cells)).toList());
  }

  @Test
  void whereNoLowerLevelTiesBothEndsTheStopSaysToHoldNothing() {
    BridgeSite site = quay();
    site.ground = (x, _) -> x > 16 ? GROUND - 8 : GROUND;

    assertTrue(
        stopped(site).reason().endsWith(", or write holds = nothing."), stopped(site).reason());
    site.bridge.put("holds", 0);
    solved(site);
  }

  @Test
  void anEndIsJudgedDownToTheFootOfTheWall() {
    BridgeSite site = quay();
    // The wall stands three blocks deeper than the ground past its end.
    site.ground = (x, z) -> x >= 0 && x <= 16 && z >= -2 && z <= 0 ? GROUND - 5 : GROUND;
    solved(site);

    for (long z = -2; z <= 0; z++) {
      site.blocks.put(new Position(17, GROUND - 4, z), "minecraft:air");
    }

    assertTrue(
        stopped(site).reason().contains("[17, 36, -2] past it holds minecraft:air"),
        stopped(site).reason());
  }

  @Test
  void whatIsUnderAColumnIsTightDownToTheFootOfTheColumnBesideIt() {
    BridgeSite site = typed("part = wall least_courses = 3 bearing = none");
    site.ground = (x, z) -> x >= 9 && x <= 16 && z >= -2 && z <= 0 ? GROUND - 6 : GROUND;
    solved(site);

    // Three blocks under the column at station 8, and higher than the foot of the one beside it.
    site.blocks.put(new Position(8, GROUND - 4, 0), "minecraft:air");

    assertTrue(
        stopped(site).reason().contains("pass under it at [8, 36, 0]"), stopped(site).reason());
  }

  @Test
  void aSlantedQuayHasToBeTiedToo() {
    BridgeSite site = site();
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(16, 40, 16)));
    site.bridge.put("type", "std_quay");
    Solution solution = solved(site);
    assertTrue(solution.summary().contains("sealed_face, ends_tied"), solution.summary());

    BridgeSite open = site();
    open.bridge.putAll(site.bridge);
    open.ground = (x, z) -> x + z > 32 ? GROUND - 1 : GROUND;
    assertTrue(
        stopped(open).reason().startsWith("The end of the wall arch is open: ["),
        stopped(open).reason());
  }

  @Test
  void theLineIsTakenOnPastAnEndAsItRan() {
    BridgeSite site = site();
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(16, 40, 4)));
    site.bridge.put("type", "std_quay");
    site.ground = (x, _) -> x > 16 ? GROUND - 1 : GROUND;

    Stop stop = stopped(site);

    // The water is followed four blocks on, which at this slope is one block further in z.
    assertEquals(20, stop.box().max().x(), stop.box().toString());
    assertTrue(stop.box().max().z() <= 5, stop.box().toString());
  }

  @Test
  void theStopsBoxHoldsEveryOpenCell() {
    BridgeSite site = quay();
    site.ground = (x, _) -> x > 16 ? GROUND - 2 : GROUND;

    assertEquals(
        new Box(new Position(17, GROUND - 1, -2), new Position(20, GROUND, 0)),
        stopped(site).box());
  }

  @Test
  void aPostOrAShortWallOrACornerAgainstAnEndDoesNotTieIt() {
    List<List<Position>> obstacles =
        List.of(
            // A post in front of the front row, and the same as a wall across all rows.
            List.of(new Position(17, 0, 0)),
            List.of(new Position(17, 0, 0), new Position(17, 0, -1), new Position(17, 0, -2)),
            // The corner of a house.
            List.of(new Position(17, 0, 0), new Position(18, 0, 0), new Position(17, 0, -1)));

    for (List<Position> obstacle : obstacles) {
      BridgeSite site = quay();
      site.ground = (x, _) -> x > 16 ? GROUND - 3 : GROUND;
      for (Position column : obstacle) {
        for (long y = GROUND - 2; y <= GROUND; y++) {
          site.blocks.put(new Position(column.x(), y, column.z()), "minecraft:stone_bricks");
        }
      }
      assertTrue(
          stopped(site).reason().startsWith("The end of the wall arch is open"),
          obstacle.toString());
    }
  }

  @Test
  void groundThatGoesOnFourBlocksPastTheFrontTiesAnEnd() {
    BridgeSite site = quay();
    // What is further on is not looked at.
    site.ground = (x, _) -> x > 20 ? GROUND - 3 : GROUND;

    solved(site);
  }

  /// The types that hold water, each at its own thickness, and two more thicknesses.
  private static List<BridgeSite> holding() {
    BridgeSite retaining = wall("std_retaining", 16);
    retaining.bridge.put("holds", 1);
    return List.of(thick(1), retaining, wall("std_quay", 16), wall("std_dam", 16), thick(5));
  }

  private static BridgeSite thick(long rows) {
    return typed("part = wall coping = coping thick = " + rows);
  }

  @Test
  void aWallThatStandsFreeOnAPlainIsOpenAtBothEnds() {
    var tied = new ArrayList<String>();
    for (BridgeSite base : holding()) {
      for (long returns : new long[] {0, 2, 4}) {
        for (long longer = 8; longer <= 16; longer++) {
          for (long shorter = -longer; shorter <= longer; shorter++) {
            var from = new Position(0, GROUND, 0);
            var to = new Position(longer, GROUND, shorter);
            tied.addAll(tiedEnds(base, returns, from, to));
            tied.addAll(tiedEnds(base, returns, to, from));
          }
        }
      }
    }

    assertEquals(0, tied.size(), tied.stream().limit(12).toList().toString());
  }

  /// The ends of a wall from `from` to `to` that count as tied on a plain under its top. The start
  /// is judged first, and the end once a hill stands at the start.
  private static List<String> tiedEnds(BridgeSite site, long returns, Position from, Position to) {
    site.bridge.put("path", List.of(from, to));
    site.bridge.put("returns", returns);
    site.bridge.put("top_height", 2L);
    var tied = new ArrayList<String>();
    long dx = to.x() - from.x();
    long dz = to.z() - from.z();
    for (boolean hill : new boolean[] {false, true}) {
      site.ground =
          hill
              ? (x, z) ->
                  4 * ((x - from.x()) * dx + (z - from.z()) * dz) <= dx * dx + dz * dz
                      ? GROUND + 6
                      : GROUND
              : (_, _) -> GROUND;
      String which = "The " + (hill ? "end" : "start") + " of the wall arch is open";
      Outcome outcome = solve(site);
      boolean open = outcome instanceof Stopped stopped && stopped.summary().startsWith(which);
      if (!open) {
        String told = outcome instanceof Stopped stopped ? stopped.summary() : "solved";
        tied.add(site.bridge.get("type") + " " + returns + " " + from + to + ": " + told);
      }
    }
    return tied;
  }

  @Test
  void aSlantedWallThatRunsIntoBothSidesOfAValleyIsTied() {
    var open = new ArrayList<String>();
    for (BridgeSite site : holding()) {
      for (long returns : new long[] {0, 4}) {
        for (long slant = -24; slant <= 24; slant += 3) {
          var from = new Position(0, GROUND + 3, -16);
          var to = new Position(slant, GROUND + 3, 16);
          for (List<Position> path : List.of(List.of(from, to), List.of(to, from))) {
            site.bridge.put("path", path);
            site.bridge.put("returns", returns);
            site.bridge.put("top_height", 2L);
            site.ground = (_, z) -> GROUND + Math.min(12, Math.max(Math.abs(z) - 6, 0));
            Outcome outcome = solve(site);
            if (outcome instanceof Stopped stopped) {
              open.add(site.bridge.get("type") + " " + returns + " " + path + stopped.summary());
            }
          }
        }
      }
    }

    assertEquals(0, open.size(), open.stream().limit(8).toList().toString());
  }

  @Test
  void aStrippedLogHoldsForTheSolveAndForItsCheck() {
    for (boolean sandOnIt : new boolean[] {false, true}) {
      BridgeSite site = quay();
      site.ground = (x, _) -> x > 16 ? GROUND - 3 : GROUND;
      for (long x = 17; x <= 20; x++) {
        for (long z = -2; z <= 0; z++) {
          site.blocks.put(new Position(x, GROUND - 2, z), "minecraft:stripped_oak_log");
          for (long y = GROUND - 1; y <= GROUND; y++) {
            var at = new Position(x, y, z);
            site.blocks.put(at, sandOnIt ? "minecraft:sand" : "minecraft:stripped_oak_log");
          }
        }
      }

      solved(site);
    }
  }

  @Test
  void theStopOffersTheLevelOfTheLowestBlockWhereOnlyThatTiesTheEnds() {
    long foot = Long.parseLong(sealed(solved(quay()), 8, 0).split(" ")[0]);

    BridgeSite site = quay();
    site.ground = (x, _) -> x > 16 ? foot : GROUND;

    assertTrue(
        stopped(site).reason().endsWith("or write water_level = " + foot + "."),
        stopped(site).reason());
  }

  @Test
  void anEndIsJudgedDownToItsOwnFootAndNotToTheDeepestOfTheWall() {
    // The wall goes deeper in its middle, and there is a cave past its end under its foot there.
    BridgeSite site = quay();
    site.ground = (x, z) -> x >= 6 && x <= 10 && z >= -2 && z <= 0 ? GROUND - 6 : GROUND;
    for (long x = 17; x <= 20; x++) {
      for (long z = -2; z <= 0; z++) {
        site.blocks.put(new Position(x, GROUND - 4, z), "minecraft:air");
      }
    }

    solved(site);
  }

  @Test
  void whereHoldingNothingWouldBeStoppedTooTheStopDoesNotOfferIt() {
    // The ground past the end is under the wall's foot, and water stands in front of the wall.
    BridgeSite site = quay();
    site.bridge.put("top_height", 1L);
    site.ground = (x, z) -> x > 16 || z > 0 || z < -2 ? GROUND - 8 : GROUND;
    for (long x = 0; x <= 16; x++) {
      for (long y = GROUND - 7; y <= GROUND; y++) {
        site.blocks.put(new Position(x, y, 1), "minecraft:water");
      }
    }

    String reason = stopped(site).reason();

    assertTrue(reason.endsWith(". Take the line on to ground that reaches Y 41."), reason);
    // The same wall with holds = nothing is indeed refused.
    site.bridge.put("holds", 0);
    assertTrue(solve(site) instanceof Stopped);
  }

  @Test
  void whatIsUnderAColumnIsTightDownToTheFootOfAFootingBesideIt() {
    BridgeSite site =
        typed("part = wall footing = footing footing_deep = 1 footing_out = 1 bearing = none");
    site.ground = (_, z) -> z > 0 ? GROUND - 4 : GROUND;
    accepted(site);
    long foot = foot(site, 8, 0);
    assertTrue(foot(site, 8, 1) < foot, foot + " " + foot(site, 8, 1));

    // Two blocks under the wall, and as low as the footing beside it, which lies out past the wall.
    site.blocks.put(new Position(8, foot - 2, 0), "minecraft:air");

    String reason = stopped(site).reason();
    assertTrue(reason.contains("pass under it at [8, " + (foot - 2) + ", 0]"), reason);
  }

  /// The height of the lowest block in a column that is no longer the ground of a built site.
  private static long foot(BridgeSite site, long x, long z) {
    long y = 0;
    while (site.now(new Position(x, y, z)).block().equals(site.rock)) {
      y++;
    }
    return y;
  }

  @Test
  void whatIsUnderTheWallHasToBeTight() {
    BridgeSite site = typed("part = wall least_courses = 3 bearing = none");
    site.ground = (_, _) -> GROUND;
    for (int x = -1; x <= 17; x++) {
      for (int z = -1; z <= 1; z++) {
        site.blocks.put(new Position(x, 37, z), "minecraft:sand");
      }
    }
    solved(site);

    site.blocks.put(new Position(8, 36, 0), "minecraft:air");

    assertStop(
        stopped(site),
        "The wall arch cannot hold water: it would pass under it at [8, 37, 0], station 8, which"
            + " holds minecraft:sand. Move the wall to tight ground, or give its type a deeper"
            + " bearing.",
        ARCH,
        "path");
  }

  @Test
  void aWallThatHoldsWaterStandsInItAndPartsIt() {
    BridgeSite site = quay();
    for (long x = -8; x <= 24; x++) {
      for (long z = 1; z <= 8; z++) {
        site.blocks.put(new Position(x, 41, z), "minecraft:water");
      }
    }

    // Water on one side and dry air on the other stops a wall that holds none.
    Solution solution = solved(site);

    assertFalse(solution.summary().contains("flowing"), solution.summary());
  }

  @Test
  void theReviewSaysWhereWaterWasFlowing() {
    BridgeSite site = quay();
    for (int x = 4; x <= 5; x++) {
      site.plants.put(
          new Position(x, 41, 0), new BlockState("minecraft:water", Map.of("level", "3")));
    }

    String summary = solved(site).summary();

    assertTrue(
        summary.contains(
            "It holds water up to Y 40. Water was flowing in 2 cells where it stands, which the"
                + " game rearranges once the plan is applied."),
        summary);
  }

  @Test
  void aBuiltQuayBesideItsLakeSolvesToTheSameWall() {
    // The lake stands against the face of the shipped quay.
    solveBesideALake(quay(), 1, List.of());
    // Over a front footing it lies on the toe, which stays held under it.
    solveBesideALake(footed(), 2, List.of(new Formation.Row(8, 1, 39, 0, 0)));
  }

  /// Builds a wall, digs a lake with a lined bed from `near` blocks in front of its line, and
  /// solves it again, which has to give the same wall.
  private static void solveBesideALake(BridgeSite site, long near, List<Formation.Row> toe) {
    Solved first = accepted(site);
    for (long x = -1; x <= 17; x++) {
      for (long z = near; z <= 9; z++) {
        for (long y = 38; y <= 40; y++) {
          site.blocks.put(new Position(x, y, z), "minecraft:water");
        }
        site.blocks.put(new Position(x, 37, z), "minecraft:clay");
      }
    }

    Solution again = solved(site);

    assertEquals(set(first), set(read(site, again)));
    assertEquals("38 39 40", sealed(again, 8, 0));
    assertEquals(toe, rows(again, 8, 1));
  }

  /// The blocks that a solved wall sets, by position.
  private static Map<Position, BlockState> set(Solved solved) {
    return solved.cells().stream()
        .filter(cell -> cell.expected() == null && cell.part() != null)
        .collect(java.util.stream.Collectors.toMap(SolvedCell::at, cell -> cell.part().content()));
  }

  @Test
  void theTopOfAQuayFollowsTheGroundBehindItAlone() {
    BridgeSite site = quay();
    // The ground in front stands higher than that behind, and is dug out for the water.
    site.ground = (_, z) -> z > 0 ? GROUND + 2 : GROUND;
    site.bridge.put("returns", 0L);

    assertTrue(solved(site).summary().contains("its top at Y 40."), solved(site).summary());
  }

  @Test
  void theBlocksThatHoldWaterBackAreFullAndDoNotFall() {
    for (String block :
        List.of(
            "stone_bricks",
            "smooth_stone",
            "light_gray_concrete",
            "cobblestone",
            "sea_lantern",
            "jack_o_lantern",
            "bedrock",
            "packed_ice",
            "muddy_mangrove_roots",
            "brown_mushroom_block",
            "chain_command_block")) {
      assertTrue(WallSealBlocks.seals(state(block, Map.of())), block);
    }
    // A block that can be waterlogged can take water, but a double slab cannot.
    var dry = Map.of("waterlogged", "false");
    assertFalse(WallSealBlocks.seals(new BlockState("create:metal_girder", dry)));
    assertTrue(
        WallSealBlocks.seals(
            new BlockState(
                "create:andesite_slab", Map.of("waterlogged", "false", "type", "double"))));
    for (String block :
        List.of(
            "air",
            "water",
            "sand",
            "gravel",
            "white_concrete_powder",
            "anvil",
            "stone_brick_stairs",
            "stone_brick_wall",
            "oak_fence",
            "iron_bars",
            "glass_pane",
            "oak_trapdoor",
            "iron_door",
            "soul_lantern",
            "lantern",
            "chest",
            "ladder",
            "chain",
            "hopper",
            "cobweb",
            "snow",
            "farmland",
            "dirt_path",
            "mud",
            "soul_sand",
            "sponge",
            "cactus",
            "oak_leaves",
            "torch",
            "redstone_torch",
            "end_rod",
            "piston_head",
            "oak_log")) {
      assertFalse(WallSealBlocks.seals(state(block, Map.of())), block);
    }
    assertTrue(WallSealBlocks.seals(state("stone_slab", Map.of("type", "double"))));
    assertFalse(WallSealBlocks.seals(state("stone_slab", Map.of("type", "bottom"))));
    assertFalse(
        WallSealBlocks.seals(state("stone_slab", Map.of("type", "double", "waterlogged", "true"))));
  }

  private static BlockState state(String block, Map<String, String> properties) {
    return new BlockState("minecraft:" + block, properties);
  }
}
