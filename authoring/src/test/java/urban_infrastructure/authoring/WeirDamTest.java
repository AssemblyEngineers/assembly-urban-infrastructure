package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureRoles;

/// A weir that is the spillway of a dam, on [WeirSite]. The dam of type `std_dam` runs along z at x
/// 0 from z -12 to 12, 4 thick from x 0 to 3, its top at Y 64. Water stands at Y 64 before it and
/// at Y 60 past it, and the weir's opening is 3 wide at z 0.
final class WeirDamTest {
  /// The cells of the weir's side walls where the dam's line crosses them over a shallow pool.
  private static final List<Position> WALLS = List.of(at(5, 55, -2), at(5, 55, 2));

  private static final BlockState FLOWING = new BlockState("minecraft:water", Map.of("level", "1"));

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  private static String block(Map<Position, BlockState> planned, long x, long y, long z) {
    BlockState state = planned.get(at(x, y, z));
    return state == null ? null : state.block().substring("minecraft:".length());
  }

  private static Map<Position, BlockState> dam(WeirSite site) {
    return site.plannedDam(site.acceptDam(site.solvedDam()));
  }

  /// The block that each claimed cell held before the structure was built.
  private static Map<Position, BlockState> originals(Solution solution) {
    var originals = new LinkedHashMap<Position, BlockState>();
    for (var claim : Formation.decode(solution.others().getFirst().data().duplicate()).claims()) {
      for (long y = claim.fromY(); y <= claim.toY(); y++) {
        originals.put(at(claim.x(), y, claim.z()), claim.original());
      }
    }
    return originals;
  }

  /// Whether the dam's plan leaves the opening, at its top in the middle of its thickness.
  private static boolean open(Map<Position, BlockState> planned, long z) {
    BlockState state = planned.get(at(1, 64, z));
    return state == null || state.equals(WeirSite.AIR);
  }

  private static String stopped(WeirSite site) {
    return site.stopped().stops().getFirst().reason();
  }

  @Test
  void aSpillwayFallsDownTheFaceIntoThePool() {
    var site = WeirSite.dammed();

    Solution solution = site.solved();
    Map<Position, BlockState> planned = WeirSite.planned(site.accept(solution));

    assertTrue(solution.summary().contains("over a crest 3 wide and 4 long"), solution.summary());
    assertTrue(
        solution.summary().contains("It is the spillway of dyke, whose solve leaves its opening."),
        solution.summary());
    for (long y = 61; y <= 65; y++) {
      assertEquals("stone_bricks", block(planned, 4, y, 2), "y " + y);
      assertEquals("stone_bricks", block(planned, 4, y, -2), "y " + y);
    }
  }

  /// The plants and the snow lie on rock that stands in the dam's opening, where a wall goes on the
  /// face and in the fall.
  @Test
  void plantsInTheWayOfASpillwayAreClearedAndComeBack() {
    var site = WeirSite.dammed();
    site.lake("tail_water", 1, 20, 25, 60, 4, false);
    var plants =
        Map.of(
            at(0, 65, 0), new BlockState("minecraft:short_grass", Map.of()),
            at(4, 63, 2), new BlockState("minecraft:poppy", Map.of()),
            at(4, 63, 0), new BlockState("minecraft:snow", Map.of("layers", "1")));
    site.blocks.putAll(plants);
    var rock = new BlockState("minecraft:stone", Map.of());
    plants
        .keySet()
        .forEach(where -> site.blocks.put(at(where.x(), where.y() - 1, where.z()), rock));

    Solved first = site.accept(site.solved());
    Map<Position, BlockState> cleared = WeirSite.planned(first);
    site.build(first);
    site.weir.put("path", List.of(at(-14, 64, 6), at(14, 64, 6)));
    Map<Position, BlockState> back = WeirSite.planned(site.accept(site.solved()));

    assertEquals("air", block(cleared, 0, 65, 0));
    assertEquals("stone_bricks", block(cleared, 4, 63, 2));
    assertEquals("air", block(cleared, 4, 63, 0));
    plants.forEach((where, plant) -> assertEquals(plant, back.get(where), where.toString()));
  }

  /// The dam holds its water 1 block under its top, so that the crest starts on its upper face, and
  /// the lake is no wider than the opening: its banks of sand are beside the crest.
  @Test
  void aSpillwayBesideSandyBanksPassesItsCheck() {
    var site = WeirSite.dammed();
    site.dam.put("water_level", 63L);
    site.lake("head_water", -20, -1, 3, 63, 8, false);
    var sand = new BlockState("minecraft:sand", Map.of());
    for (long x = -20; x <= -1; x++) {
      for (long z = 2; z <= 3; z++) {
        for (long y = 56; y <= 63; y++) {
          site.blocks.put(at(x, y, z), sand);
          site.blocks.put(at(x, y, -z), sand);
        }
      }
    }

    site.solved();
  }

  @Test
  void theDamLeavesItsOpeningAndSolvesInEitherOrder() {
    var weirFirst = WeirSite.dammed();
    weirFirst.accept(weirFirst.solved());
    var damFirst = WeirSite.dammed();

    Solution dam = weirFirst.solvedDam();
    Map<Position, BlockState> after = weirFirst.plannedDam(weirFirst.acceptDam(dam));
    Map<Position, BlockState> before = dam(damFirst);

    assertEquals(before, after);
    assertTrue(
        dam.summary().contains("It leaves an opening 3 wide from Y 64 up for the spillway spill."),
        dam.summary());
    for (long z = -1; z <= 1; z++) {
      assertTrue(open(after, z), "z " + z);
    }
    assertFalse(open(after, 2));
    assertFalse(open(after, -2));
    // The sill is the dam's own.
    assertTrue(after.containsKey(at(1, 63, 0)));
  }

  @Test
  void theDamClaimsOnlyTheBlocksItsOpeningTakesOut() {
    var closed = WeirSite.dammed();
    closed.weir.put("remove", 1);
    var body = dam(closed);
    var open = WeirSite.dammed();
    var solution = open.solvedDam();
    var omitted = open.plannedDam(open.acceptDam(solution));
    var claims = Formation.decode(solution.others().getFirst().data()).claims();

    var cleared = new HashSet<Position>();
    for (var claim : claims) {
      if (claim.cleared()) {
        for (long y = claim.fromY(); y <= claim.toY(); y++) {
          cleared.add(at(claim.x(), y, claim.z()));
        }
      }
    }
    assertFalse(cleared.isEmpty());
    assertTrue(body.keySet().containsAll(cleared));
    assertTrue(cleared.stream().noneMatch(omitted::containsKey));
    assertFalse(cleared.contains(at(-1, 64, 0)));
  }

  @Test
  void aWeirSolvedOverABuiltDamLeavesItsBlocks() {
    var site = WeirSite.dammed();
    var alone = new java.util.LinkedHashMap<>(site.weir);
    site.weir.clear();
    Solved dam = site.acceptDam(site.solvedDam());
    site.buildDam(dam);
    site.weir.putAll(alone);

    Solution solution = site.solved();
    Map<Position, BlockState> planned = WeirSite.planned(site.accept(solution));

    assertTrue(
        solution.summary().contains("Blocks of dyke still stand in the opening"),
        solution.summary());
    for (long x = 0; x <= 3; x++) {
      assertFalse(planned.containsKey(at(x, 64, 0)), "x " + x);
    }
    // The dam's next solve takes them away, so an earthwork has to know that water leaves there.
    var claimed =
        Formation.decode(solution.others().getFirst().data()).claims().stream()
            .filter(claim -> claim.z() == 0 && claim.fromY() <= 64 && claim.toY() >= 64)
            .map(claim -> (long) claim.x())
            .toList();
    assertTrue(claimed.containsAll(List.of(0L, 1L, 2L, 3L)), claimed.toString());
    assertTrue(open(dam(site), 0));
  }

  /// The dam's own blocks in the opening stay for its next solve to take. A block that another
  /// element built is not left standing as one of them: the weir refuses to take it.
  @Test
  void aBlockOfAnotherElementInTheOpeningIsNoBlockOfTheDam() {
    var site = WeirSite.dammed();
    site.put(at(1, 64, 0), new BlockState("minecraft:stone_bricks", Map.of()));
    site.builders.put(at(1, 64, 0), new Builder(new Name("road"), false));

    assertEquals(
        "The finished cells of spill fail the check removals_allowed. Only natural blocks and the"
            + " structure's own cells are removed. Cells [1, 64, 0].",
        stopped(site));
  }

  /// A coping that reaches out over a lake of the world goes only above the lake's surface. The
  /// lake's own cells before the crest stay, and the weir solves again once its water has run.
  @Test
  void aSpillwayThroughACopingThatReachesOutKeepsTheLake() {
    var site = WeirSite.dammed();
    site.types =
        "\nwall_type lipped { part = wall thick = 3 top = line coping = coping coping_out = 1"
            + " holds = water }\n";
    site.dam.put("type", "lipped");
    lakeBeforeTheDam(site, 64);
    Solved dam = site.acceptDam(site.solvedDam());
    site.buildDam(dam);

    Solution solution = site.solved();
    Solved weir = site.accept(solution);
    Map<Position, BlockState> planned = WeirSite.planned(weir);

    var claims = Formation.decode(solution.others().getFirst().data()).claims();
    for (long z = -1; z <= 1; z++) {
      assertFalse(planned.containsKey(at(-1, 64, z)), "z " + z);
      long row = z;
      var before = claims.stream().filter(claim -> claim.x() == -1 && claim.z() == row).toList();
      assertFalse(before.isEmpty(), "z " + z);
      assertTrue(before.stream().allMatch(claim -> claim.fromY() == 65), before.toString());
    }
    site.build(weir);
    site.flooded(at(-20, 55, -12), at(20, 68, 12)).changed().forEach(site::put);
    Map<Position, BlockState> again = WeirSite.planned(site.accept(site.solved()));
    // The solve names the open water of the crest and the fall again, and none of the lake.
    assertTrue(again.keySet().stream().allMatch(cell -> cell.x() >= 0), again.toString());
    assertEquals(planned, again);
  }

  /// The step of the batter over a water_level below the top has the lake over it and beside it. It
  /// is lake and no crest: the weir keeps none of it empty, and solves again once its water has
  /// run.
  @Test
  void aBatterTowardTheLakeUnderALowerLevelKeepsTheLake() {
    for (boolean drawn : new boolean[] {false, true}) {
      var site = WeirSite.dammed();
      site.dam.put("water_level", 63L);
      if (drawn) {
        site.lake("head_water", -20, -1, 25, 63, 8, false);
      } else {
        lakeBeforeTheDam(site, 63);
      }
      Solved dam = site.acceptDam(site.solvedDam());
      site.buildDam(dam);

      Solution solution = site.solved();
      Solved weir = site.accept(solution);
      Map<Position, BlockState> planned = WeirSite.planned(weir);

      assertTrue(solution.summary().contains("over a crest 3 wide and 4 long"), solution.summary());
      var claims = Formation.decode(solution.others().getFirst().data()).claims();
      for (long z = -1; z <= 1; z++) {
        assertFalse(planned.containsKey(at(-1, 63, z)), "z " + z);
        long row = z;
        var before = claims.stream().filter(claim -> claim.x() == -1 && claim.z() == row).toList();
        assertTrue(before.stream().noneMatch(claim -> claim.fromY() <= 63), before.toString());
      }
      site.build(weir);
      if (drawn) {
        // The earthwork has dug the lake by now, up to the dam.
        site.lake("head_water", -20, -1, 25, 63, 8, true);
      }
      site.flooded(at(-20, 55, -12), at(20, 68, 12)).changed().forEach(site::put);
      Map<Position, BlockState> again = WeirSite.planned(site.accept(site.solved()));
      assertTrue(again.keySet().stream().allMatch(cell -> cell.x() >= 0), again.toString());
      assertEquals(planned, again);
    }
  }

  /// Puts a lake of the world where the drawn one was, up to the dam's face.
  private static void lakeBeforeTheDam(WeirSite site, long level) {
    site.channels.remove("head_water");
    site.weir.remove("upper");
    for (long x = -20; x <= -1; x++) {
      for (long y = 56; y <= level; y++) {
        for (long z = -11; z <= 11; z++) {
          site.blocks.put(at(x, y, z), WeirSite.WATER);
        }
      }
    }
  }

  /// Both structures are built, and the receipts name their blocks. Over a pool 1 deep the dam has
  /// its footing under the bed while the spillway stands, so the weir's side walls stand in cells
  /// that the dam has never set and that the closed dam fills.
  @Test
  void aDamClosesOverTheWallsThatAWeirLeavesOverAShallowPool() {
    var site = built(overShallowPool());
    site.dig();
    for (Position wall : WALLS) {
      assertEquals("minecraft:stone_bricks", site.now(wall).block());
    }
    site.weir.put("remove", 1);

    Solved weir = site.accept(site.solved());
    Solved closed = site.acceptDam(site.solvedDam());
    site.build(weir);
    site.buildDam(closed);

    for (Position wall : WALLS) {
      assertEquals("test:footing", site.now(wall).block());
    }
    dam(site).forEach((at, state) -> assertEquals(site.now(at), state, at.toString()));
  }

  @Test
  void aDamThatClosesOverAWeirLeavesTheBlockOfAnElementThatStays() {
    var site = built(overShallowPool());
    site.dig();
    site.builders.put(at(5, 55, 2), new Builder(new Name("shed"), false));
    site.weir.put("remove", 1);

    String reason = site.stoppedDam().stops().getFirst().reason();

    assertTrue(reason.endsWith("Cells [5, 55, 2]."), reason);
  }

  /// An accepted take-out puts the weir's walls into the dam's record, though the world still holds
  /// them until its plan is applied. The next solve of the dam takes them back again.
  @Test
  void aDamSolvesAgainAfterATakeOutThatWasNotApplied() {
    var site = takenOutButNotBuilt();

    Solved weir = site.accept(site.solved());
    Solved closed = site.acceptDam(site.solvedDam());
    site.build(weir);
    site.buildDam(closed);

    for (Position wall : WALLS) {
      assertEquals("test:footing", site.now(wall).block());
    }
    dam(site).forEach((at, state) -> assertEquals(site.now(at), state, at.toString()));
  }

  @Test
  void aDamLeavesTheWallsOfAWeirThatIsPutBackAfterATakeOutThatWasNotApplied() {
    var site = built(overShallowPool());
    site.dig();
    Map<Position, BlockState> stood = dam(site);
    site.weir.put("remove", 1);
    site.accept(site.solved());
    site.acceptDam(site.solvedDam());
    site.weir.remove("remove");

    site.accept(site.solved());

    assertEquals(stood, dam(site));
  }

  @Test
  void aDamCanBeTakenOutAfterATakeOutOfItsWeirThatWasNotApplied() {
    var site = takenOutButNotBuilt();
    site.dam.put("remove", 1);

    Solved dam = site.acceptDam(site.solvedDam());

    assertTrue(dam.cells().stream().noneMatch(cell -> WALLS.contains(cell.at())));
  }

  @Test
  void aBlockThatSomebodyPutWhereAWallStoodStillStopsTheDam() {
    var site = takenOutButNotBuilt();
    var wall = WALLS.getLast();
    site.put(wall, new BlockState("minecraft:gold_block", Map.of()));
    site.builders.remove(wall);

    String reason = site.stoppedDam().stops().getFirst().reason();

    assertTrue(reason.contains("minecraft:gold_block"), reason);
  }

  /// Water has no builder, so the walls that the dam's record has again are not found through it.
  @Test
  void aDamSolvesAgainOverADroppedTakeOutWhileWaterRuns() {
    List<Consumer<WeirSite>> nexts =
        List.of(
            _ -> {},
            site -> site.weir.put("clear_width", 5L),
            site -> site.weir.put("remove", 1),
            site -> {
              site.weir.put("remove", 1);
              site.dam.put("path", List.of(at(0, 64, -12), at(0, 64, 13)));
            },
            site -> {
              site.weir.put("remove", 1);
              site.dam.put("remove", 1);
            });
    List<Supplier<WeirSite>> pools = List.of(WeirDamTest::overShallowPool, WeirSite::dammed);
    for (Supplier<WeirSite> pool : pools) {
      for (Consumer<WeirSite> next : nexts) {
        var direct = running(pool.get());
        next.accept(direct);
        var dropped = dropped(running(pool.get()));
        dropped.weir.remove("remove");
        next.accept(dropped);

        var world = builtAgain(dropped);

        assertEquals(builtAgain(direct), world);
        assertEquals(world, builtAgain(dropped));
      }
    }
  }

  /// The weir has to record the block from before in its opening too, or the two claims on a cell
  /// there disagree and the plan of the ground around them is refused.
  @Test
  void aSpillwayPutBackOverRunningWaterClaimsItsOpeningAsTheDamDoes() {
    for (long width : new long[] {3, 5}) {
      var site = dropped(running(overShallowPool()));
      site.weir.remove("remove");
      site.weir.put("clear_width", width);

      Solution weir = site.solved();
      site.accept(weir);
      var dams = originals(site.solvedDam());

      originals(weir)
          .forEach((at, original) ->
              assertEquals(dams.getOrDefault(at, original), original, width + " " + at));
    }
  }

  @Test
  void aDamSolvesAgainBesideASecondSpillwayThatStays() {
    Supplier<WeirSite> two =
        () -> {
          var site = WeirSite.dammed();
          var second = new LinkedHashMap<>(site.weir);
          second.put("path", List.of(at(-14, 64, 6), at(14, 64, 6)));
          site.others.put("spill_two", second);
          return site.lake("head_water", -20, -1, 25, 64, 8, false);
        };
    var direct = running(two.get());
    direct.weir.put("remove", 1);
    var dropped = dropped(running(two.get()));

    assertEquals(builtAgain(direct), builtAgain(dropped));
    assertEquals("minecraft:water", dropped.now(at(1, 64, 6)).block());
  }

  @Test
  void aBlockOrASourceThatSomebodyPutInWhileWaterRunsStillStopsTheDam() {
    var gold = new BlockState("minecraft:gold_block", Map.of());
    var bricks = new BlockState("minecraft:stone_bricks", Map.of());
    // A wall of the spillway, its opening and its channel.
    for (Position cell : List.of(at(5, 55, 2), at(1, 64, 0), at(5, 55, 0))) {
      for (BlockState put : List.of(gold, bricks, WeirSite.WATER)) {
        var site = dropped(running(overShallowPool()));
        site.put(cell, put);
        site.builders.remove(cell);

        assertTrue(site.solveDam() instanceof Stopped, cell + " " + put);
      }
    }
  }

  /// Water that runs where no spillway can have let it in may have come in through a block that
  /// somebody broke.
  @Test
  void waterThatRunsInTheDamAwayFromItsSpillwaysStillStopsIt() {
    // At the crest beside the opening, and lower down under it and beside it.
    for (Position cell : List.of(at(1, 64, 8), at(1, 60, 0), at(1, 60, 8))) {
      var site = dropped(running(WeirSite.dammed()));
      site.put(cell, FLOWING);
      site.builders.remove(cell);

      String reason = site.stoppedDam().stops().getFirst().reason();

      assertTrue(reason.contains("minecraft:water {level=1}"), cell + " " + reason);
    }
  }

  /// A take-out has given its cells back once it is built. Water that runs in them since is not the
  /// spillway's, and solving the take-out again leaves it alone.
  @Test
  void aTakeOutThatWasBuiltLeavesTheWaterAloneWhenSolvedAgain() {
    for (long width : new long[] {3, 5, 7}) {
      var site = WeirSite.dammed();
      site.weir.put("clear_width", width);
      running(site);
      site.weir.put("remove", 1);
      site.dam.put("remove", 1);
      builtAgain(site);
      site.flooded(at(-20, 50, -12), at(3, 68, 12)).changed().forEach(site::put);

      assertEquals(Map.of(), WeirSite.planned(site.accept(site.solved())), "width " + width);
    }
  }

  /// The opening of a take-out that the world does not show is still open, though the dam's claims
  /// no longer say so. A dam moved or raised then would save the water as the block from before. It
  /// stops as it does while the weir stands, and closing the opening first does as the stop says.
  /// No earthwork runs here, so nothing else would stop it.
  @Test
  void aDamThatWouldBuildOverRunningWaterStopsAfterADroppedTakeOut() {
    for (long[] to : new long[][] {{0, 65}, {-1, 64}}) {
      var site = WeirSite.dammed();
      running(site);
      dropped(site);
      site.weir.remove("remove");
      var moved = List.of(at(to[0], to[1], -12), at(to[0], to[1], 12));
      site.dam.put("path", moved);

      var stopped = assertInstanceOf(Stopped.class, site.solveDam(), "moved to " + moved);
      assertTrue(stopped.summary().contains("outside its previous opening"), stopped.summary());

      site.dam.put("path", List.of(at(0, 64, -12), at(0, 64, 12)));
      site.weir.put("remove", 1);
      builtAgain(site);
      site.blocks.replaceAll((_, state) -> StructureRecord.flows(state) ? WeirSite.AIR : state);
      site.dam.put("path", moved);

      assertInstanceOf(Solution.class, site.solveDam(), "moved to " + moved);
    }
  }

  /// A rolled back take-out leaves the solver the same files and world as one that was never
  /// applied, so these cover both.
  @Test
  void aDamRaisedAfterADroppedTakeOutStillGivesBackTheFirstGround() {
    changedAfterADroppedTakeOut(
        WeirSite::dammed,
        site -> {
          site.dam.put("path", List.of(at(0, 65, -12), at(0, 65, 12)));
          // A higher crest leaves the lake where it was.
          site.dam.put("water_level", 64L);
        });
  }

  @Test
  void aDamMadeLongerAfterADroppedTakeOutStillGivesBackTheFirstGround() {
    changedAfterADroppedTakeOut(
        WeirDamTest::overShallowPool,
        site -> site.dam.put("path", List.of(at(0, 64, -12), at(0, 64, 13))));
  }

  /// The changed dam and its weir are what they are where no take-out was dropped, and taking both
  /// out leaves nothing behind.
  private static void changedAfterADroppedTakeOut(
      Supplier<WeirSite> pool, Consumer<WeirSite> change) {
    var direct = built(pool.get());
    var dropped = dropped(built(pool.get()));
    dropped.weir.remove("remove");
    change.accept(direct);
    change.accept(dropped);

    assertEquals(builtAgain(direct), builtAgain(dropped));

    assertEquals(Map.of(), takenOutWithItsWeir(direct));
    assertEquals(Map.of(), takenOutWithItsWeir(dropped));
  }

  @Test
  void aWeirPutBackUnderRunningWaterIsTakenOutAsIfTheTakeOutWereNeverDropped() {
    var direct = running(overShallowPool());
    var dropped = dropped(running(overShallowPool()));
    dropped.weir.remove("remove");

    originals(dropped.solved())
        .forEach((at, original) -> assertFalse(StructureRecord.flows(original), at.toString()));
    assertEquals(builtAgain(direct), builtAgain(dropped));

    direct.weir.put("remove", 1);
    dropped.weir.put("remove", 1);
    assertEquals(builtAgain(direct), builtAgain(dropped));
    assertEquals(takenOutWithItsWeir(direct), takenOutWithItsWeir(dropped));
  }

  private static Map<Position, BlockState> takenOutWithItsWeir(WeirSite site) {
    site.weir.put("remove", 1);
    site.dam.put("remove", 1);
    return builtAgain(site);
  }

  /// A dam and its weir in the world, with the lake running through the weir's opening.
  private static WeirSite running(WeirSite site) {
    built(site);
    site.dig();
    // The box ends at the dam's face: a take-out stops for water that runs past the dam's toe.
    var water = site.flooded(at(-20, 50, -12), at(3, 68, 12)).changed();
    assertTrue(water.containsKey(at(1, 64, 0)), water.keySet().toString());
    water.forEach(site::put);
    return site;
  }

  /// Solves and accepts the take-out of the weir for both, and builds neither.
  private static WeirSite dropped(WeirSite site) {
    site.weir.put("remove", 1);
    site.accept(site.solved());
    site.acceptDam(site.solvedDam());
    return site;
  }

  /// Solves both, builds what they plan, and gives what then differs from the world as made.
  private static Map<Position, BlockState> builtAgain(WeirSite site) {
    Solved weir = site.accept(site.solved());
    Solved dam = site.acceptDam(site.solvedDam());
    site.build(weir);
    site.buildDam(dam);
    return site.changes();
  }

  /// A dam and its weir in the world, with the take-out of the weir solved and accepted for both.
  private static WeirSite takenOutButNotBuilt() {
    var site = built(overShallowPool());
    site.dig();
    return dropped(site);
  }

  private static WeirSite overShallowPool() {
    return WeirSite.dammed().lake("tail_water", 1, 20, 9, 54, 1, false);
  }

  private static WeirSite dammedAndBuilt() {
    return built(WeirSite.dammed());
  }

  /// The site with its weir and its dam solved and in the world.
  private static WeirSite built(WeirSite site) {
    Solved weir = site.accept(site.solved());
    site.buildDam(site.acceptDam(site.solvedDam()));
    site.build(weir);
    WeirSite.planned(weir)
        .forEach((at, state) -> {
          if (!state.equals(WeirSite.AIR)) {
            site.builders.put(at, new Builder(WeirSite.SPILL, false));
          }
        });
    return site;
  }

  @Test
  void takingOutASpillwayGivesBackTheAirWhereWaterRan() {
    var site = WeirSite.dammed();
    Solution solution = site.solved();
    var opening = site.accept(solution);
    var empty =
        opening.cells().stream()
            .filter(
                cell -> cell.part() != null && cell.part().role().equals(StructureRoles.WATERWAY))
            .filter(cell -> cell.expected() == null && site.now(cell.at()).equals(WeirSite.AIR))
            .map(cell -> cell.at())
            .toList();
    assertFalse(empty.isEmpty());
    site.buildDam(site.acceptDam(site.solvedDam()));
    site.build(opening);
    var flowing = new BlockState("minecraft:water", Map.of("level", "1"));
    empty.forEach(at -> site.put(at, flowing));
    site.weir.put("remove", 1);

    var claims = Formation.decode(site.solved().others().getFirst().data()).claims();
    for (Position cell : empty) {
      assertTrue(
          claims.stream()
              .anyMatch(claim ->
                  claim.holding() == Formation.Holding.GIVING_BACK
                      && claim.original().equals(WeirSite.AIR)
                      && claim.x() == cell.x()
                      && claim.z() == cell.z()
                      && claim.fromY() <= cell.y()
                      && claim.toY() >= cell.y()),
          cell.toString());
    }
  }

  @Test
  void aWeirTakenOutLeavesTheDamToCloseItsOpening() {
    var alone = WeirSite.dammed();
    alone.weir.clear();
    alone.buildDam(alone.acceptDam(alone.solvedDam()));
    var site = dammedAndBuilt();
    site.weir.put("remove", 1);

    site.build(site.accept(site.solved()));
    site.buildDam(site.acceptDam(site.solvedDam()));

    assertEquals(alone.changes(), site.changes());
    assertEquals(List.of(), site.accept(site.solved()).cells());
    dam(site).forEach((at, state) -> assertEquals(site.now(at), state, at.toString()));
  }

  @Test
  void aDamTakenOutUnderAStandingSpillwaySaysWhatToDo() {
    var site = dammedAndBuilt();
    site.dam.put("remove", 1);

    assertEquals(
        "The dam dyke, named in dam, is taken out of the world. Take spill out too, with"
            + " `remove = yes`.",
        stopped(site));

    site.weir.put("remove", 1);
    site.build(site.accept(site.solved()));
    site.build(site.acceptDam(site.solvedDam()));

    assertEquals(Map.of(), site.changes());
  }

  @Test
  void aDamWhoseWeirIsGoneClosesAgain() {
    var site = WeirSite.dammed();
    site.accept(site.solved());
    site.buildDam(site.acceptDam(site.solvedDam()));
    site.weir.clear();

    Map<Position, BlockState> planned = dam(site);

    assertFalse(open(planned, 0));
  }

  @Test
  void theFallStepsDownABatteredFace() {
    var site = WeirSite.dammed();
    // The dam's front, which steps out 2 down for 1 across, is toward the lower water.
    site.dam.put("path", List.of(at(0, 64, 12), at(0, 64, -12)));
    site.lake("tail_water", -3, 30, 9, 60, 4, false);

    Solution solution = site.solved();
    Map<Position, BlockState> planned = WeirSite.planned(site.accept(solution));

    assertTrue(solution.summary().contains("over a crest 3 wide and 4 long"), solution.summary());
    // The walls stand on the steps of the face, from the one above each to 1 over the water.
    assertEquals("stone_bricks", block(planned, 1, 63, 2));
    assertEquals("stone_bricks", block(planned, 2, 61, 2));
    assertEquals("stone_bricks", block(planned, 3, 61, 2));
  }

  @Test
  void aDamTakesTwoSpillwaysApartFromEachOther() {
    var site = WeirSite.dammed();
    var second = new java.util.LinkedHashMap<>(site.weir);
    second.put("path", List.of(at(-14, 64, 6), at(14, 64, 6)));
    site.others.put("spill_two", second);
    site.lake("head_water", -20, -1, 25, 64, 8, false);

    Solution dam = site.solvedDam();
    Map<Position, BlockState> planned = site.plannedDam(site.acceptDam(dam));

    assertTrue(dam.summary().contains("spillway spill"), dam.summary());
    assertTrue(dam.summary().contains("spillway spill_two"), dam.summary());
    assertTrue(open(planned, 0));
    assertTrue(open(planned, 6));
    assertFalse(open(planned, 3));

    second.put("path", List.of(at(-14, 64, 3), at(14, 64, 3)));
    assertEquals(
        "The spillways spill and spill_two leave less than 2 blocks of dam between them. Move them"
            + " apart.",
        stopped(site));
  }

  @Test
  void aBentDamTakesASpillwayOnAStraightStretchOnly() {
    var site = WeirSite.dammed();
    site.dam.put("path", List.of(at(0, 64, -12), at(0, 64, 10), at(8, 64, 18)));
    Solution solution = site.solved();
    assertTrue(solution.summary().contains("spillway of dyke"), solution.summary());

    site.weir.put("path", List.of(at(-14, 64, 9), at(14, 64, 9)));
    assertTrue(stopped(site).startsWith("The weir spill cannot be a spillway: "), stopped(site));
  }

  /// The radii of a dam count its inner corners, so the first is that of its second point.
  @Test
  void anOpeningBesideAnArcStops() {
    var before = List.of(at(8, 64, -20), at(0, 64, -12), at(0, 64, 12));
    var after = List.of(at(0, 64, -12), at(0, 64, 12), at(8, 64, 20));
    for (List<Position> path : List.of(before, after)) {
      var site = WeirSite.dammed();
      site.dam.put("path", path);
      site.dam.put("radius", List.of(8L));

      assertTrue(
          stopped(site).contains("within 12 blocks of an end or a bend of the dam"), stopped(site));
    }
  }

  @Test
  void aClearWidthSetsTheOpeningOfTheDam() {
    var site = WeirSite.dammed();
    site.weir.put("clear_width", 4L);

    Map<Position, BlockState> planned = dam(site);

    for (long z = -1; z <= 2; z++) {
      assertTrue(open(planned, z), "z " + z);
    }
    assertFalse(open(planned, -2));
    assertFalse(open(planned, 3));
  }

  @Test
  void anOpeningBesideAnEndStops() {
    for (long z : new long[] {8, -8}) {
      var site = WeirSite.dammed();
      site.weir.put("path", List.of(at(-14, 64, z), at(14, 64, z)));

      assertEquals(
          "The weir spill cannot be a spillway: the opening would come within 4 blocks of an end or"
              + " a bend of the dam, which would not stand tied beside it. Move the weir along the"
              + " dam.",
          stopped(site),
          "z " + z);
    }
  }

  @Test
  void aPathThatIsNoSpillwaysStops() {
    var site = WeirSite.dammed();
    site.weir.put("path", List.of(at(-14, 64, 0), at(14, 64, 2)));
    assertEquals(
        "The path of a spillway runs along x or along z, square to its dam.", stopped(site));

    site.weir.put("path", List.of(at(8, 64, 0), at(14, 64, 0)));
    assertEquals(
        "The weir spill cannot be a spillway: its path does not cross the dam. Draw it from one side"
            + " to the other.",
        stopped(site));

    site.weir.put("path", List.of(at(-14, 64, 0), at(3, 64, 0)));
    assertTrue(stopped(site).contains("a point of its path is in the dam"), stopped(site));
  }

  @Test
  void theDamHasToBeAWallThatHoldsWaterUpToItsOwnLine() {
    var site = WeirSite.dammed();
    site.weir.put("dam", "std_weir");
    assertEquals("std_weir, named in dam, is not a wall.", stopped(site));

    site.weir.put("dam", "dyke");
    site.dam.put("type", "std_retaining");
    assertEquals(
        "The wall dyke holds no water, so it needs no spillway. Name a dam.", stopped(site));

    site.types = "\nwall_type low { part = wall thick = 4 holds = water }\n";
    site.dam.put("type", "low");
    assertTrue(
        stopped(site).startsWith("A spillway needs a dam whose top follows its line"),
        stopped(site));
  }

  @Test
  void aDamTooThickForWaterToGetOverStops() {
    var site = WeirSite.dammed();
    site.types = "\nwall_type thick_dam { part = wall thick = 7 top = line holds = water }\n";
    site.dam.put("type", "thick_dam");

    assertEquals(
        "The crest of spill over the dam would be 7 blocks long, and water gets over 6 at the most."
            + " Make the dam thinner, or its water_level closer to its top.",
        stopped(site));
  }

  /// Under a water_level well below the top, the dry steps of the batter on the water's side are
  /// part of the crest, and count toward its length.
  @Test
  void theStepsOfABatterOverTheWaterCountAsCrest() {
    var site = WeirSite.dammed();
    site.dam.put("water_level", 58L);
    lakeBeforeTheDam(site, 58);
    site.lake("tail_water", 1, 20, 9, 57, 4, false);
    site.buildDam(site.acceptDam(site.solvedDam()));

    assertTrue(
        stopped(site).startsWith("The crest of spill over the dam would be 7 blocks long"),
        stopped(site));
  }

  /// A lake below the dam's level and nothing else reads as well as a pool under a dry dam.
  @Test
  void oneLowWaterThatIsNotNamedDoesNotSayWhichSideIsUpper() {
    var site = WeirSite.dammed();
    lakeBeforeTheDam(site, 63);
    site.weir.remove("lower");
    site.channels.remove("tail_water");

    assertTrue(stopped(site).contains("may be the pool or a lake"), stopped(site));
  }

  @Test
  void aSpillwayNeedsAPoolBelowAndWaterAbove() {
    var site = WeirSite.dammed();
    site.weir.remove("lower");
    site.channels.remove("tail_water");
    assertTrue(stopped(site).contains("needs a pool"), stopped(site));

    site = WeirSite.dammed();
    site.lake("tail_water", 8, 20, 9, 60, 4, false);
    assertTrue(stopped(site).contains("needs a pool"), stopped(site));

    // A pool that is narrower than the opening.
    site = WeirSite.dammed();
    site.lake("tail_water", 1, 20, 1, 60, 4, false);
    assertTrue(stopped(site).contains("needs a pool"), stopped(site));

    site = WeirSite.dammed();
    site.lake("head_water", -20, -3, 25, 64, 8, false);
    assertTrue(stopped(site).startsWith("The upper water of spill"), stopped(site));

    // Upper water that reaches the dam and stands lower than the dam holds.
    site = WeirSite.dammed();
    site.lake("head_water", -20, -1, 25, 63, 8, false);
    assertTrue(stopped(site).startsWith("The upper water of spill"), stopped(site));

    site = WeirSite.dammed();
    site.lake("tail_water", 1, 20, 9, 64, 4, false);
    assertTrue(stopped(site).contains("so nothing would fall"), stopped(site));
  }
}
