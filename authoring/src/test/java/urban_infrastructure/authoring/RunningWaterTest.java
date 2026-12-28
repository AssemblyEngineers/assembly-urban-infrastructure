package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureRoles;

/// What a weir and an open lock are once the game has run their water. The Engine leaves a cell of
/// the open waterway alone while it holds air or running water, so those cells count as in place
/// here by the same rule.
final class RunningWaterTest {
  private static final BlockState DIRT = new BlockState("minecraft:dirt", Map.of());

  /// The cells of a solve that are open water.
  private static Map<Position, SolvedCell> open(Solved solved) {
    var open = new LinkedHashMap<Position, SolvedCell>();
    for (SolvedCell cell : solved.cells()) {
      if (cell.part() != null && cell.part().role().equals(StructureRoles.WATERWAY)) {
        open.put(cell.at(), cell);
      }
    }
    return open;
  }

  private static boolean running(BlockState state) {
    return state.block().equals("minecraft:water")
        && !state.properties().getOrDefault("level", "0").equals("0");
  }

  /// The cells that a plan of this solve would write in a world.
  private static Map<Position, BlockState> changes(
      Solved solved, Function<Position, BlockState> world) {
    var open = open(solved);
    var changes = new LinkedHashMap<Position, BlockState>();
    LockSite.planned(solved)
        .forEach((at, state) -> {
          BlockState there = world.apply(at);
          boolean held = open.containsKey(at) && running(there);
          if (!held && !there.equals(state)) {
            changes.put(at, state);
          }
        });
    return changes;
  }

  private static Position first(Solved solved, Function<Position, BlockState> world) {
    return open(solved).keySet().stream()
        .filter(at -> running(world.apply(at)))
        .findFirst()
        .orElseThrow();
  }

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  private static void flood(WeirSite site) {
    site.flooded(at(-20, 55, -12), at(20, 68, 12)).changed().forEach(site::put);
  }

  private static void flood(LockSite site) {
    GameWater.run(site::now, at(-20, 55, -3), at(30, 68, 3)).changed().forEach(site::put);
  }

  @Test
  void aWeirSettlesAfterItsWaterHasRun() {
    var site = WeirSite.straight();
    Solved first = site.accept(site.solved());
    site.build(first);
    site.dig();
    flood(site);
    assertTrue(open(first).keySet().stream().anyMatch(cell -> running(site.now(cell))));

    Solved second = site.accept(site.solved());

    assertEquals(open(first).keySet(), open(second).keySet());
    assertEquals(Map.of(), changes(second, site::now));
    // And the solve after that reads the same world the same way.
    assertEquals(Map.of(), changes(site.accept(site.solved()), site::now));
  }

  @Test
  void aWeirOverADamSettlesAfterItsWaterHasRun() {
    var site = WeirSite.dammed();
    site.lake("head_water", -20, -1, 25, 64, 8, true);
    Solved dam = site.acceptDam(site.solvedDam());
    site.buildDam(dam);
    Solved first = site.accept(site.solved());
    site.build(first);
    flood(site);
    assertTrue(open(first).keySet().stream().anyMatch(cell -> running(site.now(cell))));

    Solved second = site.accept(site.solved());

    assertEquals(open(first).keySet(), open(second).keySet());
    assertEquals(Map.of(), changes(second, site::now));
  }

  @Test
  void anOpenLockSettlesAfterItsWaterHasRun() {
    var site = LockSite.straight();
    site.lock.put("gates", 1);
    Solved first = site.accept(site.solved());
    site.build(first);
    site.dig();
    flood(site);
    assertTrue(open(first).keySet().stream().anyMatch(cell -> running(site.now(cell))));

    Solved second = site.accept(site.solved());

    assertEquals(open(first).keySet(), open(second).keySet());
    assertEquals(Map.of(), changes(second, site::now));
  }

  @Test
  void sourceWaterAndABlockInTheWeirsWaterwayAreStillChanges() {
    for (BlockState put : List.of(WeirSite.WATER, DIRT)) {
      var site = WeirSite.straight();
      Solved first = site.accept(site.solved());
      site.build(first);
      site.dig();
      flood(site);
      Position held = first(first, site::now);
      site.put(held, put);

      var stop = site.stopped().stops().getFirst();

      assertEquals(new Box(held, held), stop.box(), put.block());
    }
  }

  @Test
  void sourceWaterAndABlockInTheLocksWaterwayAreStillChanges() {
    for (BlockState put : List.of(WeirSite.WATER, DIRT)) {
      var site = LockSite.straight();
      site.lock.put("gates", 1);
      Solved first = site.accept(site.solved());
      site.build(first);
      site.dig();
      flood(site);
      Position held = first(first, site::now);
      site.put(held, put);

      var stop = site.stopped().stops().getFirst();

      assertEquals(new Box(held, held), stop.box(), put.block());
    }
  }

  /// The plan writes nothing to a cell of the waterway that never held a block. Water that stands
  /// there afterwards leaves it as open as it was while it was empty.
  @Test
  void waterInACellThatNeverHadABlockLeavesItOpen() {
    var flowing = new BlockState("minecraft:water", Map.of("level", "1"));
    var site = WeirSite.straight();
    Solved first = site.accept(site.solved());
    site.build(first);
    site.dig();
    var empty =
        open(first).values().stream()
            .filter(cell -> cell.expected() == null)
            .map(SolvedCell::at)
            .toList();
    assertFalse(empty.isEmpty());
    empty.forEach(cell -> site.put(cell, flowing));

    Solved second = site.accept(site.solved());

    assertEquals(open(first).keySet(), open(second).keySet());
    assertEquals(Map.of(), changes(second, site::now));
  }

  @Test
  void onlyAnOpenLockHasAnOpenWaterway() {
    var shut = LockSite.straight();

    assertTrue(open(shut.accept(shut.solved())).isEmpty());

    var site = LockSite.straight();
    site.lock.put("gates", 1);

    var open = open(site.accept(site.solved()));

    assertFalse(open.isEmpty());
    // Nothing over the upper water is one of them: no water comes there.
    assertTrue(open.keySet().stream().allMatch(cell -> cell.y() <= 64), open.keySet().toString());
  }

  /// What a take-out has to give back and has not: every block that differs from the world as it
  /// was, but for running water where there was air, which the game takes away by itself.
  private static Map<Position, BlockState> left(
      Map<Position, BlockState> changes, Function<Position, BlockState> before) {
    var left = new LinkedHashMap<>(changes);
    changes.forEach((at, state) -> {
      if (running(state) && before.apply(at).equals(WeirSite.AIR)) {
        left.remove(at);
      }
    });
    return left;
  }

  private static Map<Position, BlockState> left(WeirSite site) {
    var before = WeirSite.straight();
    before.dig();
    return left(site.changes(), before::now);
  }

  private static Map<Position, BlockState> left(LockSite site) {
    var before = LockSite.straight();
    before.dig();
    return left(site.changes(), before::now);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void takingAWeirOutGivesItsGroundAndSourcesBack(boolean ran) {
    var site = WeirSite.straight();
    site.dig();
    site.build(site.accept(site.solved()));
    if (ran) {
      flood(site);
    }
    site.weir.put("remove", 1);

    site.build(site.accept(site.solved()));

    assertEquals(Map.of(), left(site));
    assertEquals(List.of(), site.accept(site.solved()).cells());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void takingAnOpenLockOutGivesItsGroundAndSourcesBack(boolean ran) {
    var site = LockSite.straight();
    site.lock.put("gates", 1);
    site.dig();
    site.build(site.accept(site.solved()));
    if (ran) {
      flood(site);
    }
    site.lock.put("remove", 1);

    site.build(site.accept(site.solved()));

    assertEquals(Map.of(), left(site));
    assertEquals(List.of(), site.accept(site.solved()).cells());
  }

  /// The Engine counts water as losing its support with the water that a plan takes. A source is
  /// one that somebody placed and stays, as a block does. Water that flows goes.
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aSourceLeftOnNothingStaysWhenTheStructureMovesOrGoes(boolean takenOut) {
    var flowing = new BlockState("minecraft:water", Map.of("level", "1"));
    var over = at(2, 70, 0);
    for (BlockState put : List.of(WeirSite.WATER, flowing)) {
      var weir = WeirSite.straight();
      weir.dig();
      weir.build(weir.accept(weir.solved()));
      var lock = LockSite.straight();
      lock.lock.put("gates", 1);
      lock.dig();
      lock.build(lock.accept(lock.solved()));
      if (takenOut) {
        weir.weir.put("remove", 1);
        lock.lock.put("remove", 1);
      } else {
        weir.weir.put("path", List.of(at(-2, 64, 0), at(4, 64, 0)));
        lock.lock.put("path", List.of(at(0, 64, 1), at(10, 64, 1)));
      }
      weir.put(over, put);
      weir.stranded = List.of(over);
      lock.put(over, put);
      lock.stranded = List.of(over);

      weir.build(weir.accept(weir.solved()));
      lock.build(lock.accept(lock.solved()));

      var stays = put.equals(flowing) ? WeirSite.AIR : put;
      assertEquals(stays, weir.now(over));
      assertEquals(stays, lock.now(over));
    }
  }

  /// The weir moves 2 toward the upper water while the water runs where it stood.
  @Test
  void aWeirMovedUnderRunningWaterSettlesAndComesOutWhole() {
    var site = WeirSite.straight();
    site.dig();
    site.build(site.accept(site.solved()));
    flood(site);
    site.weir.put("path", List.of(at(-2, 64, 0), at(4, 64, 0)));

    site.build(site.accept(site.solved()));
    flood(site);
    Solved settled = site.accept(site.solved());

    assertEquals(Map.of(), changes(settled, site::now));

    site.weir.put("remove", 1);
    site.build(site.accept(site.solved()));

    assertEquals(Map.of(), left(site));
    assertEquals(List.of(), site.accept(site.solved()).cells());
  }

  /// The lock moves 1 sideways while the water runs where it stood.
  @Test
  void anOpenLockMovedUnderRunningWaterSettlesAndComesOutWhole() {
    var site = LockSite.straight();
    site.lock.put("gates", 1);
    site.dig();
    site.build(site.accept(site.solved()));
    flood(site);
    site.lock.put("path", List.of(at(0, 64, 1), at(10, 64, 1)));

    site.build(site.accept(site.solved()));
    flood(site);
    Solved settled = site.accept(site.solved());

    assertEquals(Map.of(), changes(settled, site::now));

    site.lock.put("remove", 1);
    site.build(site.accept(site.solved()));

    assertEquals(Map.of(), left(site));
    assertEquals(List.of(), site.accept(site.solved()).cells());
  }
}
