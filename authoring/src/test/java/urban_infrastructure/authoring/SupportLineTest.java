package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Supports under lines that bend, slant and climb, where a station covers more than one block.
class SupportLineTest {
  /// A deck 9 wide whose line bends back. Its station 41 covers four columns at one offset, all on
  /// rock at 40 but one at 30,-6, which is on rock at 50.
  private static SupportAsk bend(String inTheHighRock) {
    var line =
        TypeSite.line(
            List.of(new Position(0, 100, 0), new Position(34, 100, 0), new Position(32, 102, -16)),
            List.of(0L, 0L, 0L));
    var ground = new SupportTerrain((x, z) -> x == 30 && z == -6 ? 50 : 40);
    ground.soil = 0;
    ground.fill(30, 30, 44, 45, -6, -6, inTheHighRock);
    var ask = new SupportAsk(line, 100, 9, ground);
    ask.rows.add(ask.bent(9, new Supports.Every(12, 6)));
    return ask;
  }

  @Test
  void findsWhatALegWouldReplaceUnderHigherRock() {
    Supports.Rejection rejection = bend("bricks").refused();

    assertEquals("unnamed", rejection.reason());
    assertEquals(new Box(new Position(30, 44, -6), new Position(30, 45, -6)), rejection.box());
  }

  @Test
  void findsWaterThatALegWouldStandInUnderHigherRock() {
    var placed = bend("water").placed();

    Supports.Place last = placed.places().getLast();
    assertEquals(41, last.wanted());
    assertEquals("in_water", last.reason());
  }
}
