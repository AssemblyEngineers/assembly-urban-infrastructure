package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;

/// The solve of a lock, whole, on [LockSite]: every stop, every row of its check, and what it
/// writes. The straight site has its gates at x 0 and x 10, its upper water at Y 64 over a bed at Y
/// 62, its lower water at Y 60 over a bed at Y 58, and walls from x 0 to x 10 at z -4 and -3 and at
/// z 3 and 4.
final class LockSolveTest {
  private static final String SOLID =
      " Checked: clearance_below, cells_allowed, inside_declared_box, removals_allowed,"
          + " chamber_closed, upper_gate_seals, lower_gate_seals, waters_apart, water_as_stated.";

  private static final BlockState IRON = new BlockState("minecraft:iron_block", Map.of());

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  private static void assertStop(LockSite site, String member, String reason) {
    Stop stop = site.stopped().stops().getFirst();
    assertEquals(reason, stop.reason());
    assertEquals(new StopSubject(LockSite.STEP, new Name(member)), stop.subject().orElseThrow());
  }

  /// The block of each cell that a solve plans, by its id.
  private static String block(Map<Position, BlockState> planned, long x, long y, long z) {
    BlockState state = planned.get(at(x, y, z));
    return state == null ? null : state.block().substring("minecraft:".length());
  }

  private static Map<Position, BlockState> planned(LockSite site) {
    return LockSite.planned(site.accept(site.solved()));
  }

  @Test
  void theStraightLockStepsTheCanalDown() {
    var site = LockSite.straight();

    Solution solution = site.solved();
    Map<Position, BlockState> planned = LockSite.planned(site.accept(solution));

    assertEquals(
        "Planned lock step: it steps water from Y 64 (water_body head_water) down to Y 60"
            + " (water_body tail_water). Its chamber is 5 wide and 9 long, its floor at Y 58, and"
            + " holds the lower level. Its walls reach Y 65."
            + SOLID,
        solution.summary());
    // The upper gate over its sill, which goes down as far as the walls beside it.
    assertEquals("dark_oak_planks", block(planned, 0, 65, 0));
    assertEquals("dark_oak_planks", block(planned, 0, 63, 2));
    assertEquals("polished_andesite", block(planned, 0, 62, 0));
    assertEquals("dark_oak_planks", block(planned, 10, 59, -2));
    assertEquals("polished_andesite", block(planned, 10, 58, 0));
    // The chamber holds the lower level over its floor.
    assertEquals("cobblestone", block(planned, 5, 58, 0));
    assertEquals("water", block(planned, 5, 59, 2));
    assertEquals("water", block(planned, 5, 60, -2));
    // The walls, two thick.
    for (long z : new long[] {-4, -3, 3, 4}) {
      assertEquals("stone_bricks", block(planned, 5, 65, z), "z " + z);
      assertEquals("stone_bricks", block(planned, 5, 59, z), "z " + z);
    }
  }

  @Test
  void theChamberCanHoldTheUpperLevel() {
    var site = LockSite.straight();
    site.lock.put("chamber", 1);

    Solution solution = site.solved();
    Map<Position, BlockState> planned = LockSite.planned(site.accept(solution));

    assertTrue(solution.summary().contains("and holds the upper level."), solution.summary());
    for (long y = 59; y <= 64; y++) {
      assertEquals("water", block(planned, 5, y, 0), "y " + y);
    }
  }

  @Test
  void aPathDrawnFromTheLowerWaterSolvesTheSameWay() {
    var forward = LockSite.straight();
    var backward = LockSite.straight();
    backward.lock.put("path", List.of(at(10, 64, 0), at(0, 64, 0)));

    assertEquals(planned(forward), planned(backward));
  }

  @Test
  void theWaterOfTheWorldCountsWithoutMembers() {
    var named = LockSite.straight();
    var world = LockSite.straight();
    world.lock.remove("upper");
    world.lock.remove("lower");
    named.dig();
    world.dig();

    Solution solution = world.solved();

    assertTrue(
        solution.summary().startsWith("Planned lock step: it steps water from Y 64 down to Y 60."),
        solution.summary());
    assertEquals(planned(named), LockSite.planned(world.accept(solution)));
  }

  @Test
  void theBuiltLockSolvesAgainToNoChange() {
    for (long gates : new long[] {0, 1}) {
      var site = LockSite.straight();
      site.lock.put("gates", (int) gates);
      site.build(site.accept(site.solved()));
      site.dig();

      Solved again = site.accept(site.solved());

      LockSite.planned(again)
          .forEach((where, state) ->
              assertEquals(site.now(where), state, "gates " + gates + " at " + where));
    }
  }

  @Test
  void theWaterThatRunsThroughOpenGatesDoesNotStopTheNextSolve() {
    var site = LockSite.straight();
    site.lock.put("gates", 1);
    Solved first = site.accept(site.solved());
    site.build(first);
    site.dig();
    var flowing = new BlockState("minecraft:water", Map.of("level", "1"));
    // The game runs the upper water into the upper opening, down the chamber and out of the lower.
    for (Position where :
        List.of(
            at(0, 63, 0),
            at(0, 64, 1),
            at(1, 61, 0),
            at(1, 63, 0),
            at(2, 61, -1),
            at(9, 61, 0),
            at(10, 61, 0),
            at(11, 61, 0))) {
      site.put(where, flowing);
    }

    Solved again = site.accept(site.solved());

    LockSite.planned(again)
        .forEach((where, state) -> {
          if (!state.equals(LockSite.AIR)) {
            assertEquals(LockSite.planned(first).get(where), state, where.toString());
          }
        });
    // And the solve after that, with the water gone, reads the same again.
    site.build(again);
    site.accept(site.solved());
  }

  @Test
  void openGatesHoldWaterUpToTheLowerOfTheTwoThatMeetThere() {
    var site = LockSite.straight();
    site.lock.put("gates", 1);

    Solution solution = site.solved();
    Map<Position, BlockState> planned = LockSite.planned(site.accept(solution));

    assertTrue(
        solution
            .summary()
            .contains(
                " Warning: gates = none and nothing is bound, so both gates are open and the upper"
                    + " water will run toward the lower. Empty slots: upper_gate, lower_gate."),
        solution.summary());
    assertTrue(
        solution
            .summary()
            .endsWith(". Skipped, the gates being open: upper_gate_seals, lower_gate_seals."),
        solution.summary());
    // The upper opening is over the lower water, so it stays empty. The lower one is under it.
    assertEquals("air", block(planned, 0, 63, 0));
    assertEquals("water", block(planned, 10, 59, 0));
    assertEquals("water", block(planned, 10, 60, 0));
    // That cell was empty already, so the plan says nothing of it.
    assertEquals(null, block(planned, 10, 61, 0));
  }

  @Test
  void aLockWithPartsBoundToItIsNotSaidToBeOpen() {
    var site = LockSite.straight();
    site.lock.put("gates", 1);
    site.bound.add("top_leaf");
    site.bound.add("low_leaf");

    String summary = site.solved().summary();

    assertTrue(
        summary.contains(
            " Its own gates are left out. Bound to it: low_leaf, top_leaf. A gate slot that no"
                + " part fills is open."),
        summary);
    assertTrue(!summary.contains("Warning"), summary);
  }

  @Test
  void aPartsBlockInASolidGateStopsNothingOnceTheLockIsBuilt() {
    var site = LockSite.straight();
    site.build(site.accept(site.solved()));
    assertEquals(0, site.asked, "a solid lock with nothing in its gates");
    assertEquals(List.of(), site.queried, "nothing stands there that the lock did not set");
    part(site, "top_leaf", at(0, 63, 0), at(0, 64, 0));

    Solved solved = site.accept(site.solved());
    Map<Position, BlockState> planned = LockSite.planned(solved);

    assertEquals("minecraft:dark_oak_planks", planned.get(at(0, 63, 0)).block());
    assertEquals("minecraft:dark_oak_planks", planned.get(at(0, 64, 0)).block());
    assertEquals(List.of(at(0, 63, 0), at(0, 64, 0)), site.queried.getFirst());
    assertEquals(planned, LockSite.planned(site.accept(site.solved())), "and it stays settled");
  }

  @Test
  void aPartsBlockInAnOpenGateStopsNothingOnceTheLockIsBuilt() {
    var site = LockSite.straight();
    site.lock.put("gates", 1);
    site.build(site.accept(site.solved()));
    // One cell that the lock filled with water, and one that it left empty.
    part(site, "low_leaf", at(10, 59, 0), at(10, 61, 0));

    Map<Position, BlockState> planned = LockSite.planned(site.accept(site.solved()));

    assertEquals("water", block(planned, 10, 59, 0));
  }

  @Test
  void aBlockThatNoBoundPartBuiltStopsAndIsNamed() {
    var site = LockSite.straight();
    site.build(site.accept(site.solved()));
    part(site, "top_leaf", at(0, 63, 0));
    // The same block as the part's, placed by hand.
    site.put(at(0, 64, 0), IRON);

    var stopped = site.stopped();

    assertEquals(
        "The lock step has minecraft:iron_block at [0, 64, 0] in a gate column. It is neither what"
            + " the lock set there nor known to be built by a part that is bound to the lock, so the"
            + " solve does not write over it. Put minecraft:dark_oak_planks back there. A part's"
            + " blocks are known while the part is in the design and the site holds the receipt of"
            + " the plan that placed them. For the blocks of a part that you took out of the design,"
            + " roll that plan back, or restore the lock's blocks by hand.",
        stopped.summary());
    assertEquals(new Box(at(0, 64, 0), at(0, 64, 0)), stopped.stops().getFirst().box());
  }

  @Test
  void theBlockOfAnElementThatIsNotBoundToTheLockStops() {
    var site = LockSite.straight();
    site.build(site.accept(site.solved()));
    part(site, "top_leaf", at(0, 63, 0));
    site.bound.clear();

    String reason = site.stopped().summary();

    assertTrue(
        reason.startsWith("The lock step has minecraft:iron_block at [0, 63, 0] in a gate"),
        reason);
  }

  @Test
  void theStopCountsTheBlocksThatArePlacedByHandAndLeavesOutAPartsOwn() {
    var site = LockSite.straight();
    site.lock.put("gates", 1);
    site.build(site.accept(site.solved()));
    part(site, "low_leaf", at(10, 59, 0));
    site.put(at(10, 61, 0), IRON);
    site.put(at(10, 62, 0), IRON);

    String reason = site.stopped().summary();

    assertTrue(
        reason.startsWith(
            "The lock step has minecraft:iron_block at [10, 61, 0], the first of 2 such blocks"
                + " there, in a gate column."),
        reason);
    assertTrue(reason.contains(" Clear that cell, and do the same at each of the others."), reason);
  }

  @Test
  void aBrokenBlockOfAGateStopsWithTheBlockToPutBack() {
    var site = LockSite.straight();
    site.build(site.accept(site.solved()));
    site.put(at(0, 63, 0), LockSite.AIR);

    String reason = site.stopped().summary();

    assertTrue(reason.startsWith("The lock step has minecraft:air at [0, 63, 0]"), reason);
    assertTrue(reason.contains(" Put minecraft:dark_oak_planks back there."), reason);
  }

  @Test
  void waterThatRunsWhereAGateStoodStopsWithTheBlockToPutBack() {
    var site = LockSite.straight();
    site.build(site.accept(site.solved()));
    site.put(at(0, 63, 0), new BlockState("minecraft:water", Map.of("level", "1")));

    String reason = site.stopped().summary();

    assertTrue(reason.startsWith("The lock step has minecraft:water at [0, 63, 0]"), reason);
    assertTrue(reason.contains(" Put minecraft:dark_oak_planks back there."), reason);
  }

  @Test
  void aLockWhosePlanWasRolledBackAsksNobodyWhoBuiltItsGates() {
    var site = LockSite.straight();
    Solved first = site.accept(site.solved());
    Map<Position, BlockState> before = new LinkedHashMap<>();
    LockSite.planned(first).keySet().forEach(at -> before.put(at, site.now(at)));
    site.build(first);
    before.forEach(site::put);
    site.bound.add("top_leaf");

    Solved again = site.accept(site.solved());

    assertEquals(LockSite.planned(first), LockSite.planned(again));
    assertEquals(List.of(), site.queried);
  }

  /// Binds a part and puts its blocks, of which the Engine then knows that the part built them.
  private static void part(LockSite site, String name, Position... cells) {
    site.bound.add(name);
    for (Position at : cells) {
      site.put(at, IRON);
      site.builders.put(at, new Builder(new Name(name), true));
    }
  }

  private static Formation.Claim claim(Solution solution, Position at) {
    return Formation.decode(solution.others().getFirst().data()).claims().stream()
        .filter(claim -> claim.x() == at.x() && claim.z() == at.z())
        .filter(claim -> claim.fromY() <= at.y() && at.y() <= claim.toY())
        .findFirst()
        .orElseThrow();
  }

  @Test
  void theWallsAndTheSolidGatesSealInTheFormation() {
    Solution solution = LockSite.straight().solved();

    // A wall beside the chamber, a cell of each gate and the sill under one, up to the upper level.
    assertTrue(claim(solution, at(5, 64, 3)).sealing());
    assertTrue(claim(solution, at(0, 63, 0)).sealing());
    assertTrue(claim(solution, at(10, 60, 0)).sealing());
    assertTrue(claim(solution, at(10, 58, 0)).sealing());
    assertTrue(!claim(solution, at(0, 63, 0)).spill());
  }

  @Test
  void anOpenGateIsASpillInTheFormation() {
    var site = LockSite.straight();
    site.lock.put("gates", 1);

    Solution solution = site.solved();

    // The empty opening over the lower water and the water under it.
    assertTrue(claim(solution, at(0, 63, 0)).spill());
    assertTrue(claim(solution, at(10, 59, 0)).spill());
    assertTrue(!claim(solution, at(0, 63, 0)).sealing());
    assertTrue(claim(solution, at(5, 64, 3)).sealing());
  }

  @Test
  void aBlockInAGateWithNothingBoundStops() {
    var site = LockSite.straight();
    site.build(site.accept(site.solved()));
    site.put(at(0, 63, 0), IRON);

    String reason = site.stopped().summary();

    assertTrue(
        reason.startsWith("The lock step has minecraft:iron_block at [0, 63, 0] in a gate"),
        reason);
    assertEquals(0, site.asked);
  }

  @Test
  void aLockTakesNoLineOfAnotherKind() {
    var site = LockSite.straight();
    site.lock.put("max_grade", 1L);

    assertStop(
        site,
        "max_grade",
        "The lock step has max_grade. A lock stands on a straight path of its own between two"
            + " points, so leave max_grade out.");
  }

  @Test
  void aLockNeedsAPathOfTwoPoints() {
    var site = LockSite.straight();
    site.lock.remove("path");
    assertEquals(
        "The lock step has no path. Give it two points, the upper gate's and the lower's.",
        site.stopped().summary());

    site.lock.put("path", List.of(at(0, 64, 0), at(5, 64, 0), at(10, 64, 3)));
    assertStop(
        site,
        "path",
        "The path of the lock step has 3 points. A lock is straight, from one point at its upper"
            + " gate to one at its lower gate.");

    site.lock.put("path", List.of(at(0, 64, 0), at(500, 64, 0)));
    assertStop(site, "path", "A point of the path of step is outside the site.");

    site.lock.put("path", List.of(at(0, 64, 0), at(0, 60, 0)));
    assertStop(site, "path", "The two points of the path of step are in one column.");
  }

  @Test
  void aPathWithNoRoomForAChamberStops() {
    var site = LockSite.straight();
    site.lock.put("path", List.of(at(0, 64, 0), at(1, 64, 0)));
    site.channel("tail_water", 2, 30, 60, false);

    assertStop(
        site,
        "path",
        "The path of step is too short: between gates 1 thick there is no chamber. Make it 2"
            + " blocks long at the least, along x or z.");
  }

  @Test
  void theTypeHasToBeALockType() {
    var site = LockSite.straight();
    site.lock.put("type", "std_retaining");

    assertStop(site, "type", "The element std_retaining, named as a type, is not a lock_type.");
  }

  @Test
  void aNumberOutOfRangeStopsAtTheElementThatGivesIt() {
    var site = LockSite.straight();
    site.lock.put("clear_width", 65L);
    Stop own = site.stopped().stops().getFirst();
    assertEquals("The clear_width of step is 65, and it is from 1 to 64.", own.reason());
    assertEquals(
        new StopSubject(LockSite.STEP, new Name("clear_width")), own.subject().orElseThrow());

    site.lock.remove("clear_width");
    site.types = "\nlock_type deep { gate_thick = 9 }\n";
    site.lock.put("type", "deep");
    Stop typed = site.stopped().stops().getFirst();
    assertEquals("The gate_thick of deep is 9, and it is from 1 to 8.", typed.reason());
    assertEquals(
        new StopSubject(new Name("deep"), new Name("gate_thick")), typed.subject().orElseThrow());
  }

  @Test
  void theKitHasToDrawEveryRoleInWholeBlocks() {
    var site = LockSite.straight();
    site.lock.put("section", "weir");
    assertStop(site, "section", "The kit test has no section weir.");

    site.lock.remove("section");
    site.kit.remove("sill");
    assertStop(
        site,
        "path",
        "The section lock draws no block of the role sill. A lock takes its wall,"
            + " floor, sill and gate from it.");

    site.kit.put("sill", "minecraft:sand");
    assertStop(
        site,
        "path",
        "The lock step cannot hold water: minecraft:sand of the kit test lets water by or falls."
            + " Its walls, floor, sills and gates need whole blocks that do not fall.");
  }

  @Test
  void aNamedElementHasToBeAWaterBodyWithAFootprint() {
    var site = LockSite.straight();
    site.lock.put("upper", "std_lock");
    assertStop(site, "upper", "The element std_lock, named in upper, is not a water_body.");

    site.lock.put("upper", "head_water");
    site.channels.put(
        "head_water", new LockSite.Channel(List.of(at(-20, 0, 0), at(-1, 0, 0)), 3, 64, 0, false));
    assertStop(site, "upper", "The depth of head_water is 0, and a water body is 1 deep at least.");

    site.channels.put("head_water", new LockSite.Channel(List.of(at(-1, 0, 0)), 3, 64, 2, false));
    assertStop(
        site,
        "upper",
        "The points of head_water give no footprint. Solve the earthwork that digs it to see why.");
  }

  @Test
  void twoBodiesAtOneEndStop() {
    var site = LockSite.straight();
    site.channel("tail_water", -20, 30, 60, false);

    assertStop(
        site,
        "path",
        "Both water_bodies that the lock step names reach the end at [0, 64, 0]. Keep the upper"
            + " water at one end and the lower at the other.");
  }

  @Test
  void anEndWithoutWaterStops() {
    var site = LockSite.straight();
    site.lock.remove("lower");

    assertStop(
        site,
        "path",
        "No water is past the last point of the path of step, at [10, 64, 0]. Take the point to the"
            + " water's edge, or name the water_body there in upper or lower.");
  }

  @Test
  void twoWatersAtOneLevelStop() {
    var site = LockSite.straight();
    site.channel("tail_water", 11, 30, 64, false);

    assertStop(
        site,
        "path",
        "The water at both ends of the lock step stands at Y 64. A lock steps from one level to"
            + " another, so it needs two.");
  }

  @Test
  void aNamedBodyThatDoesNotReachItsGateStopsThoughWaterStandsThere() {
    var site = dug();
    site.channel("far_water", 40, 60, 60, false);
    site.lock.put("lower", "far_water");

    String reason = site.stopped().summary();

    assertTrue(
        reason.startsWith(
            "The lower water of step, far_water at Y 60, does not reach the gate below the lock"),
        reason);
  }

  @Test
  void aBodyNamedForTheOtherLevelStops() {
    var site = LockSite.straight();
    site.lock.put("upper", "tail_water");
    site.lock.put("lower", "head_water");

    assertStop(
        site,
        "upper",
        "The upper water of step, tail_water at Y 60, does not reach the gate above the lock, at"
            + " [0, 64, 0], where the water is at Y 64. Its water has to lie just past that point,"
            + " on the side away from the chamber.");
  }

  @Test
  void aColumnWithNothingToStandOnStops() {
    var site = LockSite.straight();
    for (long y = 0; y <= 55; y++) {
      site.blocks.put(at(5, y, 3), LockSite.AIR);
    }

    Stop stop = site.stopped().stops().getFirst();

    assertEquals(
        "Nothing bears under the lock step at [5, 56, 3]: it stands on rock three blocks deep below"
            + " Y 57. Move the lock, or give its type another bearing.",
        stop.reason());
    assertEquals(new Box(at(5, 56, 3), at(5, 56, 3)), stop.box());
  }

  @Test
  void aHeadWallThatCannotBeTiedInStops() {
    var site = LockSite.straight();
    // The upper side lies under its water as far as the site goes, past the canal.
    site.lock.remove("upper");
    site.dig();
    site.ground = (x, z) -> x <= 1 && Math.abs(z) > 1 ? 63 : x <= 0 ? 64 : Math.max(60, 64 - x);

    site.bounds = new Box(at(-64, 0, -100), at(127, 127, 100));

    String reason = site.stopped().summary();

    assertTrue(
        reason.startsWith(
            "The head wall at the upper gate of step cannot be tied in: 64 blocks out, water still"
                + " gets past its end at "),
        reason);

    site.bounds = new Box(at(-64, 0, -20), at(127, 127, 20));
    String edge = site.stopped().summary();
    assertTrue(
        edge.startsWith(
            "The head wall at the upper gate of step cannot be tied in: at the edge of the site,"
                + " water still gets past its end at "),
        edge);
  }

  /// A solve whose lowering leaves out or adds cells, which the check has to find.
  private static String failing(LockSite site, Predicate<Position> dropped, Position added) {
    site.relaid =
        lowering -> {
          var cells = new LinkedHashMap<Position, LoweredCell>(((Lowered) lowering).cells());
          cells.keySet().removeIf(dropped);
          if (added != null) {
            cells.put(
                added, new LoweredCell(LockSite.WATER, cells.values().iterator().next().part()));
          }
          return new Lowered(cells, Map.of());
        };
    return site.stopped().summary();
  }

  private static LockSite dug() {
    var site = LockSite.straight();
    site.dig();
    return site;
  }

  @Test
  void aHoleInAChamberWallFailsTheChamberRow() {
    var site = dug();
    site.ground = (x, z) -> x <= 0 ? 64 : x < 10 && Math.abs(z) >= 3 ? 58 : 60;

    String reason = failing(site, at -> at.x() == 5 && at.y() == 60 && at.z() >= 3, null);

    assertTrue(reason.contains(" fail the check chamber_closed."), reason);
  }

  /// The straight site with no rock as high as the gates' sills, so that a cell left out of a gate
  /// is empty.
  private static LockSite low() {
    var site = dug();
    site.ground =
        (x, z) -> {
          if (Math.abs(z) <= 2 && x == 0) {
            return 62;
          }
          return Math.abs(z) <= 2 && x == 10 ? 58 : x <= 0 ? 64 : 60;
        };
    return site;
  }

  @Test
  void aHoleInAGateFailsItsRow() {
    String upper = failing(low(), at(0, 63, 0)::equals, null);
    // The hole lets the chamber's water out too.
    assertTrue(upper.contains("upper_gate_seals"), upper);
    assertTrue(upper.contains("[0, 63, 0]"), upper);

    String lower = failing(low(), at(10, 59, 1)::equals, null);
    assertTrue(lower.contains("lower_gate_seals"), lower);
  }

  @Test
  void aWayRoundTheUpperGateFailsTheWatersApartRow() {
    // The wall beside the upper gate lets the upper water through to the chamber.
    var site = LockSite.straight();
    site.channels.put(
        "head_water", new LockSite.Channel(List.of(at(-20, 0, 0), at(-1, 0, 0)), 9, 64, 2, true));
    site.ground =
        (x, z) -> {
          if (x == 0 && (Math.abs(z) == 3 || Math.abs(z) == 4)) {
            return 58;
          }
          return x <= 0 ? 64 : x <= 6 && Math.abs(z) >= 3 ? 58 : 60;
        };
    String reason = failing(site, at -> at.z() >= 3 && at.x() <= 1 && at.y() == 63, null);

    assertTrue(reason.contains("waters_apart"), reason);
  }

  @Test
  void waterThatTheLockDoesNotStateFailsItsRow() {
    String reason = failing(dug(), _ -> false, at(5, 64, 0));

    assertTrue(reason.contains(" fail the check water_as_stated."), reason);
    assertTrue(reason.contains("[5, 64, 0]"), reason);
  }

  @Test
  void aBlockOfSomebodyElsesStopsTheSolve() {
    var site = dug();
    site.blocks.put(at(5, 62, 3), new BlockState("minecraft:oak_planks", Map.of()));

    String reason = site.stopped().summary();

    assertTrue(reason.contains("[5, 62, 3]"), reason);
  }

  @Test
  void aProtectedBoxStopsTheSolve() {
    var site = dug();
    site.protections.add(new Box(at(4, 40, -5), at(6, 80, 5)));

    assertTrue(site.stopped().summary().contains("protect"), site.stopped().summary());
  }

  @Test
  void aSlantStepsItsChamberToOneSide() {
    var site = LockSite.straight();
    site.lock.put("path", List.of(at(0, 64, 0), at(10, 64, 3)));
    site.channels.put(
        "tail_water", new LockSite.Channel(List.of(at(11, 0, 3), at(30, 0, 3)), 3, 60, 2, true));
    site.dig();
    var rows = new HashMap<Long, Long>();

    planned(site)
        .forEach((where, state) -> {
          if (where.y() == 60 && state.block().equals("minecraft:water")) {
            rows.merge(where.x(), 1L, Long::sum);
          }
        });

    for (long x = 1; x <= 9; x++) {
      assertEquals(5, rows.get(x), "x " + x);
    }
  }
}
