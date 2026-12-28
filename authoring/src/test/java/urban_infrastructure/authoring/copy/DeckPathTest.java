package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.util.List;
import org.assemblyengine.authoring.api.Stopped;
import org.junit.jupiter.api.Test;

/// Heights are followed after the reader has settled the surface and trimmed its ends.
class DeckPathTest {
  /// Build the surface at the given heights, one station at a time.
  private static List<Integer> points(int... heights) {
    var scene = new Scenes(0);
    for (int station = 0; station < heights.length; station++) {
      scene.deck(station, station, heights[station], 10, 2);
    }
    return Shape.of(scene.scene(), () -> {}).points();
  }

  @Test
  void aCrestAndADipEachNeedOneTurn() {
    assertEquals(List.of(0, 6, 12), points(8, 8, 9, 9, 9, 10, 10, 10, 9, 9, 9, 8, 8));
    assertEquals(List.of(0, 6, 12), points(10, 10, 9, 9, 9, 8, 8, 8, 9, 9, 9, 10, 10));
  }

  @Test
  void aLevelEndAndAChangeOfGradeEachNeedOneMorePoint() {
    assertEquals(List.of(0, 6, 12), points(8, 8, 9, 9, 9, 10, 10, 10, 10, 10, 10, 10, 10));
    assertEquals(List.of(0, 6, 12), points(8, 8, 9, 9, 9, 10, 10, 10, 10, 11, 11, 11, 11));
  }

  @Test
  void aDescentAtTheUpperFaceOfABlockNeedsAnotherPoint() {
    // The grade from 10 to 8 passes exactly halfway at station 3. The bridge keeps
    // height 10 there, so a surface that already dropped to 9 needs another point.
    var path = points(10, 10, 10, 9, 9, 9, 9, 9, 9, 8, 8, 8, 8);

    assertEquals(3, path.size());
  }

  @Test
  void slowClimbsStayOneGrade() {
    for (int run : List.of(6, 20)) {
      var heights = new int[3 * run + 1];
      for (int station = 0; station < heights.length; station++) {
        heights[station] = 8 + (station + run / 2) / run;
      }
      assertEquals(List.of(0, 3 * run), points(heights));
    }
  }

  @Test
  void aShortBumpOverAWholeDeckLeavesThePathLevel() {
    var scene = new Scenes(0).deck(0, 40, 8, 10, 2);
    scene.fill(18, 19, 9, 10, 9, 11, Scenes.STONE);

    var shape = Shape.of(scene.scene(), () -> {});

    assertEquals(List.of(0, 40), shape.points());
    assertEquals(8, shape.reading().line(18).y());
  }

  @Test
  void aDeckThatTurnsAtEveryStationOffersNothing() {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    for (int station = 0; station <= 40; station++) {
      int height = 8 + station % 2;
      site.fill(box(station, height, -2, station, height, 2), "smooth_stone");
      for (int edge : List.of(-2, 2)) {
        site.fill(box(station, height + 1, edge, station, height + 1, edge), "stone_brick_wall");
      }
    }

    var stop = assertInstanceOf(Stopped.class, site.survey());

    assertTrue(stop.summary().contains("uneven from station 16"), stop.summary());
    assertTrue(
        stop.summary().contains("around a stretch that is level or climbs evenly"), stop.summary());
  }
}
