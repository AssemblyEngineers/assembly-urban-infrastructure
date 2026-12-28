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
}
