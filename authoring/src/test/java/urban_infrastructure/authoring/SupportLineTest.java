package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.OptionalLong;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Supports under lines that bend, slant and climb, where a station covers more than one block.
class SupportLineTest {
  /// A deck 9 wide whose line bends back. Its station 41 covers four columns at one offset, all on
  /// rock at 40 but one at 30,-6, which is on rock at 50.
  private static SupportAsk bend(String inTheHighRock) {
    return bend(inTheHighRock, 44, 45);
  }

  private static SupportAsk bend(String inTheHighRock, long from, long to) {
    var line =
        TypeSite.line(
            List.of(new Position(0, 100, 0), new Position(34, 100, 0), new Position(32, 102, -16)),
            List.of(0L, 0L, 0L));
    var ground = new SupportTerrain((x, z) -> x == 30 && z == -6 ? 50 : 40);
    ground.soil = 0;
    ground.fill(30, 30, from, to, -6, -6, inTheHighRock);
    var ask = new SupportAsk(line, 100, 9, ground);
    ask.rows.add(ask.bent(9, new Supports.Every(12, 6)));
    return ask;
  }

  @Test
  void findsWhatALegWouldReplaceUnderHigherRock() {
    var placed = bend("bricks").placed();

    Supports.Place last = placed.places().getLast();
    assertEquals(41, last.wanted());
    assertEquals("unnamed", last.reason());
  }

  @Test
  void findsWhatIsInTheLowestBlockThatALegWouldReplaceUnderHigherRock() {
    // The legs of the other columns of the station end at 41.
    var placed = bend("bricks", 41, 41).placed();

    assertEquals("unnamed", placed.places().getLast().reason());
  }

  @Test
  void findsWaterThatALegWouldStandInUnderHigherRock() {
    var placed = bend("water").placed();

    Supports.Place last = placed.places().getLast();
    assertEquals(41, last.wanted());
    assertEquals("in_water", last.reason());
  }

  @Test
  void takesAStationsHighestBearingFromEveryBlockOfIt() {
    var placed = bend("stone").placed();

    // The block on the high rock is the last of the four.
    assertEquals(
        List.of(OptionalLong.of(51), OptionalLong.of(41)), placed.places().getLast().footings());
  }
}
