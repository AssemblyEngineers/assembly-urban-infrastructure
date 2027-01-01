package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Lock;
import urban_infrastructure.LockForms;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedInputs;

/// The solve of a lock, whole, on [LockSite]: every stop, every row of its check, and what it
/// writes. The straight site has its gates at x 0 and x 10, its upper water at Y 64 over a bed at Y
/// 62, its lower water at Y 60 over a bed at Y 58, and walls from x 0 to x 10 at z -4 and -3 and at
/// z 3 and 4.
final class LockSolveTest {
  private static final String SOLID =
      " Checked: clearance_below, cells_allowed, inside_declared_box, removals_allowed,"
          + " chamber_closed, upper_gate_seals, lower_gate_seals, waters_apart, water_as_stated,"
          + " water_unchanged.";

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
    assertTrue(!solution.summary().contains("in the lock's file"), solution.summary());
    assertTrue(
        solution
            .summary()
            .endsWith(". Skipped, the gates being open: upper_gate_seals, lower_gate_seals."),
        solution.summary());
    // The upper opening is over the lower water, so it stays empty. The lower one is under it.
    assertEquals("air", block(planned, 0, 63, 0));
    assertEquals("water", block(planned, 10, 59, 0));
    assertEquals("water", block(planned, 10, 60, 0));
    // That cell was empty already. Water runs through it, so the solve names it all the same, and
    // the Engine writes nothing to a cell that holds what it is set to.
    assertEquals("air", block(planned, 10, 61, 0));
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
                + " part fills is open. A part that fills one has to be in the lock's file, below"
                + " the lock."),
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
            + " blocks are known while the part is in the design and the assembly holds "
            + "the receipt of"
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
    assertStop(site, "path", "A point of the path of step is outside the assembly.");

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
        "The path of step is too short: between gates 1 thick there is no chamber. Make it 3"
            + " blocks long at the least, along x or z.");

    site.lock.put("path", List.of(at(0, 64, 0), at(2, 64, 0)));
    site.channel("tail_water", 3, 30, 60, false);
    site.solved();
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
            "The head wall at the upper gate of step cannot be tied in: at the edge of "
                + "the assembly,"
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
  void aPartsBlockAnywhereInTheWaterwayStopsNothing() {
    for (int gates : new int[] {0, 1}) {
      var site = LockSite.straight();
      site.types = "\nlock_type thick { gate_thick = 2 }\n";
      site.lock.put("type", "thick");
      site.lock.put("gates", gates);
      site.build(site.accept(site.solved()));
      // Both rows of the upper gate, which an open lock leaves empty here and of which only the
      // first has places of the slot, and a cell of the chamber's water.
      part(site, "top_leaf", at(0, 63, 0), at(1, 63, 0), at(3, 59, 0));

      Map<Position, BlockState> planned = planned(site);

      // Of a cell that was empty before an open lock, the plan says nothing.
      String there = gates == 0 ? "dark_oak_planks" : null;
      assertEquals(there, block(planned, 1, 63, 0), "gates " + gates);
      assertEquals("water", block(planned, 3, 59, 0), "gates " + gates);
    }
  }

  /// Why the solve stops at a block that the history takes for changed.
  private static final String CHANGED = "This block changed since the Saved solution was accepted.";

  @Test
  void aBlockInTheChamberThatNoBoundPartBuiltStopsAsBefore() {
    var site = LockSite.straight();
    site.build(site.accept(site.solved()));
    site.bound.add("top_leaf");
    site.put(at(5, 59, 0), IRON);

    Stop stop = site.stopped().stops().getFirst();

    assertTrue(stop.reason().startsWith(CHANGED), stop.reason());
    assertEquals(new Box(at(5, 59, 0), at(5, 59, 0)), stop.box());
  }

  @Test
  void aBoundPartsBlockInTheFloorStillStops() {
    var site = LockSite.straight();
    site.build(site.accept(site.solved()));
    part(site, "top_leaf", at(5, 58, 0));

    Stop stop = site.stopped().stops().getFirst();

    assertTrue(stop.reason().startsWith(CHANGED), stop.reason());
    assertEquals(new Box(at(5, 58, 0), at(5, 58, 0)), stop.box());
    assertEquals(List.of(), site.queried, "the floor is nobody's to build in");
  }

  @Test
  void thePlantsOverALockAreClearedAndKeptInItsRecord() {
    var site = LockSite.straight();
    var grass = new BlockState("minecraft:grass", Map.of());
    site.put(at(5, 61, 0), grass);
    site.put(at(5, 61, 1), new BlockState("minecraft:poppy", Map.of()));
    site.put(at(5, 61, -1), new BlockState("minecraft:snow", Map.of("layers", "1")));
    site.put(at(5, 61, 3), grass);

    Solution solution = site.solved();
    Map<Position, BlockState> planned = LockSite.planned(site.accept(solution));

    for (long z = -1; z <= 1; z++) {
      assertEquals("air", block(planned, 5, 61, z), "z " + z);
    }
    assertEquals("stone_bricks", block(planned, 5, 61, 3));
    assertEquals(grass, claim(solution, at(5, 61, 0)).original());
  }

  @Test
  void sandBanksThatHoldTheWaterSolve() {
    var site = dug();
    var sand = new BlockState("minecraft:sand", Map.of());
    for (long x = -10; x <= 14; x++) {
      for (long z = 2; z <= 12; z++) {
        for (long y = 59; y <= site.ground.applyAsLong(x, z); y++) {
          site.blocks.put(at(x, y, z), sand);
          site.blocks.put(at(x, y, -z), sand);
        }
      }
    }

    site.solved();
  }

  @Test
  void aPointInANamedWaterStopsWithTheLandBesideIt() {
    var site = LockSite.straight();
    site.lock.put("path", List.of(at(-2, 64, 0), at(10, 64, 0)));
    assertStop(
        site,
        "path",
        "The first point of the path of step, at [-2, 64, 0], lies in the water of head_water. Each"
            + " point of a lock's path has to be on land beside its water: move this one to"
            + " [0, 64, 0].");

    site.lock.put("path", List.of(at(0, 64, 0), at(11, 64, 0)));
    assertStop(
        site,
        "path",
        "The last point of the path of step, at [11, 64, 0], lies in the water of tail_water. Each"
            + " point of a lock's path has to be on land beside its water: move this one to"
            + " [10, 64, 0].");

    site.lock.put("path", List.of(at(0, 64, 0), at(10, 64, 0)));
    site.lock.remove("lower");
    site.channel("head_water", -20, 30, 64, false);
    assertStop(
        site,
        "path",
        "The first point of the path of step, at [0, 64, 0], lies in the water of head_water. Each"
            + " point of a lock's path has to be on land beside its water: move the path out of"
            + " it.");
  }

  /// The straight site under a hill from gate to gate.
  private static LockSite hill() {
    var site = dug();
    site.ground = (x, _) -> x < 0 ? 64 : x <= 10 ? 70 : 60;
    return site;
  }

  @Test
  void theChamberIsKeptClearOfAnEarthworksGroundUpToTheHill() {
    Solution solution = hill().solved();

    var rows = Formation.decode(solution.others().getFirst().data()).rows();

    var chamber = rows.stream().filter(row -> row.x() == 5 && row.z() == 0).findFirst();
    assertEquals(58, chamber.orElseThrow().topY());
    assertEquals(12, chamber.orElseThrow().clearAbove());
  }

  @Test
  void aHillOverTheLockIsTakenFromTheChamberAndFromOverTheGates() {
    Map<Position, BlockState> planned = planned(hill());

    for (long x : new long[] {0, 5, 10}) {
      assertEquals("air", block(planned, x, 66, 0), "x " + x);
      assertEquals("air", block(planned, x, 70, 0), "x " + x);
    }
  }

  @Test
  void waterOfNeitherSideOverOrBesideTheCutFailsItsRow() {
    var over = hill();
    over.blocks.put(at(5, 70, 0), LockSite.WATER);
    var beside = hill();
    beside.blocks.put(at(5, 68, 3), LockSite.WATER);
    // Lower than the upper level, but with no way to either water.
    var buried = hill();
    buried.blocks.put(at(5, 62, 0), LockSite.WATER);

    for (var each :
        Map.of(over, "[5, 70, 0]", beside, "[5, 68, 3]", buried, "[5, 62, 0]").entrySet()) {
      String reason = each.getKey().stopped().summary();
      assertTrue(reason.contains(" fail the check water_unchanged."), reason);
      assertTrue(reason.contains(each.getValue()), reason);
    }
  }

  @Test
  void waterThatRunsIntoTheCutFromOneOfTheTwoDoesNotFail() {
    var site = hill();
    for (long x = 0; x <= 3; x++) {
      site.blocks.put(at(x, 64, 0), LockSite.WATER);
    }

    site.solved();
  }

  private static BlockState half(String plant, String half) {
    return new BlockState("minecraft:" + plant, Map.of("half", half));
  }

  /// The plants of two blocks on the ground of a lock, by the cell of the lower half: over the
  /// upper gate, the chamber, a wall and the lower gate.
  private static Map<Position, String> tallPlants(long ground) {
    return Map.of(
        at(0, ground + 1, 0), "peony",
        at(5, ground + 1, 0), "tall_grass",
        at(5, ground + 1, 3), "lilac",
        at(10, ground + 1, 1), "large_fern");
  }

  /// Moves the straight lock and its two waters to another z.
  private static void move(LockSite site, long z) {
    site.lock.put("path", List.of(at(0, 64, z), at(10, 64, z)));
    site.channels.put(
        "head_water", new LockSite.Channel(List.of(at(-20, 0, z), at(-1, 0, z)), 3, 64, 2, false));
    site.channels.put(
        "tail_water", new LockSite.Channel(List.of(at(11, 0, z), at(30, 0, z)), 3, 60, 2, false));
  }

  private static Map<Position, BlockState> rebuild(LockSite site) {
    Solved solved = site.accept(site.solved());
    site.build(solved);
    return LockSite.planned(solved);
  }

  /// The ground is level with the upper water, then with the walls' top, then a hill over them.
  @Test
  void tallPlantsOnTheGroundAreTakenWithTheLockAndComeBackWhenItMoves() {
    for (long ground : new long[] {64, 65, 70}) {
      var site = LockSite.straight();
      site.ground = (x, _) -> x <= 10 ? ground : 60;
      Map<Position, String> plants = tallPlants(ground);
      plants.forEach((lower, plant) -> {
        site.blocks.put(lower, half(plant, "lower"));
        site.blocks.put(at(lower.x(), lower.y() + 1, lower.z()), half(plant, "upper"));
      });
      // Over a wall that stops under the ground, nothing is touched.
      Position untouched = at(5, ground + 1, 3);
      Predicate<Position> taken = lower -> ground < 70 || !lower.equals(untouched);

      for (int gates : new int[] {0, 1, 0}) {
        site.lock.put("gates", gates);
        rebuild(site);
        for (Position lower : plants.keySet()) {
          for (long y = lower.y(); y <= lower.y() + 1; y++) {
            Position where = at(lower.x(), y, lower.z());
            String there = site.now(where).block();
            assertEquals(
                !taken.test(lower), there.equals("minecraft:" + plants.get(lower)), where + there);
          }
        }
      }

      for (long z : new long[] {20, 0, 20}) {
        move(site, z);
        rebuild(site);
      }
      plants.forEach((lower, plant) -> {
        Position upper = at(lower.x(), lower.y() + 1, lower.z());
        assertEquals(half(plant, "lower"), site.now(lower), ground + " at " + lower);
        assertEquals(half(plant, "upper"), site.now(upper), ground + " at " + upper);
      });
    }
  }

  @Test
  void aBoundPartAsThickAsItsGateOrReachingIntoTheChamberStopsNothing() {
    for (int gates : new int[] {0, 1}) {
      for (int thick = 1; thick <= 3; thick++) {
        for (int chamber : new int[] {0, 1}) {
          String how = "gates " + gates + " thick " + thick + " chamber " + chamber;
          for (int rows = 1; rows <= thick + 1; rows++) {
            boundPartSolves(gates, thick, chamber, 0, rows, 63, how + " upper " + rows);
          }
          boundPartSolves(gates, thick, chamber, 11 - thick, 11, 59, how + " lower");
        }
      }
    }
  }

  /// Solves a built lock again with a part's block in some rows of it, from a height up to 65.
  private static void boundPartSolves(
      int gates, int thick, int chamber, int from, int to, int bottom, String how) {
    var site = LockSite.straight();
    site.types = "\nlock_type t { gate_thick = " + thick + " }\n";
    site.lock.put("type", "t");
    site.lock.put("gates", gates);
    site.lock.put("chamber", chamber);
    site.build(site.accept(site.solved()));
    site.dig();
    var cells = new ArrayList<Position>();
    for (long x = from; x < to; x++) {
      for (long z = -2; z <= 2; z++) {
        for (long y = bottom; y <= 65; y++) {
          cells.add(at(x, y, z));
        }
      }
    }
    part(site, "leaf", cells.toArray(Position[]::new));

    Outcome outcome = site.solve();

    assertTrue(
        outcome instanceof Solution,
        () -> how + ": " + (outcome instanceof Stopped stopped ? stopped.summary() : outcome));
  }

  @Test
  void aStoneThatSomebodyPutsInAnEmptyCellOfTheChamberStopsTheSolve() {
    var site = LockSite.straight();
    site.build(site.accept(site.solved()));
    site.put(at(5, 63, 0), LockSite.STONE);

    Stop stop = site.stopped().stops().getFirst();

    assertTrue(stop.reason().startsWith(CHANGED), stop.reason());
    assertEquals(new Box(at(5, 63, 0), at(5, 63, 0)), stop.box());
  }

  @Test
  void aPondWhereTheChamberGoesStopsWithWhatToDo() {
    var site = LockSite.straight();
    site.ground = (x, _) -> x <= 0 ? 64 : x <= 10 ? 62 : 60;
    for (long x = 3; x <= 6; x++) {
      for (long z = -1; z <= 1; z++) {
        site.blocks.put(at(x, 61, z), LockSite.WATER);
        site.blocks.put(at(x, 62, z), LockSite.WATER);
      }
    }

    String reason = site.stopped().summary();

    assertTrue(reason.contains(" fail the check water_unchanged."), reason);
    assertTrue(reason.contains(" Drain that water or move the lock. Cells ["), reason);
  }

  @Test
  void waterThatRunsIntoTheCutFromTheLowerWaterDoesNotFail() {
    var site = hill();
    // Past the lower gate, where the lock takes nothing: the water joins the lower side alone.
    for (long x = 8; x <= 11; x++) {
      site.blocks.put(at(x, 62, 0), LockSite.WATER);
    }

    site.solved();
  }

  /// The upper water is a river of the world, which has sea plants all along the row at the gate.
  @Test
  void theSeaPlantsOfARiverAreItsWater() {
    var site = hill();
    site.lock.remove("upper");
    for (long z = -1; z <= 1; z++) {
      site.blocks.put(at(-1, 63, z), new BlockState("minecraft:kelp_plant", Map.of()));
      site.blocks.put(at(-1, 64, z), new BlockState("minecraft:seagrass", Map.of()));
    }
    for (long x = 0; x <= 3; x++) {
      site.blocks.put(at(x, 64, 0), LockSite.WATER);
    }

    site.solved();
  }

  @Test
  void aHeadWallRunsOnWhileItsWaterLiesBeforeTheNextColumn() {
    var site = LockSite.straight();
    site.channels.put(
        "head_water", new LockSite.Channel(List.of(at(-20, 0, 0), at(-1, 0, 0)), 13, 64, 2, false));

    Map<Position, BlockState> planned = planned(site);

    assertEquals("stone_bricks", block(planned, 0, 63, -6));
    assertEquals("stone_bricks", block(planned, 0, 63, 6));
  }

  @Test
  void theWallsOfASlantStandOutFromEveryStepOfItsWater() {
    for (long aside : new long[] {-3, 3}) {
      var site = LockSite.straight();
      site.lock.put("path", List.of(at(0, 64, 0), at(10, 64, aside)));
      site.channels.put(
          "tail_water",
          new LockSite.Channel(List.of(at(11, 0, aside), at(30, 0, aside)), 3, 60, 2, true));
      site.dig();

      Map<Position, BlockState> planned = planned(site);

      planned.forEach((where, state) -> {
        if (where.y() != 59 || !state.block().equals("minecraft:water")) {
          return;
        }
        for (long x = Math.max(0, where.x() - 2); x <= Math.min(10, where.x() + 2); x++) {
          for (long z = where.z() - 2; z <= where.z() + 2; z++) {
            assertTrue(
                planned.containsKey(at(x, 59, z)), where + " has nothing at " + at(x, 59, z));
          }
        }
      });
    }
  }

  @Test
  void theWaterOfASlantOneBlockWideStaysConnected() {
    var site = LockSite.straight();
    site.lock.put("clear_width", 1L);
    site.lock.put("path", List.of(at(0, 64, 0), at(10, 64, 3)));
    site.channels.put(
        "tail_water", new LockSite.Channel(List.of(at(11, 0, 3), at(30, 0, 3)), 3, 60, 2, true));
    site.dig();

    Map<Position, BlockState> planned = planned(site);

    for (long x = 1; x < 9; x++) {
      long column = x;
      assertTrue(
          planned.keySet().stream()
              .filter(at -> at.x() == column && at.y() == 59)
              .filter(at -> block(planned, at.x(), 59, at.z()).equals("water"))
              .anyMatch(at -> "water".equals(block(planned, at.x() + 1, 59, at.z()))),
          "x " + x);
    }
  }

  @Test
  void theGateSlotsAreNamedAndFaceFromTheUpperWaterToTheLower() {
    var site = LockSite.straight();
    site.lock.put("path", List.of(at(10, 64, 0), at(0, 64, 0)));

    Solved solved = site.accept(site.solved());

    // The names that the lowerer gives the slots, not only those of the saved line.
    var names = new ArrayList<Name>();
    for (Form form : LockForms.forms(solved.line(), solved.cells())) {
      if (form instanceof Form.Sweep sweep) {
        sweep.slots().forEach(slot -> names.add(slot.name()));
      }
    }
    assertEquals(List.of(Lock.UPPER_GATE, Lock.LOWER_GATE), names);
    for (int slot = 0; slot < 2; slot++) {
      // Over the sill, which is at the bed of the slot's water.
      long over = slot == 0 ? 63 : 59;
      assertEquals(5, solved.line().points(slot).size());
      solved
          .line()
          .points(slot)
          .forEach(point -> {
            assertEquals(Side.EAST, point.facing());
            assertEquals(over, point.at().y());
          });
    }
  }

  @Test
  void bothWatersAreInputsOfTheSolvedFile() {
    SolvedInputs inputs = Lock.inputs(LockSite.straight().problem().element());

    var members = new ArrayList<Name>();
    for (int i = 0; i < inputs.size(); i++) {
      members.add(inputs.member(i));
    }
    assertTrue(members.containsAll(List.of(Lock.UPPER.name(), Lock.LOWER.name())), "" + members);
  }

  @Test
  void theCopingIsTheSectionsOwnWhereItDrawsOne() {
    var site = LockSite.straight();
    site.kit.put("coping", "minecraft:smooth_stone");

    Map<Position, BlockState> planned = planned(site);

    assertEquals("smooth_stone", block(planned, 5, 65, 3));
    assertEquals("stone_bricks", block(planned, 5, 64, 3));
  }

  @Test
  void aSillGoesAsDeepAsTheDeeperOfTheWallsBesideIt() {
    var site = LockSite.straight();
    for (long y = 50; y <= 56; y++) {
      site.blocks.put(at(0, y, 3), LockSite.AIR);
    }

    Map<Position, BlockState> planned = planned(site);

    assertEquals("polished_andesite", block(planned, 0, 50, 0));
  }

  @Test
  void theWaterOfTheWorldIsFoundAcrossTheWidthAndToItsDeepestBed() {
    var side = LockSite.straight();
    side.lock.remove("lower");
    side.put(at(11, 59, 1), LockSite.WATER);
    side.put(at(11, 60, 1), LockSite.WATER);
    // Water far under that column is not the one at the end.
    side.put(at(11, 20, 1), LockSite.WATER);
    assertTrue(side.solved().summary().contains(" down to Y 60. "), side.solved().summary());

    side.put(at(11, 59, 0), LockSite.WATER);
    side.put(at(11, 60, 0), LockSite.WATER);
    side.put(at(11, 58, 0), LockSite.WATER);
    side.put(at(11, 57, 0), LockSite.WATER);
    assertTrue(side.solved().summary().contains(" its floor at Y 56,"), side.solved().summary());
  }

  @Test
  void flowingWaterAloneIsNoWaterAtAnEnd() {
    var site = LockSite.straight();
    site.lock.remove("lower");
    var flowing = new BlockState("minecraft:water", Map.of("level", "1"));
    site.put(at(11, 59, 0), flowing);
    site.put(at(11, 60, 0), flowing);

    String reason = site.stopped().summary();

    assertTrue(reason.startsWith("No water is past the last point"), reason);
  }

  @Test
  void aHoleInTheFloorFailsTheChamberRow() {
    var site = dug();
    site.blocks.put(at(5, 58, 0), LockSite.AIR);

    String reason = failing(site, at(5, 58, 0)::equals, null);

    assertTrue(reason.contains("chamber_closed"), reason);
    assertTrue(reason.contains("[5, 58, 0]"), reason);
  }

  @Test
  void waterThatThePlanTakesOutsideTheLockFailsItsRow() {
    var site = dug();
    site.blocks.put(at(5, 60, 8), LockSite.WATER);
    site.relaid =
        lowering -> {
          var cells = new LinkedHashMap<Position, LoweredCell>(((Lowered) lowering).cells());
          cells.put(at(5, 60, 8), new LoweredCell(LockSite.AIR, Optional.empty()));
          return new Lowered(cells, Map.of());
        };

    String reason = site.stopped().summary();

    assertTrue(reason.contains("water_as_stated"), reason);
    assertTrue(reason.contains("[5, 60, 8]"), reason);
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
