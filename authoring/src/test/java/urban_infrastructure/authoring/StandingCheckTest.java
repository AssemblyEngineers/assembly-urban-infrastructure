package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Wall;

class StandingCheckTest {
  private static final Position FIRST = new Position(1, 0, 0);
  private static final Position SECOND = new Position(2, 0, 0);
  private static final String AIR = "minecraft:air";
  private static final String DIRT = "minecraft:dirt";
  private static final String STONE = "minecraft:stone";
  private static final String COBBLE = "minecraft:cobblestone";

  @Test
  void aBlockThatWasThereBeforeSaysNothing() {
    // The first cell was stone and is stone still; only the second one was changed.
    var judged =
        judge(
            Map.of(FIRST, Set.of(STONE), SECOND, Set.of(COBBLE)),
            Map.of(FIRST, STONE, SECOND, AIR),
            Map.of(FIRST, STONE, SECOND, AIR));

    assertEquals(StandingCheck.Verdict.GONE, judged.verdict());
    assertEquals(List.of(SECOND), judged.changed());
  }

  @Test
  void oneBlockLeftKeepsItStanding() {
    var judged = judge(both(COBBLE), each(DIRT), Map.of(FIRST, AIR, SECOND, COBBLE));

    assertEquals(StandingCheck.Verdict.STANDS, judged.verdict());
  }

  @Test
  void withNoBlockLeftItIsGone() {
    var judged = judge(both(COBBLE), each(DIRT), Map.of(FIRST, AIR, SECOND, STONE));

    assertEquals(StandingCheck.Verdict.GONE, judged.verdict());
    assertEquals(2, judged.changed().size());
  }

  @Test
  void aBlockThatWouldBeTakenAwayKeepsItStanding() {
    var judged =
        judge(Map.of(FIRST, Set.of(STONE, COBBLE)), Map.of(FIRST, DIRT), Map.of(FIRST, STONE));

    assertEquals(StandingCheck.Verdict.STANDS, judged.verdict());
  }

  @Test
  void aCellOutsideTheCaptureLeavesItUnseen() {
    // Neither a cleared cell nor a standing one inside the capture tells what stands outside it.
    for (String inside : List.of(AIR, COBBLE)) {
      var judged = judge(both(COBBLE), each(DIRT), Map.of(FIRST, inside));

      assertEquals(StandingCheck.Verdict.UNSEEN, judged.verdict(), inside);
    }
  }

  @Test
  void clearedCellsCannotShowThatItStands() {
    var judged = judge(both(AIR), each(DIRT), each(DIRT));

    assertEquals(StandingCheck.Verdict.UNTOLD, judged.verdict());
    assertEquals(List.of(), judged.changed());
  }

  @Test
  void aCellThatTheRecordDoesNotHoldSaysNothing() {
    var judged = judge(both(COBBLE), Map.of(), each(AIR));

    assertEquals(StandingCheck.Verdict.UNTOLD, judged.verdict());
  }

  @Test
  void anotherElementInAChangedCellKeepsTheStop() {
    BridgeSite site = wall();
    List<Position> built =
        DroppedRecordTest.build(Wall.KIND, site, Wall::inputs, WallStructure::read);
    Position taken =
        built.stream()
            .filter(at -> at.y() > 40 && !site.now(at).block().equals(AIR))
            .findFirst()
            .orElseThrow();
    built.forEach(at -> site.put(at, new BlockState(AIR, Map.of())));
    site.put(taken, new BlockState("minecraft:gold_block", Map.of()));
    site.builders.put(taken, new Builder(new Name("posts"), false));

    var kept = (Stopped) DroppedRecordTest.solve(Wall.KIND, site, WallStructure::read).get();

    assertFalse(kept.summary().contains(" was dropped, "), kept.summary());

    // The other element is rolled back. A cell that the Engine gives to the wall itself does not
    // keep the stop.
    site.put(taken, new BlockState(AIR, Map.of()));
    site.builders.put(taken, new Builder(site.problem().element().name(), false));

    var after = DroppedRecordTest.solve(Wall.KIND, site, WallStructure::read).get().toString();

    assertTrue(after.contains(" was dropped, "), after);
  }

  @Test
  void aStructureThatRunsOutOfTheCaptureSaysHowFarToCapture() {
    BridgeSite site = wall();
    DroppedRecordTest.build(Wall.KIND, site, Wall::inputs, WallStructure::read);
    site.captured = new Box(BridgeSite.BOUNDS.min(), new Position(10, 127, 63));

    var stopped = (Stopped) DroppedRecordTest.solve(Wall.KIND, site, WallStructure::read).get();

    String more =
        " To tell whether arch still stands, capture at least the box from [0, 38, -2] to [16, 41, 1]"
            + " and solve again.";
    assertTrue(stopped.summary().endsWith(more), stopped.summary());
    assertFalse(stopped.stops().isEmpty());
    stopped.stops().forEach(stop -> assertTrue(stop.reason().endsWith(more), stop.reason()));
  }

  private static BridgeSite wall() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(16, 40, 0)));
    site.bridge.put("type", "std_retaining");
    return site;
  }

  private static Map<Position, Set<String>> both(String block) {
    var set = new LinkedHashMap<Position, Set<String>>();
    set.put(FIRST, Set.of(block));
    set.put(SECOND, Set.of(block));
    return set;
  }

  private static Map<Position, String> each(String block) {
    return Map.of(FIRST, block, SECOND, block);
  }

  private static StandingCheck.Judged judge(
      Map<Position, Set<String>> set, Map<Position, String> before, Map<Position, String> now) {
    return StandingCheck.judge(
        set, at -> Optional.ofNullable(before.get(at)), at -> Optional.ofNullable(now.get(at)));
  }
}
