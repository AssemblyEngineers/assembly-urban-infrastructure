package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

class OrnamentsTest {
  private static void lamp(Grid grid, int station) {
    for (int dy = 1; dy <= 2; dy++) {
      var at = new At(station, 2, dy);
      var state = dy == 1 ? Scenes.WALL : Scenes.block("lantern");
      grid.add(new Cell(at, state, state, new Position(station, dy, 2), false));
    }
  }

  @Test
  void aSmallThingThatStandsAlikeTwiceIsAPart() {
    var grid = new Grid(new int[30]);
    lamp(grid, 5);
    lamp(grid, 20);

    var found = Ornaments.read(grid, List.of());

    assertEquals(1, found.parts().size());
    assertEquals(2, found.parts().getFirst().places().size());
    assertEquals(2, found.parts().getFirst().pieces().size());
    assertTrue(grid.open().isEmpty());
  }

  @Test
  void aThingThatStandsOnceIsLeftToTheSummary() {
    var grid = new Grid(new int[30]);
    lamp(grid, 5);

    var found = Ornaments.read(grid, List.of());

    assertTrue(found.parts().isEmpty());
    assertEquals(2, grid.open().size());
  }
}
