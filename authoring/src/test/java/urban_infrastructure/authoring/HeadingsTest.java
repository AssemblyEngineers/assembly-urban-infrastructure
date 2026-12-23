package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.assemblyengine.extension.api.space.lines.CurvedLine;
import org.assemblyengine.extension.api.space.lines.LineCell;
import org.junit.jupiter.api.Test;

/// The Engine says which corner each cell of a line is of, which it tells no component. These tests
/// read it, to hold the headings to the rule on arcs of many shapes.
final class HeadingsTest {
  @Test
  void aHeadingThatAnArcLeavesForOneStationIsKept() {
    List<Position> corners = corners(2, 6, 14, 6, 27, 19);
    List<Long> radii = List.of(0L, 3L, 0L);

    List<Side> headings = headings(corners, radii);

    // The Engine reads this one cell as south between legs that it reads as east.
    Path.Cell odd = walk(corners, radii).get(14);
    assertEquals(new Position(15, 64, 7), odd.at());
    assertEquals(Side.SOUTH, odd.facing());
    assertEquals(Collections.nCopies(headings.size(), Side.EAST), headings);
  }

  @Test
  void aRealTurnStaysWhereTheEngineHasItAndTwoCornersAreJudgedApart() {
    List<Position> corners = corners(0, 0, 20, 0, 20, 20, 40, 20);
    List<Long> radii = List.of(0L, 6L, 6L, 0L);

    assertEquals(
        walk(corners, radii).stream().map(Path.Cell::facing).toList(), headings(corners, radii));
  }

  /// One and two corners at many angles and radii, mirrored all eight ways.
  @Test
  void everyHeadingIsTheEnginesButForWhatOneArcLeavesAndTakesAgain() {
    int[][] legs = {{1, 0}, {3, 1}, {2, 1}, {1, 1}, {5, 6}, {1, 2}, {1, 4}, {0, 1}, {-1, 1}};
    int laid = 0;
    int changed = 0;
    var wrong = new ArrayList<String>();
    for (int[] second : legs) {
      for (int[] third : legs) {
        for (long radius : new long[] {1, 2, 3, 4, 6, 9, 14}) {
          for (int turned = 0; turned < 8; turned++) {
            long[] ends = {0, 0, 20, 0, 0, 0, 0, 0};
            ends[4] = ends[2] + second[0] * (24 / Math.max(Math.abs(second[0]), second[1]));
            ends[5] = ends[3] + second[1] * (24 / Math.max(Math.abs(second[0]), second[1]));
            ends[6] = ends[4] + third[0] * (24 / Math.max(Math.abs(third[0]), third[1]));
            ends[7] = ends[5] + third[1] * (24 / Math.max(Math.abs(third[0]), third[1]));
            var corners = new ArrayList<Position>();
            for (int i = 0; i < 4; i++) {
              long x = (turned & 1) == 0 ? ends[2 * i] : -ends[2 * i];
              long z = (turned & 2) == 0 ? ends[2 * i + 1] : -ends[2 * i + 1];
              corners.add((turned & 4) == 0 ? new Position(x, 64, z) : new Position(z, 64, x));
            }
            List<Long> radii = List.of(0L, radius, radius, 0L);
            try {
              LaidLine.of(corners, radii);
            } catch (LaidLine.Unlayable unfit) {
              continue;
            }
            laid++;
            List<Side> expected = expected(corners, radii);
            List<Side> headings = headings(corners, radii);
            if (!expected.equals(walk(corners, radii).stream().map(Path.Cell::facing).toList())) {
              changed++;
            }
            if (!expected.equals(headings)) {
              wrong.add(corners + " " + radius);
            }
          }
        }
      }
    }
    assertTrue(laid > 2000 && changed > 100, laid + " lines, " + changed + " with a heading kept");
    assertEquals(List.of(), wrong);
  }

  /// The rule, by the corner that the Engine says each cell is of: over the cells of a corner's
  /// arc, with the last of the leg before and the first of the leg after.
  private static List<Side> expected(List<Position> corners, List<Long> radii) {
    var cells = new ArrayList<LineCell>();
    CurvedLine.cursor(corners, radii, 0).forEachRemaining(cells::add);
    var headings = new ArrayList<>(cells.stream().map(cell -> cell.cell().facing()).toList());
    for (int corner = 1; corner + 1 < corners.size(); corner++) {
      if (!LaidLine.curves(corners, radii, corner)) {
        continue;
      }
      int of = corner;
      int first = 0;
      while (cells.get(first).corner() != of) {
        first++;
      }
      int after = first;
      while (after < cells.size() - 1 && cells.get(after).corner() == of) {
        after++;
      }
      List<Side> stretch = headings.subList(first, after + 1);
      for (int i = 0; i < stretch.size(); i++) {
        int last = stretch.lastIndexOf(stretch.get(i));
        Collections.fill(stretch.subList(i, last + 1), stretch.get(i));
        i = last;
      }
    }
    return headings;
  }

  private static List<Side> headings(List<Position> corners, List<Long> radii) {
    return Headings.of(LaidLine.of(corners, radii), walk(corners, radii));
  }

  private static List<Path.Cell> walk(List<Position> corners, List<Long> radii) {
    return new Path(corners, radii, Path.Laying.WALKED).cells(0);
  }

  private static List<Position> corners(long... at) {
    var corners = new ArrayList<Position>();
    for (int i = 0; i < at.length; i += 2) {
      corners.add(new Position(at[i], 64, at[i + 1]));
    }
    return corners;
  }
}
