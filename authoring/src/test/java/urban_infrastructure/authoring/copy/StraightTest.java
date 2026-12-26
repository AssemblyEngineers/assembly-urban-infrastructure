package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

class StraightTest {
  @Test
  void takesTheMiddleOfALayerOfEvenWidthOnItsNearerSide() {
    var layer = Scene.positions();
    for (long x = 0; x < 20; x++) {
      for (long z = 4; z <= 7; z++) {
        layer.add(new Position(x, 0, z));
      }
    }

    var line = Straight.of(layer);

    assertEquals(new Position(0, 0, 5), line.from());
    assertEquals(new Position(19, 0, 5), line.to());
  }

  @Test
  void givesNoLineWhereNoStretchIsStraight() {
    var layer = Scene.positions();
    for (long x = 0; x < 60; x++) {
      layer.add(new Position(x, 0, Math.round(12 * Math.sin(x / 3.0))));
    }

    assertNull(Straight.of(layer));
  }
}
