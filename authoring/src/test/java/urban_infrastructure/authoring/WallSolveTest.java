package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.LongBinaryOperator;
import java.util.function.Supplier;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureForms;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Wall;
import urban_infrastructure.authoring.check.CheckMembers;

/// The solve of a wall of the kind `wall`, whole, on the site of the bridge tests: rock up to y 40,
/// and a wall along x at z 0 whose front is toward high z. The element is called `arch`.
final class WallSolveTest {
  private static final Name ARCH = new Name("arch");
  private static final long GROUND = 40;

  private static BridgeSite wall(String type, long height) {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, height, 0), new Position(16, height, 0)));
    site.bridge.put("type", type);
    return site;
  }

  private static BridgeSite wall() {
    return wall("std_retaining", GROUND);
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

  /// Solves the wall, takes the answer and writes its blocks into the site's world.
  private static Solution built(BridgeSite site) {
    Solution solution = solved(site);
    try {
      site.build(
          Solved.read(
              solution.data(),
              StructureRoles.ALL,
              Wall.inputs(site.problem().element()),
              solution.others().getFirst().data()));
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
    return solution;
  }

  private static Stop stopped(BridgeSite site) {
    Outcome outcome = solve(site);
    assertTrue(outcome instanceof Stopped, outcome.toString());
    return ((Stopped) outcome).stops().getFirst();
  }

  private static void assertStop(Stop stop, String reason, Name element, String member) {
    assertEquals(reason, stop.reason());
    assertEquals(new StopSubject(element, new Name(member)), stop.subject().orElseThrow());
  }

  /// The heights of a column that the wall has a block in, lowest first.
  private static String column(BridgeSite site, long x, long z) {
    var heights = new StringBuilder();
    for (Position at :
        site.changes().keySet().stream()
            .filter(at -> at.x() == x && at.z() == z)
            .sorted()
            .toList()) {
      heights.append(heights.isEmpty() ? "" : " ").append(at.y());
    }
    return heights.toString();
  }

  private static BlockState water() {
    return new BlockState("minecraft:water", Map.of());
  }

  @Test
  void aWallOnLevelGroundGoesIntoItToHaveItsCourses() {
    BridgeSite site = wall();

    Solution solution = built(site);

    // Three courses up to the ground, and the coping on them.
    assertEquals("38 39 40 41", column(site, 8, 0));
    assertEquals("38 39 40 41", column(site, 8, -1));
    // The footing reaches one past the front and the back, as deep as the wall's own.
    assertEquals("38", column(site, 8, 1));
    assertEquals("38", column(site, 8, -2));
    assertTrue(solution.summary().startsWith("Planned wall arch: 17 stations, its top at Y 40."));
    assertTrue(solution.summary().contains("Checked: wall_unbroken, wall_courses, wall_returns,"));
  }

  @Test
  void theLeastCoursesOfATypeSayHowDeepItGoes() {
    BridgeSite site = wall("shallow", GROUND);
    site.types += "wall_type shallow { part = wall least_courses = 1 }\n";

    built(site);

    assertEquals("40", column(site, 8, 0));
  }

  private static BridgeSite slant(String type, long toZ) {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(11, 41, 30), new Position(28, 41, toZ)));
    site.bridge.put("type", type);
    site.bridge.put("returns", 0L);
    site.bridge.put("max_step", 3L);
    return site;
  }

  /// A slant over rock that falls 1 in 6 along x, `shelf` blocks of it over a cave, under `soil`.
  private static BridgeSite cave(String type, long shelf, long soil) {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(6, 41, 16), new Position(22, 41, 21)));
    site.bridge.put("type", type);
    site.ground = (x, _) -> GROUND + Math.floorDiv(x - 6, 6);
    for (long x = -2; x <= 30; x++) {
      long ground = site.ground.applyAsLong(x, 0);
      for (long z = 4; z <= 34; z++) {
        for (long y = ground - soil - shelf - 5; y <= ground - soil - shelf; y++) {
          site.blocks.put(new Position(x, y, z), "minecraft:air");
        }
        for (long y = ground - soil + 1; y <= ground; y++) {
          site.blocks.put(new Position(x, y, z), "minecraft:dirt");
        }
      }
    }
    return site;
  }

  /// A wall of std_retaining with its top set from a line 4 over flat ground: grass, two blocks of
  /// dirt under it and stone from there down.
  private static BridgeSite terrace(Position... path) {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(path));
    site.bridge.put("type", "std_retaining");
    site.bridge.put("top", 1);
    site.ground = (x, z) -> GROUND;
    layer(site, GROUND, "minecraft:grass_block");
    layer(site, GROUND - 1, "minecraft:dirt");
    layer(site, GROUND - 2, "minecraft:dirt");
    return site;
  }

  private static void layer(BridgeSite site, long y, String block) {
    for (long z = 0; z <= 56; z++) {
      put(site, -8, 56, y, z, block);
    }
  }

  /// Gives the site the files of a solve, as the next one finds them.
  private static void keep(BridgeSite site, Solution solution) {
    solution.storeFiles().forEach(store -> site.stores.put(store.name().filename(), store.data()));
    site.files.put("solved", solution.data());
    site.files.put("formation", solution.others().getFirst().data());
  }

  /// Brings stone up behind a built wall, as an earthwork does: it turns the ground under the new
  /// surface into stone and fills 2 above it, in every cell that the wall has not written, and in a
  /// column that the wall holds no higher than it holds it.
  private static void fillBehind(BridgeSite site, Solution solution, Position... path) {
    var wall = site.changes().keySet();
    var held = new HashMap<Position, Long>();
    rows(solution).forEach(row -> held.put(new Position(row.x(), 0, row.z()), (long) row.topY()));
    for (long x = path[0].x(); x <= path[path.length - 1].x(); x++) {
      for (int k = 1; k < path.length; k++) {
        Position from = path[k - 1];
        Position to = path[k];
        if (x < from.x() || x > to.x()) {
          continue;
        }
        long line =
            from.z() + Math.floorDiv((to.z() - from.z()) * (x - from.x()), to.x() - from.x());
        for (long z = line - 12; z <= line; z++) {
          for (long y = GROUND - 2; y <= GROUND + 3; y++) {
            var at = new Position(x, y, z);
            if (!wall.contains(at) && y <= held.getOrDefault(new Position(x, 0, z), y)) {
              site.put(at, new BlockState("minecraft:stone", Map.of()));
            }
          }
        }
      }
    }
  }

  @Test
  void theGroundThatComesUpBehindAWallChangesNothingInIt() {
    var slant = new Position[] {new Position(13, 44, 31), new Position(34, 44, 26)};
    var bend =
        new Position[] {
          new Position(13, 44, 31), new Position(22, 44, 25), new Position(34, 44, 25)
        };
    var straight = new Position[] {new Position(13, 44, 26), new Position(34, 44, 26)};
    for (Position[] path : List.of(slant, bend, straight)) {
      BridgeSite site = terrace(path);
      Solution first = built(site);
      keep(site, first);
      fillBehind(site, first, path);
      for (int again = 0; again < 2; again++) {
        Solution next = solved(site);

        assertEquals(first.data(), next.data(), Arrays.toString(path));
        assertEquals(first.others().getFirst().data(), next.others().getFirst().data());
        keep(site, next);
      }
    }
  }

  /// Asserts that a wall that is built, changed and solved again is as the changed wall solved
  /// alone on the same first ground, in its blocks and in the ground that it holds.
  private static void assertAsFresh(
      Supplier<BridgeSite> wall, Consumer<BridgeSite> change, String told) {
    BridgeSite site = wall.get();
    keep(site, built(site));
    change.accept(site);
    Solution next = built(site);
    BridgeSite fresh = wall.get();
    change.accept(fresh);
    Solution alone = built(fresh);

    assertEquals(fresh.changes(), site.changes(), told);
    assertEquals(rows(alone), rows(next), told);
  }

  /// Moves every corner of a wall's own line.
  private static Consumer<BridgeSite> moved(long x, long y, long z) {
    return site ->
        site.bridge.put(
            "path",
            ((List<?>) site.bridge.get("path"))
                .stream()
                    .map(Position.class::cast)
                    .map(at -> new Position(at.x() + x, at.y() + y, at.z() + z))
                    .toList());
  }

  /// A wall of the type `steep`, which has a batter and a footing and whatever more is given.
  private static Supplier<BridgeSite> steep(
      String more, LongBinaryOperator ground, Position... path) {
    return () -> {
      var site = new BridgeSite();
      site.bridge.put("path", List.of(path));
      site.bridge.put("type", "steep");
      site.bridge.put("max_step", 8L);
      site.types += "wall_type steep { part = wall batter = 1/2 footing = footing " + more + " }\n";
      site.ground = ground;
      return site;
    };
  }

  /// Ground that falls toward x 10 from both sides.
  private static long valley(long x, long z) {
    return 34 + Math.min(10, Math.abs(x - 10));
  }

  @Test
  void aDamThatIsRaisedComesOutAsOneSolvedAfresh() {
    LongBinaryOperator flat = (_, _) -> GROUND;
    LongBinaryOperator valley = WallSolveTest::valley;
    for (var raised : Map.of(valley, new long[] {40, 1}, flat, new long[] {38, 2}).entrySet()) {
      long height = raised.getValue()[0];
      Supplier<BridgeSite> dam =
          () -> {
            BridgeSite site = wall("std_dam", height);
            site.bridge.put(
                "path", List.of(new Position(0, height, 0), new Position(20, height, 0)));
            site.ground = raised.getKey();
            return site;
          };

      assertAsFresh(dam, moved(0, raised.getValue()[1], 0), "from " + height);
    }
  }

  @Test
  void aWallThatIsMovedOverUnevenGroundComesOutAsOneSolvedAfresh() {
    Supplier<BridgeSite> corner =
        steep(
            "",
            (x, _) -> x >= 10 ? 34 : GROUND,
            new Position(0, 39, 0),
            new Position(12, 39, 0),
            new Position(12, 39, 9));
    Supplier<BridgeSite> rounded =
        () -> {
          BridgeSite site = corner.get();
          site.bridge.put("radius", List.of(3L));
          return site;
        };

    assertAsFresh(rounded, moved(-3, 0, 0), "3 along");
    assertAsFresh(rounded, moved(0, 0, 3), "3 across");
  }

  /// Changes what a type of the site says, under the same name.
  private static Consumer<BridgeSite> saved(String from, String to) {
    return site -> {
      site.types = site.types.replace(from, to);
      site.typeSaved = to;
    };
  }

  @Test
  void aWallWhoseTypeIsChangedComesOutAsOneSolvedAfresh() {
    Supplier<BridgeSite> diagonal =
        steep(
            "bearing = rock",
            WallSolveTest::valley,
            new Position(0, 40, 0),
            new Position(11, 40, 11));
    Supplier<BridgeSite> earthy =
        () -> {
          BridgeSite site = diagonal.get();
          for (long x = -16; x <= 40; x++) {
            for (long z = -30; z <= 30; z++) {
              long top = valley(x, z);
              for (long y = top - 2; y <= top; y++) {
                site.blocks.put(new Position(x, y, z), "minecraft:dirt");
              }
            }
          }
          return site;
        };
    Supplier<BridgeSite> slant =
        steep(
            "least_courses = 6",
            WallSolveTest::valley,
            new Position(0, 40, 0),
            new Position(16, 40, 6));

    assertAsFresh(earthy, saved("bearing = rock", "bearing = ground"), "another bearing");
    assertAsFresh(slant, saved("least_courses = 6", "least_courses = 2"), "fewer courses");
    assertAsFresh(slant, site -> site.bridge.put("type", "std_headwall"), "another type");
  }

  @Test
  void aWallGivenAHigherTopComesOutAsOneSolvedAfresh() {
    Supplier<BridgeSite> straight =
        steep("", WallSolveTest::valley, new Position(0, 40, 0), new Position(16, 40, 0));
    Supplier<BridgeSite> low =
        () -> {
          BridgeSite site = straight.get();
          site.bridge.put("top_height", 1L);
          return site;
        };

    assertAsFresh(low, site -> site.bridge.put("top_height", 3L), "3 over the line");
  }

  /// Heaps stone on the ground behind a wall from (0, 0) to (13, 5), 3 high, where there is air
  /// that the wall has not written, and in a column that the wall holds no higher than it holds it.
  private static void heapBehind(BridgeSite site, Solution solution) {
    var wall = new HashSet<>(site.changes().keySet());
    var held = new HashMap<Position, Long>();
    rows(solution).forEach(row -> held.put(new Position(row.x(), 0, row.z()), (long) row.topY()));
    for (long x = -8; x <= 22; x++) {
      for (long z = -14; z <= 14 && 13 * z < 5 * x; z++) {
        long ground = site.ground.applyAsLong(x, z);
        for (long y = ground + 1; y <= ground + 3; y++) {
          var at = new Position(x, y, z);
          if (!wall.contains(at)
              && y <= held.getOrDefault(new Position(x, 0, z), y)
              && site.block(x, y, z).equals("minecraft:air")) {
            site.put(at, new BlockState("minecraft:stone", Map.of()));
          }
        }
      }
    }
  }

  /// A slant over ground that falls 1 in 4, grass and two blocks of dirt over rock. Fill behind it
  /// ties the returns in sooner, so its body changes, and the footing behind x 3 is then deeper
  /// than a wall built there afresh would have it. Another kit moves no block of it either.
  @Test
  void aColumnStaysAsDeepThoughFillBehindTheWallChangesItsBody() {
    for (String kit : List.of("kit", "another")) {
      var site = new BridgeSite();
      site.bridge.put("path", List.of(new Position(0, 42, 0), new Position(13, 42, 5)));
      site.bridge.put("type", "deep");
      site.types +=
          "wall_type deep { part = wall thick = 2 batter_back = 1/8 coping = coping coping_out = 2"
              + " footing = footing footing_deep = 2 returns = 3 least_courses = 4 top_height = 6"
              + " faces = back }\n";
      site.ground = (x, _) -> GROUND - Math.floorDiv(x, 4);
      for (long x = -20; x <= 34; x++) {
        for (long z = -24; z <= 30; z++) {
          long top = site.ground.applyAsLong(x, z);
          site.blocks.put(new Position(x, top, z), "minecraft:grass_block");
          site.blocks.put(new Position(x, top - 1, z), "minecraft:dirt");
          site.blocks.put(new Position(x, top - 2, z), "minecraft:dirt");
        }
      }
      Solution first = built(site);
      keep(site, first);
      heapBehind(site, first);
      site.kitFile = kit;

      Solution next = built(site);

      assertNotEquals(first.data(), next.data(), kit);
      assertEquals("test:footing", site.block(3, 38, -1), kit);
      assertEquals("test:footing", site.block(3, 39, -1), kit);
      assertEquals("test:wall", site.block(3, 40, -1), kit);
    }
  }

  /// A step of the batter on a corner, over a cliff: a column that only closes the wall goes as
  /// deep as the footing that was in it, to the block.
  @Test
  void aColumnThatClosesAWallIsAsDeepAgainWhenItIsSolvedAgain() {
    Supplier<BridgeSite> corner =
        steep(
            "thick = 3 batter_back = 1/4 footing_deep = 2 coping = coping",
            (x, _) -> x >= 10 ? 34 : GROUND,
            new Position(0, 40, 0),
            new Position(12, 40, 0),
            new Position(12, 40, 9));
    BridgeSite site = corner.get();
    site.bridge.put("radius", List.of(3L));
    Solution first = built(site);
    keep(site, first);

    Solution next = solved(site);

    assertEquals(first.data(), next.data());
  }

  /// The depths that a wall with a footing and a top set by its type remembers once it is built
  /// over a cliff, with more members of the type.
  private static Map<Position, Long> remembered(String more) {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(11, 40, 11)));
    site.bridge.put("type", "own");
    site.bridge.put("top_height", 4L);
    site.types += "wall_type own { part = wall footing = footing " + more + " }\n";
    site.ground = (x, _) -> x >= 6 ? 34 : GROUND;
    keep(site, built(site));
    return StructureRecord.lowestOfWall(site.problem());
  }

  @Test
  void theDepthThatAWallRemembersIsNotThatOfItsSupports() {
    Map<Position, Long> bare = remembered("");

    assertFalse(bare.isEmpty());
    assertEquals(
        bare, remembered("supports = [{ part = pier every = 8 side = right across = 3 }]"));
  }

  /// The wall of [#steep] on a corner, under a road of width 3 along the line that it had itself.
  private static BridgeSite underACorner() {
    BridgeSite site = steep("", (x, _) -> x >= 10 ? 34 : GROUND).get();
    site.road.put(
        "line", List.of(new Position(0, 40, 0), new Position(12, 40, 0), new Position(12, 40, 9)));
    site.road.put("radius", List.of(3L));
    site.road.put("width", 3L);
    site.bridge.remove("path");
    site.bridge.put("carries", "road");
    return site;
  }

  @Test
  void aWallUnderARoadRemembersItsDepthOnlyWhileTheRoadIsAsItWas() {
    BridgeSite site = underACorner();
    keep(site, built(site));
    assertFalse(StructureRecord.lowestOfWall(site.problem()).isEmpty());

    site.hostSaved = "solved again";

    assertTrue(StructureRecord.lowestOfWall(site.problem()).isEmpty());
  }

  @Test
  void aWallUnderARoadThatIsRaisedComesOutAsOneSolvedAfresh() {
    Consumer<BridgeSite> raised =
        site -> {
          site.road.put(
              "line",
              List.of(new Position(0, 41, 0), new Position(12, 41, 0), new Position(12, 41, 9)));
          site.hostSaved = "raised";
        };

    assertAsFresh(WallSolveTest::underACorner, raised, "raised 1");
  }

  /// A wall with water in front holds the ground before its line no higher than it stands itself,
  /// also over a step of its batter that the ground buries, so that a lake reaches its face.
  @Test
  void theGroundInFrontOfAQuayIsNotHeldOverItsBuriedSteps() {
    for (String batter : List.of("1/2", "1")) {
      for (long toZ : List.of(30L, 35L)) {
        BridgeSite site = slant("quay", toZ);
        site.types +=
            "wall_type quay { part = wall thick = 3 batter = "
                + batter
                + " coping = coping footing = footing footing_deep = 2 faces = back holds = water }\n";
        Solution first = built(site);
        var tops = new HashMap<Position, Long>();
        site.changes()
            .keySet()
            .forEach(at -> tops.merge(new Position(at.x(), 0, at.z()), at.y(), Math::max));

        for (Formation.Row row : rows(first)) {
          var column = new Position(row.x(), 0, row.z());
          if (row.z() > 30 + (row.x() - 11) * (toZ - 30) / 17.0) {
            assertTrue(tops.getOrDefault(column, Long.MIN_VALUE) >= row.topY(), batter + " " + row);
          }
        }

        keep(site, first);
        Solution again = solved(site);
        assertEquals(first.data(), again.data(), batter + " " + toZ);
        assertEquals(first.others().getFirst().data(), again.others().getFirst().data());
      }
    }
  }

  /// Asserts that each column of blocks the wall has, which overhangs nothing, is one piece and
  /// stands on a block.
  private static void assertStands(BridgeSite site) {
    var columns = new HashMap<Position, TreeSet<Long>>();
    for (Position at : site.changes().keySet()) {
      columns.computeIfAbsent(new Position(at.x(), 0, at.z()), _ -> new TreeSet<>()).add(at.y());
    }
    columns.forEach((column, heights) -> {
      assertEquals(heights.last() - heights.first() + 1, heights.size(), column + " " + heights);
      String under = site.block(column.x(), heights.first() - 1, column.z());
      assertTrue(!under.endsWith(":air") && !under.endsWith(":water"), column + " over " + under);
    });
  }

  @Test
  void aFootingLeavesNoGapUnderAColumnThatItSharesOnASlant() {
    // A hole under one column of the front. The footing behind it goes as deep, on cells that are
    // also in the body of another station.
    BridgeSite site = slant("std_retaining", 40);
    site.ground = (x, z) -> x == 19 && z == 34 ? 30 : GROUND;

    built(site);

    assertEquals("31 32 33 34 35 36 37 38 39 40 41", column(site, 19, 33));
    assertStands(site);
  }

  @Test
  void onASlantOverACaveEachColumnGoesDownToItsOwnBearing() {
    // A stretch of two blocks can bear on the shelf under one and far lower under the other.
    for (long[] ground : new long[][] {{4, 1}, {5, 0}, {3, 3}}) {
      for (String type : List.of("std_retaining", "std_headwall")) {
        BridgeSite site = cave(type, ground[0], ground[1]);

        built(site);

        assertStands(site);
      }
    }
  }

  @Test
  void aStepOfTheBatterOnASlantLeavesNoGapUnderTheNextStation() {
    for (long toZ : new long[] {22, 25, 27}) {
      BridgeSite site = slant("steep", toZ);
      site.bridge.put("path", List.of(new Position(11, 41, 12), new Position(28, 41, toZ)));
      site.bridge.put("max_step", 8L);
      site.types += "wall_type steep { part = wall batter = 1/2 batter_back = 1/4 }\n";
      site.ground = (x, _) -> 30 + Math.floorDiv((x - 11) * 3, 2);

      built(site);

      assertStands(site);
    }
  }

  @Test
  void copingThatWouldJoinByAnEdgeOnlyIsLeftOut() {
    // A wide coping over a top that steps 3 at once on a slant.
    BridgeSite site = slant("wide", 19);
    site.bridge.put("path", List.of(new Position(6, 41, 12), new Position(30, 41, 19)));
    site.types += "wall_type wide { part = wall coping = coping coping_out = 3 }\n";
    site.ground = (x, z) -> GROUND + 3 * Math.floorDiv(x + z, 3);

    built(site);
  }

  @Test
  void theWallIsNotHeldToAGradeWhereItsTopFollowsTheGround() {
    BridgeSite site = wall();
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(16, 46, 0)));

    built(site);

    assertEquals("38 39 40 41", column(site, 8, 0));
    // A top set from the line takes its heights, so the line is held to max_grade.
    for (var member : Map.of("top", 1, "top_height", 4L).entrySet()) {
      BridgeSite set = wall();
      set.bridge.put("path", List.of(new Position(0, 40, 0), new Position(16, 46, 0)));
      set.bridge.put(member.getKey(), member.getValue());
      String reason = stopped(set).reason();
      assertTrue(reason.startsWith("The path of arch climbs "), reason);
    }
  }

  @Test
  void aMaxGradeBelow0StopsWhereTheTopFollowsTheGroundToo() {
    BridgeSite site = wall();
    site.bridge.put("max_grade", new Rational(-1, 1));

    assertStop(
        stopped(site),
        "The max_grade of arch is below 0. Write 0 for a line that stays level, or a grade such as"
            + " 1/6.",
        ARCH,
        "max_grade");
  }

  @Test
  void topUpBesideATopSetFromTheLineStops() {
    BridgeSite line = wall();
    line.bridge.put("top", 1);
    BridgeSite height = wall();
    height.bridge.put("top_height", 4L);
    BridgeSite typed = wall("lined", GROUND);
    typed.types += "wall_type lined { part = wall top = line }\n";
    BridgeSite raised = wall("raised", GROUND);
    raised.types += "wall_type raised { part = wall top_height = 2 }\n";

    for (BridgeSite site : List.of(line, height, typed, raised)) {
      site.bridge.put("top_up", 2L);

      assertStop(
          stopped(site),
          "The wall arch has top_up, which raises a top that follows the ground, and its top is set"
              + " from the line by top = line or top_height, its own or its type's. Leave top_up"
              + " out.",
          ARCH,
          "top_up");
    }
    // Its own top = crest wins over the type's, and then top_up is read.
    typed.bridge.put("top", 0);
    built(typed);
    assertEquals("40 41 42", column(typed, 8, 0));
  }

  @Test
  void theSummarySaysWhereTheWallIsUnderTheGround() {
    BridgeSite whole = wall("std_retaining", 36);
    whole.bridge.put("top", 1);
    BridgeSite part = wall();
    part.bridge.put("top", 1);
    part.ground = (x, _) -> x >= 8 ? GROUND + 4 : GROUND;
    BridgeSite one = wall();
    one.bridge.put("top", 1);
    one.ground = (x, _) -> x == 8 ? GROUND + 4 : GROUND;
    // Ground over the top that the coping takes the place of is not over the wall.
    BridgeSite coped = wall();
    coped.bridge.put("top", 1);
    coped.ground = (_, _) -> GROUND + 1;

    assertTrue(built(whole).summary().contains(" It is under the ground at stations 0 to 16."));
    assertTrue(built(part).summary().contains(" It is under the ground at stations 8 to 16."));
    assertTrue(built(one).summary().contains(" It is under the ground at station 8."));
    assertTrue(!built(coped).summary().contains("under the ground"));
    assertTrue(!built(wall()).summary().contains("under the ground"));
  }

  @Test
  void aWallTooShortForTwoSupportsGetsTheOnesThatFit() {
    for (long every : new long[] {2, 4}) {
      BridgeSite site = wall("piers", GROUND);
      site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(2, 40, 0)));
      site.types +=
          "wall_type piers { part = wall supports = [{ part = pier every = "
              + every
              + " side = right across = 1 }] }\n";
      site.bridge.put("top_height", 4L);

      built(site);

      // One pier of two stations, at the start, from the ground to the top of the wall.
      assertEquals("41 42 43 44", column(site, 0, 1));
      assertEquals("41 42 43 44", column(site, 1, 1));
      assertEquals("", column(site, 2, 1));
    }
  }

  @Test
  void aColumnNearGroundThatMustBeRaisedIsHeldByItself() {
    // A top at the ground asks nothing of the slopes in front; one above it asks for a fill that
    // runs around the ends of the wall. A top 2 above is too high for slopes of 1 in 3 to reach a
    // column 3 from the face.
    BridgeSite level = wall("std_retaining", GROUND);
    assertTrue(rows(solved(level)).contains(new Formation.Row(8, 1, 40, 0, 0)));
    for (long height : new long[] {2, 4}) {
      BridgeSite filled = wall("std_retaining", GROUND);
      filled.bridge.put("top_height", height);

      List<Formation.Row> high = rows(solved(filled));

      assertTrue(high.contains(new Formation.Row(8, 1, 40, 0, 15)), high.toString());
    }
  }

  @Test
  void theGroundThatATopFollowsIsHeld() {
    // A barrier is one block thick, and its crest is read from the columns in front and behind.
    BridgeSite follows = wall("std_barrier", GROUND);
    BridgeSite set = wall("std_barrier", GROUND);
    set.bridge.put("top_height", 4L);

    List<Formation.Row> held = rows(solved(follows));
    List<Formation.Row> free = rows(solved(set));

    for (int z : new int[] {-1, 1}) {
      assertTrue(held.contains(new Formation.Row(8, z, 40, 0, 15)), held.toString());
      assertTrue(free.stream().noneMatch(row -> row.z() == z), free.toString());
    }
  }

  @Test
  void theGroundUnderEveryColumnOfAWallIsHeld() {
    for (String type : List.of("std_retaining", "std_barrier", "buttressed")) {
      BridgeSite site = wall(type, GROUND);
      site.types +=
          "wall_type buttressed { part = wall supports = [{ part = pier every = 8 side = right"
              + " across = 1 }] }\n";

      Solution solution = built(site);

      List<Formation.Row> rows = rows(solution);
      // Held at the ground that was there, with a face where the earthwork slopes away from it.
      for (Position at : site.changes().keySet()) {
        assertTrue(
            rows.stream()
                .anyMatch(row -> row.x() == at.x() && row.z() == at.z() && row.topY() == GROUND),
            type + " " + at + " " + rows);
      }
    }
  }

  @Test
  void theGroundThatASupportStandsOnOrWouldStandOnIsHeld() {
    // A pier three out from the front, in columns that the wall has nothing in. One under a raised
    // top sets blocks there. One whose columns the ground fills to its top sets none.
    String types =
        "wall_type piered { part = wall supports = [{ part = pier every = 8 side = right"
            + " across = 3 }] }\n";
    BridgeSite standing = wall("piered", GROUND);
    standing.types += types;
    standing.bridge.put("top_height", 4L);
    BridgeSite buried = wall("piered", GROUND);
    buried.types += types;
    buried.ground = (_, z) -> z >= 2 ? GROUND + 3 : GROUND;

    List<Formation.Row> under = rows(built(standing));
    List<Formation.Row> filled = rows(built(buried));

    assertEquals("41 42 43 44", column(standing, 0, 3));
    assertTrue(under.contains(new Formation.Row(0, 3, 40, 0, 15)), under.toString());
    assertEquals("", column(buried, 0, 3));
    assertTrue(filled.contains(new Formation.Row(0, 3, 43, 0, 15)), filled.toString());
  }

  @Test
  void theCopingOfAReturnMayLieOnGroundThatReachesItsTop() {
    // Behind the ends the ground is low beside the wall and comes up to the top past that, so the
    // coping of a return goes one further than its columns, onto soil, which bears no column.
    BridgeSite site = wall("capped", GROUND);
    site.types += "wall_type capped { part = wall thick = 2 coping = coping coping_out = 1 }\n";
    site.ground = (_, z) -> z == -2 ? 36 : GROUND;
    for (long x = -4; x <= 20; x++) {
      for (long z = -6; z <= -3; z++) {
        site.blocks.put(new Position(x, GROUND, z), "minecraft:dirt");
      }
    }

    built(site);

    assertEquals("41", column(site, 0, -3));
  }

  private static void put(BridgeSite site, long x0, long x1, long y, long z, String block) {
    for (long x = x0; x <= x1; x++) {
      site.blocks.put(new Position(x, y, z), block);
    }
  }

  @Test
  void groundThatStandsInTheWayHoldsTheWater() {
    // Water in front at the level of the ground, and a hole behind beside the footing. Where the
    // wall is now, rock stood between the two.
    BridgeSite site = wall();
    put(site, -2, 18, 40, 1, "minecraft:water");
    site.blocks.put(new Position(8, 38, -3), "minecraft:air");

    built(site);
  }

  @Test
  void aWallThatWouldLeadWaterDownToADryCellStops() {
    // Water over a bank in front, a bank as high behind, and a hole through the foot of that one.
    // The one behind is two deep, so that the batter leaves some of it.
    BridgeSite site = wall();
    site.bridge.put("top_height", 3L);
    // A return would stand in place of the bank behind, straight across from the water.
    site.bridge.put("returns", 0L);
    put(site, -2, 18, 41, 1, "minecraft:stone");
    put(site, -2, 18, 42, 1, "minecraft:water");
    for (long z = -3; z <= -2; z++) {
      put(site, -2, 18, 41, z, "minecraft:stone");
      put(site, -2, 18, 42, z, "minecraft:stone");
    }
    built(site);
    site.blocks.put(new Position(8, 41, -3), "minecraft:air");
    BridgeSite holed = wall();
    holed.bridge.put("top_height", 3L);
    holed.bridge.put("returns", 0L);
    holed.blocks.putAll(site.blocks);

    String reason = stopped(holed).reason();

    assertTrue(reason.startsWith("The wall arch would hold the water at [8, 42, 1]"), reason);
    // Through the wall, down, and out under the bank by the block of the footing.
    assertTrue(reason.contains("] back from [8, 41, -3] by itself"), reason);
  }

  @Test
  void waterIsNotFollowedAlongAWall() {
    // Water against both sides of one end, so that nothing is held back there, and dry air behind
    // the other end, where the ground in front holds the water.
    BridgeSite site = wall();
    site.bridge.put("top_height", 3L);
    put(site, -2, 4, 41, 1, "minecraft:water");
    put(site, -2, 4, 41, -2, "minecraft:water");
    put(site, 5, 18, 41, 1, "minecraft:stone");

    built(site);
  }

  @Test
  void aTopRaisedOverTheGroundTurnsNothingBackOnLevelGround() {
    BridgeSite site = wall();
    site.bridge.put("top_up", 2L);

    built(site);

    assertEquals("", column(site, 0, -4));
  }

  @Test
  void aWallSaysItselfWhetherItHasAFace() {
    BridgeSite barrier = wall("std_barrier", GROUND);
    barrier.bridge.put("faces", 1);
    BridgeSite retaining = wall();
    retaining.bridge.put("faces", 0);

    assertTrue(
        rows(solved(barrier)).stream()
            .anyMatch(row -> row.faceMask() != 0 && row.faceMask() != 15));
    assertTrue(rows(solved(retaining)).stream().allMatch(row -> row.faceMask() == 15));
  }

  @Test
  void aWallCanHoldTheGroundOverAFreeFooting() {
    assertFootingFace("none", "back", 1, "38 39 40");
  }

  @Test
  void aWallCanExposeTheFootingOfARetainingType() {
    assertFootingFace("back", "none", 0, "38 39 40 41");
  }

  /// The same wall has the same blocks and formation whether the face comes from its type or its
  /// own members. The extra soil lies over a single column and a pair on both sides.
  private static void assertFootingFace(
      String original, String effective, int choice, String rear) {
    BridgeSite byType = bentFooting(effective);
    BridgeSite byWall = bentFooting(original);
    byWall.bridge.put("faces", choice);

    Solution expected = built(byType);
    Solution actual = built(byWall);

    assertEquals(byType.changes(), byWall.changes());
    assertEquals(rows(expected), rows(actual));
    for (long x : List.of(16L, 19L, 20L)) {
      assertEquals(rear, column(byWall, x, 8));
      assertEquals("38 39 40 41", column(byWall, x, 11));
    }
  }

  private static BridgeSite bentFooting(String face) {
    BridgeSite site =
        terrace(new Position(6, 48, 13), new Position(12, 48, 10), new Position(32, 48, 10));
    site.types +=
        "wall_type bent { part = wall thick = 2 top = line returns = 0 footing = footing"
            + " footing_out = 1 footing_deep = 3 faces = "
            + face
            + " }\n";
    site.bridge.put("type", "bent");
    for (long x : List.of(16L, 19L, 20L)) {
      for (long z : List.of(8L, 11L)) {
        site.blocks.put(new Position(x, GROUND, z), "minecraft:dirt");
        site.blocks.put(new Position(x, GROUND + 1, z), "minecraft:grass_block");
      }
    }
    return site;
  }

  @Test
  void theBearingOfATypeSaysWhatTheWallGoesDownTo() {
    // Six blocks of sand over the rock: rock bears from under it, firm ground is no sand, and
    // with no bearing asked the sand itself will do.
    for (var expected :
        Map.of("rock", "35 36 37 38 39 40", "ground", "35 36 37 38 39 40", "none", "38 39 40")
            .entrySet()) {
      BridgeSite site = wall("soft", GROUND);
      site.types += "wall_type soft { part = wall bearing = " + expected.getKey() + " }\n";
      for (long x = -4; x <= 20; x++) {
        for (long z = -4; z <= 4; z++) {
          for (long y = 35; y <= GROUND; y++) {
            site.blocks.put(new Position(x, y, z), "minecraft:sand");
          }
        }
      }

      built(site);

      assertEquals(expected.getValue(), column(site, 8, 0), expected.getKey());
    }
  }

  @Test
  void aWallAcrossADipGoesDownToBearingInTheDip() {
    BridgeSite site = wall();
    site.bridge.put("top", 1);
    site.ground = (x, _) -> x >= 5 && x <= 9 ? 33 : GROUND;

    built(site);

    assertEquals("34 35 36 37 38 39 40 41", column(site, 7, 0));
    assertEquals("38 39 40 41", column(site, 12, 0));
    assertEquals("minecraft:stone", site.block(7, 33, 0));
  }

  @Test
  void theCrestAndAHeightGiveTwoTopsOnOneLine() {
    BridgeSite crest = wall("std_retaining", 44);
    BridgeSite height = wall("std_retaining", 44);
    height.bridge.put("top_height", 4L);

    built(crest);
    built(height);

    assertEquals("38 39 40 41", column(crest, 8, 0));
    assertEquals("41 42 43 44 45 46 47 48 49", column(height, 8, 0));
  }

  @Test
  void aWallOverGroundThatBearsNothingStops() {
    BridgeSite site = wall();
    site.ground = (x, _) -> x == 7 ? -1 : GROUND;

    assertStop(
        stopped(site),
        "The ground bears nothing under a column of the wall at station 7.",
        ARCH,
        "path");
  }

  @Test
  void aWallThatCannotGoDownForItsCoursesStops() {
    // Rock three deep over a cave, so that it bears at 40 and nowhere under the three courses.
    BridgeSite site = wall();
    site.ground = (x, _) -> x == 7 ? -1 : GROUND;
    for (long z = -2; z <= 1; z++) {
      for (long y = 38; y <= GROUND; y++) {
        site.blocks.put(new Position(7, y, z), "minecraft:stone");
      }
    }

    assertStop(
        stopped(site),
        "The type std_retaining cannot be laid out: nothing bears far enough under the top at"
            + " station 7 for the wall to have its 3 courses there.",
        new Name("std_retaining"),
        "least_courses");
  }

  @Test
  void aWallThroughAKeepBoxStops() {
    BridgeSite site = wall();
    site.bridge.put("keep", List.of(new Box(new Position(8, 39, 0), new Position(8, 39, 0))));

    assertEquals(
        "The structure arch would touch keep box 1, from [8, 39, 0] to [8, 39, 0].",
        stopped(site).reason());
  }

  @Test
  void aTopThatWouldStepTooFarStops() {
    BridgeSite site = wall();
    site.ground = (x, _) -> x >= 8 ? GROUND + 3 : GROUND;

    assertStop(
        stopped(site),
        "The top of arch would step 3 blocks up from station 7 to station 8, and max_step is 1."
            + " Write a larger max_step, set top = line or top_height, or move the line.",
        ARCH,
        "max_step");

    site.bridge.put("max_step", 3L);
    built(site);
    assertEquals("38 39 40 41", column(site, 7, 0));
    // The higher stations go down to the tops of the lower ones.
    assertEquals("40 41 42 43 44", column(site, 8, 0));
  }

  @Test
  void aWallWithOneCourseReachesDownToTheTopsBesideIt() {
    BridgeSite site = wall("shallow", GROUND);
    site.types += "wall_type shallow { part = wall least_courses = 1 }\n";
    site.ground = (x, _) -> x >= 8 ? GROUND + 3 : GROUND;
    site.bridge.put("max_step", 3L);

    built(site);

    assertEquals("40", column(site, 7, 0));
    assertEquals("40 41 42 43", column(site, 8, 0));
    assertEquals("43", column(site, 9, 0));
  }

  @Test
  void aWallBetweenWaterAndDryAirStops() {
    BridgeSite site = wall();
    site.bridge.put("top_height", 3L);
    for (long x = -2; x <= 18; x++) {
      for (long z = 1; z <= 3; z++) {
        site.blocks.put(new Position(x, 41, z), "minecraft:water");
      }
    }

    String reason = stopped(site).reason();

    assertTrue(reason.startsWith("The wall arch would hold the water at ["), reason);
    assertTrue(reason.contains("] back from ["), reason);
  }

  @Test
  void aWallOnASlantThatIsAllThatHoldsWaterStops() {
    // Water on one side of the middle of a slanted wall, which straight across along x or z is
    // wider than the wall is thick.
    BridgeSite site = wall("block", GROUND);
    site.types += "wall_type block { part = wall thick = 3 returns = 0 }\n";
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(12, 40, 12)));
    site.bridge.put("top_height", 3L);
    for (long x = -4; x <= 16; x++) {
      for (long z = x; z <= x + 6; z++) {
        if (x + z >= 8 && x + z <= 16) {
          site.blocks.put(new Position(x, 41, z), "minecraft:water");
        }
      }
    }

    String reason = stopped(site).reason();

    assertTrue(reason.startsWith("The wall arch would hold the water at ["), reason);
  }

  /// A wall along the edge of a terrace, with a pond on it that ends `bank` blocks behind the wall.
  private static BridgeSite terrace(long bank) {
    BridgeSite site = wall();
    site.bridge.put("path", List.of(new Position(0, GROUND, 24), new Position(16, GROUND, 24)));
    site.bridge.put("top_height", 2L);
    site.ground = (_, z) -> z <= 24 ? GROUND : GROUND - 4;
    // Soil over the rock, so that the footing goes in under the pond.
    for (long z = 12; z <= 24; z++) {
      for (long y = GROUND - 2; y <= GROUND; y++) {
        put(site, -4, 20, y, z, "minecraft:dirt");
      }
    }
    for (long z = 12; z <= 22 - bank; z++) {
      put(site, -4, 20, GROUND - 1, z, "minecraft:water");
      put(site, -4, 20, GROUND, z, "minecraft:water");
    }
    return site;
  }

  @Test
  void aReturnThatRunsThroughABankHoldsNoWaterByItself() {
    // The returns run through the bank from the pond toward the body and the drop beyond it, and
    // the bank stays on both sides of each.
    for (long bank = 1; bank <= 4; bank++) {
      solved(terrace(bank));
    }
    // With none of it left, the wall is all there is.
    String reason = stopped(terrace(0)).reason();
    assertTrue(reason.startsWith("The wall arch would hold the water at ["), reason);
  }

  @Test
  void aWallThatRunsFromAPondToADitchHoldsNothingAlongItself() {
    for (String type : List.of("std_retaining", "std_headwall")) {
      BridgeSite site = wall(type, GROUND);
      site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(0, 40, 7)));
      site.bridge.put("top_height", 2L);
      for (long y = GROUND - 1; y <= GROUND; y++) {
        for (long z = -8; z <= -1; z++) {
          put(site, -8, 8, y, z, "minecraft:water");
        }
        for (long z = 8; z <= 14; z++) {
          put(site, -8, 8, y, z, "minecraft:air");
        }
      }

      solved(site);
    }
  }

  @Test
  void whatOnlyAnEndOfAWallHoldsBackStopsNothing() {
    // Water against one end of a short wall that stands free in the air, and air past the other.
    BridgeSite site = wall("std_barrier", GROUND);
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(0, 40, 1)));
    site.bridge.put("top_height", 3L);
    site.bridge.put("returns", 0L);
    site.blocks.put(new Position(0, 41, -1), "minecraft:water");

    solved(site);
  }

  @Test
  void aTopWithSideBySideStepsThatNoHeightsAvoidStops() {
    BridgeSite site = wall("thick", GROUND);
    site.types += "wall_type thick { part = wall thick = 3 returns = 0 top = line }\n";
    // A climb of nearly a block a block on a slant, where each station is a step from the last and
    // the stations two apart stand side by side.
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(20, 60, 7)));
    site.bridge.put("max_grade", new Rational(1, 1));

    String reason = stopped(site).reason();

    assertTrue(reason.startsWith("The top of the wall arch steps "), reason);
  }

  @Test
  void aWallStandsInWaterThatItDoesNotHoldBack() {
    BridgeSite site = wall();
    for (long x = -8; x <= 24; x++) {
      for (long z = -8; z <= 8; z++) {
        for (long y = 41; y <= 42; y++) {
          site.blocks.put(new Position(x, y, z), "minecraft:water");
        }
      }
    }

    built(site);

    assertEquals("38 39 40 41", column(site, 8, 0));
    assertEquals("minecraft:water", site.block(8, 41, 1));
  }

  @Test
  void aNumberOutOfRangeStopsAtItsMember() {
    for (var member :
        Map.of("returns", 65L, "top_up", 385L, "top_height", 0L, "max_step", 0L).entrySet()) {
      BridgeSite site = wall();
      site.bridge.put(member.getKey(), member.getValue());

      Stop stop = stopped(site);

      assertTrue(
          stop.reason().startsWith("The " + member.getKey() + " of arch is " + member.getValue()),
          stop.reason());
      assertEquals(member.getKey(), stop.subject().orElseThrow().member().text());
    }
  }

  private static BridgeSite carrying() {
    BridgeSite site = wall();
    site.road.put("line", List.of(new Position(0, 46, 0), new Position(16, 46, 0)));
    site.road.put("width", 3L);
    site.bridge.remove("path");
    site.bridge.put("carries", "road");
    return site;
  }

  @Test
  void aWallUnderARoadEndsDirectlyUnderItsDeck() {
    BridgeSite site = carrying();

    built(site);

    // The coping is directly under the deck at y 46, and the road's cells are left alone.
    assertEquals("41 42 43 44 45", column(site, 8, 0));
    assertEquals("minecraft:air", site.block(8, 46, 0));
  }

  @Test
  void aWallUnderARoadHasNoTopOfItsOwn() {
    BridgeSite site = carrying();
    site.bridge.put("top_height", 2L);

    assertStop(
        stopped(site),
        "The wall arch has top_height beside carries. Its top is directly under the deck of what it"
            + " carries, so leave top_height out.",
        ARCH,
        "top_height");
  }

  private static List<Formation.Row> rows(Solution solution) {
    return Formation.decode(solution.others().getFirst().data()).rows();
  }

  @Test
  void aRetainingWallAsksForAFaceAlongItsBackAndAColumnAtItsFooting() {
    List<Formation.Row> rows = rows(solved(wall()));

    // Behind the back at z -2 the ground comes up to the top, with the wall to the south of it.
    assertTrue(rows.contains(new Formation.Row(8, -2, 40, 0, 8)), rows.toString());
    // In front, the column that only the footing stands in is held at the ground that is there.
    assertTrue(rows.contains(new Formation.Row(8, 1, 40, 0, 0)), rows.toString());
    assertEquals(17, rows.stream().filter(row -> row.faceMask() != 0).count());
  }

  @Test
  void theGroundBesideAReturnHasAFaceTowardItAndTheGroundUnderItIsHeld() {
    BridgeSite site = wall();
    site.ground = (_, z) -> z < -1 ? 30 : GROUND;

    List<Formation.Row> rows = rows(solved(site));

    // The returns are at x 0 and 1 and at x 15 and 16, from z -4 to -2. The ground held is
    // between them, with a face toward each.
    for (long z = -4; z <= -2; z++) {
      int across = (int) z;
      int north = z == -2 ? 8 : 0;
      assertTrue(rows.contains(new Formation.Row(2, across, 40, 0, 1 | north)), rows.toString());
      assertTrue(rows.contains(new Formation.Row(14, across, 40, 0, 2 | north)), rows.toString());
    }
    // A return's own columns have no face, and are held at the ground that is there, by
    // themselves: the earthwork raises the ground around them.
    assertTrue(rows.contains(new Formation.Row(0, -3, 30, 0, 15)), rows.toString());
    assertTrue(rows.contains(new Formation.Row(16, -3, 30, 0, 15)), rows.toString());
  }

  @Test
  void theCheckIsAskedWhatTheTypeAndTheWallAsk() {
    BridgeSite site = wall("shallow", GROUND);
    site.types +=
        "wall_type shallow { part = wall coping = coping coping_out = 1 least_courses = 2"
            + " bearing = ground returns = 2 }\n";
    site.bridge.put("max_step", 4L);
    var problem = site.problem();

    var design = WallStructure.read(problem, StructureRecord.open(problem).before());
    var asked = design.lay().members().wall().orElseThrow();

    assertEquals(17, asked.stations().size());
    assertEquals(40, asked.stations().get(3).top());
    assertEquals(
        Set.of(new Position(3, 0, 0), new Position(3, 0, -1)), asked.stations().get(3).columns());
    assertEquals(CheckMembers.Bearing.GROUND, asked.bearing());
    assertEquals(2, asked.leastCourses());
    assertEquals(4, asked.maxStep());
    assertTrue(asked.coping());
    assertEquals(1, asked.copingOut());
    assertEquals(2, asked.ends().size());
    assertEquals(new Position(0, 40, -2), asked.ends().getFirst().behind());
    assertEquals(
        Set.of(
            new Position(0, 40, -2),
            new Position(0, 40, -3),
            new Position(1, 40, -2),
            new Position(1, 40, -3)),
        asked.ends().getFirst().returns());
  }

  @Test
  void aBarrierStandsFreeWithEachColumnHeldByItself() {
    BridgeSite site = wall("std_barrier", GROUND);

    Solution solution = built(site);

    assertEquals("41 42 43 44", column(site, 8, 0));
    // A face on all four sides leads no slope away from a column.
    assertTrue(rows(solution).stream().allMatch(row -> row.faceMask() == 15));
  }

  @Test
  void aHollowThatStaysOpenIsNamed() {
    BridgeSite site = wall();
    site.ground = (_, z) -> z < -1 ? 30 : GROUND;

    Solution solution = built(site);

    assertTrue(
        solution
            .summary()
            .contains(
                "The ground behind its start stays below its top past the return, so a hollow stays"
                    + " open there."),
        solution.summary());
    // The wall turns back 3 behind each end.
    assertTrue(column(site, 0, -4).endsWith("40 41"), column(site, 0, -4));
    assertTrue(column(site, 16, -4).endsWith("40 41"), column(site, 16, -4));
    assertEquals("", column(site, 0, -6));
  }

  @Test
  void aHollowThatTheReturnClosesIsNotNamed() {
    BridgeSite site = wall();
    site.ground = (_, z) -> z < -1 && z >= -4 ? 30 : GROUND;

    Solution solution = built(site);

    assertTrue(!solution.summary().contains("hollow"), solution.summary());
    assertTrue(column(site, 0, -4).endsWith("40 41"), column(site, 0, -4));
  }

  @Test
  void aSecondSolveOfABuiltWallGivesTheSameAnswer() {
    BridgeSite site = wall();
    Solution first = built(site);
    first.storeFiles().forEach(store -> site.stores.put(store.name().filename(), store.data()));
    site.files.put("solved", first.data());
    site.files.put("formation", first.others().getFirst().data());

    Solution second = solved(site);

    assertEquals(first.data(), second.data());
    assertEquals(first.others().getFirst().data(), second.others().getFirst().data());
  }

  @Test
  void aMovedWallWritesItsGroundBackIntoWaterOnlyWhileItsPlanIsNotBuilt() {
    BridgeSite site = wall("std_retaining", 44);
    site.build(accepted(site));
    site.bridge.put("path", List.of(new Position(0, 44, 20), new Position(16, 44, 20)));
    // Where the old wall's footing took the rock.
    Position footing = givenGround(accepted(site)).getFirst();
    var water = new BlockState("minecraft:water", Map.of("level", "0"));
    site.put(footing, water);

    Solved unbuilt = accepted(site);

    assertTrue(givenGround(unbuilt).contains(footing), "the old wall still stands");
    site.build(unbuilt);
    site.put(footing, water);
    assertTrue(!givenGround(accepted(site)).contains(footing), "the channel stays");
  }

  /// A line moved away and back before any plan is built, over a cell that water has taken. The
  /// wall sets its own block there again, and no later solve takes the water for a change.
  @Test
  void solvesAgainAndAgainOverWaterThatTookItsCellBeforeAMoveBack() {
    BridgeSite site = wall("std_retaining", 44);
    site.build(accepted(site));
    site.bridge.put("path", List.of(new Position(0, 44, 20), new Position(16, 44, 20)));
    site.put(
        givenGround(accepted(site)).getFirst(),
        new BlockState("minecraft:water", Map.of("level", "0")));
    site.bridge.put("path", List.of(new Position(0, 44, 0), new Position(16, 44, 0)));

    for (int solve = 0; solve < 3; solve++) {
      accepted(site);
    }
  }

  /// The claim on a cell is what a take-out gives back. It stays the ground where the line comes
  /// back before any plan is built, though water runs in the cell by then.
  @Test
  void claimsTheGroundWhereItComesBackOverRunningWaterBeforeThePlan() {
    BridgeSite site = wall("std_retaining", 44);
    Solution first = solved(site);
    site.build(accepted(site));
    site.bridge.put("path", List.of(new Position(0, 44, 20), new Position(16, 44, 20)));
    Position channel = givenGround(accepted(site)).getFirst();
    site.put(channel, new BlockState("minecraft:water", Map.of("level", "8")));
    site.bridge.put("path", List.of(new Position(0, 44, 0), new Position(16, 44, 0)));

    Solution back = solved(site);

    assertEquals(claimed(first, channel), claimed(back, channel));
  }

  private static BlockState claimed(Solution solution, Position at) {
    return Formation.decode(solution.others().getFirst().data()).claims().stream()
        .filter(claim -> claim.x() == at.x() && claim.z() == at.z())
        .filter(claim -> claim.fromY() <= at.y() && at.y() <= claim.toY())
        .findFirst()
        .orElseThrow()
        .original();
  }

  /// A wall of blocks that hold water, as slabs and stairs do, moved back before any plan over a
  /// cell that water has taken, sets its block there waterlogged.
  @Test
  void waterlogsItsBlockWhereItComesBackOverWaterBeforeThePlan() {
    BridgeSite site = wall("std_retaining", 44);
    blocks(site, accepted(site)).values().stream()
        .flatMap(cell -> cell.part().stream())
        .forEach(part -> site.defaults.put(part.content().block(), Map.of("waterlogged", "false")));
    site.build(accepted(site));
    site.bridge.put("path", List.of(new Position(0, 44, 20), new Position(16, 44, 20)));
    Position broken = givenGround(accepted(site)).getFirst();
    site.put(broken, new BlockState("minecraft:water", Map.of("level", "0")));
    site.bridge.put("path", List.of(new Position(0, 44, 0), new Position(16, 44, 0)));

    Solved back = accepted(site);

    assertEquals("true", blocks(site, back).get(broken).state().property("waterlogged", "false"));
  }

  /// The blocks that the sweep and the parts of a solved file set, by cell.
  private static Map<Position, LoweredCell> blocks(BridgeSite site, Solved solved) {
    var laid = solved.cells().stream().filter(cell -> cell.expected() == null).toList();
    var lowered = (Lowered) site.asLowered(StructureForms.forms(solved.line().sweep(), laid));
    return lowered.cells();
  }

  /// Solves the wall and takes the answer, with no plan written.
  private static Solved accepted(BridgeSite site) {
    Solution solution = solved(site);
    solution.storeFiles().forEach(store -> site.stores.put(store.name().filename(), store.data()));
    site.files.put("solved", solution.data());
    site.files.put("formation", solution.others().getFirst().data());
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

  private static List<Position> givenGround(Solved solved) {
    return solved.cells().stream()
        .filter(cell -> cell.part() != null && cell.part().role().equals(StructureRoles.GROUND))
        .map(SolvedCell::at)
        .toList();
  }
}
