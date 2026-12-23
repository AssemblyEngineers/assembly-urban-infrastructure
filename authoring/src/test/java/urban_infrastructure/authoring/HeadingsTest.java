package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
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

  /// The station in the middle of the short straight part between two arcs, or at the end of a line
  /// that stops just after one, is between no two stations of its leg.
  @Test
  void aStationBetweenTwoArcsHasTheHeadingOfTheLegThere() {
    assertEquals(List.of("EAST 0"), runs(corners(2, 6, 10, 6, 16, 12, 28, 12), 0, 10, 10, 0));
    assertEquals(List.of("EAST 0"), runs(corners(0, 0, 38, 0, 43, -5), 0, 17, 0));
    assertEquals(List.of("EAST 0"), runs(corners(0, 0, 40, 0, 60, 20, 100, 20), 0, 34, 34, 0));
  }

  @Test
  void aHeadingThatOneCornerReadsOddlyIsNotCarriedIntoTheNext() {
    assertEquals(
        List.of("EAST 0", "NORTH 91"), runs(corners(0, 0, 64, 0, 85, -19, 125, -69), 0, 6, 316, 0));
    assertEquals(
        List.of("NORTH 0", "EAST 66", "SOUTH 74"),
        runs(corners(0, 0, -12, -19, -16, -50, -10, -48, 19, 1), 0, 70, 1, 8, 0));
    assertEquals(
        List.of("EAST 0", "NORTH 50", "WEST 51"),
        runs(corners(0, 0, 45, 0, 49, -4, 4, -4), 0, 2, 1, 0));
  }

  @Test
  void theStationOfASharpCornerHasTheHeadingOfTheLegThatEndsThere() {
    assertEquals(
        List.of("NORTH 0", "EAST 21", "SOUTH 41"),
        runs(corners(0, 20, 0, 0, 20, 0, 20, 20), 0, 0, 6, 0));
  }

  /// A wide arc leaves 4 blocks of the diagonal leg after a tight one, so the middle of them is
  /// near the tight one, and what the wide arc reads as south stays south.
  @Test
  void theCornersArePartedInTheMiddleOfTheStraightPartBetweenTheirArcs() {
    assertEquals(
        List.of("EAST 0", "SOUTH 39"), runs(corners(0, 0, 30, 0, 60, 30, 60, 90), 0, 2, 90, 0));
  }

  /// The walk steps away from the middle of the second leg of this line before it comes to it.
  @Test
  void aLineThatStepsBesideTheMiddleOfALegIsReadAtTheNearestStation() {
    assertEquals(
        List.of("WEST 0", "SOUTH 8", "EAST 11", "NORTH 25", "EAST 46"),
        runs(corners(0, 0, -7, 3, -3, 5, 4, 8, 11, -7, 16, -10), 0, 1, 76, 3, 19, 0));
  }

  /// The line comes back past the middle of a leg after a sharp corner, where the arcs stop.
  @Test
  void theMiddleOfALegIsNotLookedForBeyondWhereTheArcsStop() {
    assertEquals(
        List.of("WEST 0", "NORTH 3", "WEST 30", "SOUTH 32", "WEST 37"),
        runs(
            corners(0, 0, -2, -2, 1, -6, 9, -15, 9, -16, 8, -17, 10, -14, 8, -14),
            0,
            1,
            26,
            1,
            1,
            0,
            0,
            0));
  }

  /// The middle of the fourth leg of this line is on the first one.
  @Test
  void aLineThatCrossesItselfIsReadAtTheLaterPass() {
    assertEquals(
        List.of("EAST 0", "SOUTH 41", "WEST 60", "NORTH 81", "WEST 120"),
        runs(corners(0, 0, 40, 0, 40, 20, 20, 20, 20, -20, 0, -20), 0, 6, 6, 6, 6, 0));
  }

  /// The first leg of this line passes 2 blocks from the middle of the second one.
  @Test
  void aLineThatDoublesBackIsNotReadBeforeItComesToTheLeg() {
    assertEquals(
        List.of("EAST 0", "SOUTH 16", "WEST 19", "SOUTH 29", "EAST 30"),
        runs(corners(0, 0, 30, 0, 0, 4, 30, 8), 0, 1, 1, 0));
  }

  /// One and two corners at many angles and radii, mirrored all eight ways.
  @Test
  void everyStationHasTheHeadingThatTheLegsAndTheTurnOfItsArcGive() {
    int[][] legs = {{1, 0}, {3, 1}, {2, 1}, {1, 1}, {5, 6}, {1, 2}, {1, 4}, {0, 1}, {-1, 1}};
    var held = new Held();
    for (int[] second : legs) {
      for (int[] third : legs) {
        for (long radius : new long[] {1, 2, 3, 4, 6, 9, 14}) {
          for (int turned = 0; turned < 8; turned++) {
            long[] ends = {0, 0, 20, 0, 0, 0, 0, 0};
            ends[4] = ends[2] + second[0] * (24 / Math.max(Math.abs(second[0]), second[1]));
            ends[5] = ends[3] + second[1] * (24 / Math.max(Math.abs(second[0]), second[1]));
            ends[6] = ends[4] + third[0] * (24 / Math.max(Math.abs(third[0]), third[1]));
            ends[7] = ends[5] + third[1] * (24 / Math.max(Math.abs(third[0]), third[1]));
            held.hold(turned(turned, ends), List.of(0L, radius, radius, 0L));
          }
        }
      }
    }
    assertTrue(held.laid > 2000 && held.changed > 100, held.toString());
    assertEquals(List.of(), held.wrong);
  }

  /// S curves and quarter turns in two bends, over a middle leg at and beside 45 degrees, at every
  /// radius up to the widest that fits, where nothing straight is left between the arcs.
  @Test
  void sCurvesHaveTheHeadingsOfTheirLegsAtEveryRadius() {
    var held = new Held();
    for (long m : new long[] {5, 8, 12, 17, 26}) {
      for (long[] middle : new long[][] {{m, m}, {m, m - 1}, {m - 1, m}}) {
        long x = 30 + middle[0];
        long z = middle[1];
        for (long[] last : new long[][] {{x + 30, z}, {x, z + 30}}) {
          for (int turned = 0; turned < 8; turned++) {
            List<Position> corners = turned(turned, 0, 0, 30, 0, x, z, last[0], last[1]);
            for (long radius = 1; held.hold(corners, List.of(0L, radius, radius, 0L)); radius++) {}
          }
        }
      }
    }
    assertTrue(held.laid > 5000 && held.changed > 600, held.toString());
    assertEquals(List.of(), held.wrong);
  }

  /// Lines held to a rule that reads the legs and the turn of each arc from the corners, over the
  /// cells that the Engine says are of the arc.
  private static final class Held {
    private int laid;
    private int changed;
    private final List<String> wrong = new ArrayList<>();

    /// @return false when the Engine does not lay the line
    boolean hold(List<Position> corners, List<Long> radii) {
      try {
        LaidLine.of(corners, radii);
      } catch (LaidLine.Unlayable unfit) {
        return false;
      }
      laid++;
      var cells = new ArrayList<LineCell>();
      CurvedLine.cursor(corners, radii, 0).forEachRemaining(cells::add);
      List<Side> read = walk(corners, radii).stream().map(Path.Cell::facing).toList();
      List<Side> expected = expected(corners, radii, cells);
      List<Side> headings = headings(corners, radii);
      if (!expected.equals(read)) {
        changed++;
      }

      var joins = new HashSet<Integer>();
      for (int station = 0; station < cells.size(); station++) {
        Side heading = headings.get(station);
        if (heading == expected.get(station)) {
          continue;
        }
        // Where an arc leaves less than 2 blocks of a leg before the next one, the station between
        // them may take the leg's heading rather than what the Engine reads there. Only one does.
        int corner = cells.get(station).corner();
        boolean joined = false;
        for (int leg = corner - 1; leg <= corner && !joined; leg++) {
          joined =
              leg > 0
                  && leg < corners.size() - 2
                  && heading == leg(corners, leg)
                  && straight(corners, radii, leg) < 2
                  && joins.add(leg);
        }
        if (!joined) {
          wrong.add(corners + " " + radii + " at " + station);
        }
      }
      return true;
    }

    @Override
    public String toString() {
      return laid + " lines, " + changed + " with a heading kept";
    }
  }

  /// Over the cells of each arc, from the last to the first: never further along the turn than the
  /// cell after, and ending on the leg after. A heading that is not part of the turn is not kept.
  private static List<Side> expected(
      List<Position> corners, List<Long> radii, List<LineCell> cells) {
    var headings = new ArrayList<>(cells.stream().map(cell -> cell.cell().facing()).toList());
    for (int corner = 1; corner + 1 < corners.size(); corner++) {
      if (!LaidLine.curves(corners, radii, corner)) {
        continue;
      }
      var way = new ArrayList<>(List.of(leg(corners, corner - 1)));
      int quarters = turn(corners, corner) > 0 ? 1 : 3;
      while (way.getLast() != leg(corners, corner)) {
        way.add(CLOCKWISE.get((CLOCKWISE.indexOf(way.getLast()) + quarters) % 4));
      }

      int reached = way.size() - 1;
      for (int station = cells.size() - 1; station >= 0; station--) {
        if (cells.get(station).corner() != corner) {
          continue;
        }
        if (way.contains(headings.get(station))) {
          reached = Math.min(reached, way.indexOf(headings.get(station)));
        }
        headings.set(station, way.get(reached));
      }
    }
    return headings;
  }

  private static final List<Side> CLOCKWISE = List.of(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST);

  /// The rule by which the Engine reads a heading: 45 degrees counts as east or west.
  private static Side leg(List<Position> corners, int leg) {
    long x = corners.get(leg + 1).x() - corners.get(leg).x();
    long z = corners.get(leg + 1).z() - corners.get(leg).z();
    if (Math.abs(x) >= Math.abs(z)) {
      return x > 0 ? Side.EAST : Side.WEST;
    }
    return z > 0 ? Side.SOUTH : Side.NORTH;
  }

  /// The angle that the line turns by at a corner, more than 0 to the right.
  private static double turn(List<Position> corners, int corner) {
    Position before = corners.get(corner - 1);
    Position at = corners.get(corner);
    Position after = corners.get(corner + 1);
    double turn =
        Math.atan2(after.z() - at.z(), after.x() - at.x())
            - Math.atan2(at.z() - before.z(), at.x() - before.x());
    return Math.IEEEremainder(turn, 2 * Math.PI);
  }

  /// How much of a leg no arc takes, for a leg between two arcs.
  private static double straight(List<Position> corners, List<Long> radii, int leg) {
    Position from = corners.get(leg);
    Position to = corners.get(leg + 1);
    return Math.hypot(to.x() - from.x(), to.z() - from.z())
        - radii.get(leg) * Math.tan(Math.abs(turn(corners, leg)) / 2)
        - radii.get(leg + 1) * Math.tan(Math.abs(turn(corners, leg + 1)) / 2);
  }

  /// Where the headings of a line change, and to what.
  private static List<String> runs(List<Position> corners, long... radii) {
    List<Side> headings = headings(corners, LongStream.of(radii).boxed().toList());
    return IntStream.range(0, headings.size())
        .filter(station -> station == 0 || headings.get(station) != headings.get(station - 1))
        .mapToObj(station -> headings.get(station) + " " + station)
        .toList();
  }

  /// The corners at some points, mirrored in one of the eight ways.
  private static List<Position> turned(int way, long... at) {
    return corners(at).stream()
        .map(corner -> {
          long x = (way & 1) == 0 ? corner.x() : -corner.x();
          long z = (way & 2) == 0 ? corner.z() : -corner.z();
          return (way & 4) == 0 ? new Position(x, 64, z) : new Position(z, 64, x);
        })
        .toList();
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
