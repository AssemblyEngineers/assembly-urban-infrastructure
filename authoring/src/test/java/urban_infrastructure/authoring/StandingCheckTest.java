package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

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
