package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Which columns over a road or a water are one pass of it under the structure. The station of a
/// column here is its z.
final class DrawnPassTest {
  private static final int WIDTH = 5;

  @Test
  void joinsColumnsThatTouchAtACornerOnly() {
    var below = below(0, 0, 1, 1, 2, 2);

    assertEquals(
        List.of(new StructureDrawing.Pass(0, 2, new StructureDrawing.Crossing(40, 7))), of(below));
  }

  @Test
  void takesTheHigherSurfaceOfTwoColumnsWithAsLittleRoom() {
    var below = new HashMap<Position, StructureDrawing.Crossing>();
    below.put(new Position(0, 0, 0), new StructureDrawing.Crossing(41, 7));
    below.put(new Position(1, 0, 0), new StructureDrawing.Crossing(40, 7));

    assertEquals(41, of(below).getFirst().least().surface());
    below.put(new Position(0, 0, 0), new StructureDrawing.Crossing(40, 7));
    below.put(new Position(1, 0, 0), new StructureDrawing.Crossing(41, 7));
    assertEquals(41, of(below).getFirst().least().surface());
  }

  @Test
  void keepsApartColumnsThatDoNotTouch() {
    assertEquals(2, of(below(0, 0, 0, 2)).size());
  }

  @Test
  void joinsGroupsWhoseStationsOverlapOrFollowOnEachOther() {
    // Stations 5, 0 to 4 and 1 to 2 in the order of their columns, none of which touch.
    var below = below(-9, 5, 0, 0, 0, 1, 0, 2, 0, 3, 0, 4, 5, 1, 5, 2);
    below.put(new Position(5, 0, 2), new StructureDrawing.Crossing(39, 3));

    assertEquals(
        List.of(new StructureDrawing.Pass(0, 5, new StructureDrawing.Crossing(39, 3))), of(below));
  }

  /// Two legs of a path that come near each other.
  @Test
  void keepsApartColumnsThatTouchFurtherAlongThanTheDeckIsWide() {
    var below = below(0, 0, 1, 1);

    assertEquals(1, StructureDrawing.passes(below, at -> at.x() == 0 ? 0 : WIDTH, WIDTH).size());
    assertEquals(
        2, StructureDrawing.passes(below, at -> at.x() == 0 ? 0 : WIDTH + 1, WIDTH).size());
  }

  private static List<StructureDrawing.Pass> of(Map<Position, StructureDrawing.Crossing> below) {
    return StructureDrawing.passes(below, at -> (int) at.z(), WIDTH);
  }

  /// Columns given as x and z, each with 7 blocks clear.
  private static Map<Position, StructureDrawing.Crossing> below(long... pairs) {
    var below = new HashMap<Position, StructureDrawing.Crossing>();
    for (int i = 0; i < pairs.length; i += 2) {
      below.put(new Position(pairs[i], 0, pairs[i + 1]), new StructureDrawing.Crossing(40, 7));
    }
    return below;
  }
}
