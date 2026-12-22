package fixture.road.authoring;

import static fixture.road.authoring.TestSite.corner;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/// The formation the stand-in road publishes, and every reason it refuses to.
final class RoadSolverTest {
  /// A deck one block above the top of the ground.
  private static final long DECK = TestSite.GROUND + 1;

  /// The ground the formation asks for, and where.
  @Nested
  class Formations {
    @Test
    void pinsTheGroundUnderTheWholeWidthAndKeepsTheDeckAndEightBlocksAboveItClear() {
      var site = new TestSite(List.of(corner(0, DECK, 0), corner(2, DECK, 0)), 3);

      List<Formation.Row> rows = site.rows();

      assertEquals(9, rows.size());
      assertEquals(new Formation.Row(0, -1, TestSite.GROUND, 9, 0), rows.getFirst());
      assertEquals(new Formation.Row(2, 1, TestSite.GROUND, 9, 0), rows.getLast());
    }

    @Test
    void leavesOutStationsWhoseGroundIsTooFarBelowOrAbove() {
      var site =
          new TestSite(List.of(corner(0, DECK, 0), corner(8, DECK, 0)), 3)
              .ground(1, 0, (int) DECK - 3)
              .ground(2, 0, (int) DECK - 4)
              .ground(5, 0, (int) DECK + 8)
              .ground(6, 0, (int) DECK + 9)
              // Only the ground under the center of the deck counts.
              .ground(7, 1, 0);

      List<Integer> pinned = site.rows().stream().map(Formation.Row::x).distinct().toList();

      assertEquals(List.of(0, 1, 3, 4, 5, 7, 8), pinned);
      assertEquals(21, site.rows().size());
    }

    @Test
    void pinsEachStationOfAClimbDirectlyUnderItsDeck() {
      var site = new TestSite(List.of(corner(0, DECK, 0), corner(6, DECK + 1, 0)), 3);

      List<Integer> tops = site.rows().stream().filter(r -> r.z() == 0).map(r -> r.topY()).toList();

      assertEquals(List.of(63, 63, 63, 64, 64, 64, 64), tops);
    }

    @Test
    void aClimbMayStartWhereTheLegOfACurveEnds() {
      var site =
          new TestSite(
                  List.of(
                      corner(0, DECK, 12),
                      corner(0, DECK, 0),
                      corner(8, DECK, 0),
                      corner(20, DECK + 2, 0)),
                  3)
              .radius(4L, 0L);

      assertTrue(!site.rows().isEmpty());
    }

    @Test
    void aClimbMayStartHalfTheDeckWidthPastASharpTurn() {
      var site =
          new TestSite(
              List.of(
                  corner(0, DECK, 0),
                  corner(20, DECK, 0),
                  corner(20, DECK, 2),
                  corner(20, DECK + 2, 20)),
              5);

      assertTrue(!site.rows().isEmpty());
    }
  }

  /// The nearest a climb may come to a sharp turn on a deck 5 wide, which is 2 stations. The turns
  /// are of 45 degrees: beside a right angle, a leg of 1 cell cannot be laid at all.
  @Nested
  class ClimbsBesideSharpTurns {
    @Test
    void aClimbMayEndHalfTheDeckWidthBeforeTheTurn() {
      assertTrue(!beforeTheTurn(18).rows().isEmpty());
    }

    @Test
    void aClimbThatEndsOneStationCloserIsRefused() {
      assertStop(beforeTheTurn(19), "too close to the turn at corner 3", "line", 2);
    }

    @Test
    void aClimbMayStartHalfTheDeckWidthAfterTheTurn() {
      assertTrue(!afterTheTurn(22).rows().isEmpty());
    }

    @Test
    void aClimbThatStartsOneStationCloserIsRefused() {
      assertStop(afterTheTurn(21), "too close to the turn at corner 2", "line", 1);
    }

    /// East to a turn at x = 20 and off to the south-east, with a climb of 2 blocks that ends at
    /// `top`.
    private TestSite beforeTheTurn(int top) {
      return new TestSite(
          List.of(
              corner(0, DECK, 0),
              corner(top, DECK + 2, 0),
              corner(20, DECK + 2, 0),
              corner(30, DECK + 2, 10)),
          5);
    }

    /// South-east to a turn at (20, 20) and east from there, with a climb of 2 blocks that starts
    /// at `foot`.
    private TestSite afterTheTurn(int foot) {
      return new TestSite(
          List.of(
              corner(0, DECK, 0),
              corner(20, DECK, 20),
              corner(foot, DECK, 20),
              corner(40, DECK + 2, 20)),
          5);
    }
  }

  /// Members that no line can be laid from.
  @Nested
  class Members {
    @Test
    void aLineOfOneCorner() {
      var site = new TestSite(List.of(corner(0, DECK, 0)), 3);

      assertStop(site, "at least two corners", "line", -1);
      assertEquals(site.bounds, site.stop().box());
    }

    @Test
    void aCornerOutsideTheSite() {
      var site = new TestSite(List.of(corner(0, DECK, 0), corner(64, DECK, 0)), 3);

      assertStop(site, "Corner 2 of the road's line lies outside the site", "line", 1);
    }

    @Test
    void twoCornersInOneColumn() {
      var site = new TestSite(List.of(corner(0, DECK, 0), corner(0, DECK + 1, 0)), 3);

      assertStop(site, "Corners 1 and 2 of the road's line share one column", "line", 1);
    }

    @Test
    void radiiThatDoNotMatchTheInnerCorners() {
      var site = new TestSite(bend(), 3).radius(0L, 0L);

      assertStop(site, "one radius for each corner between its ends: 1, not 2", "radius", -1);
    }

    @Test
    void aNegativeRadius() {
      var site = new TestSite(bend(), 3).radius(-1L);

      assertStop(site, "Radius 1 is -1", "radius", 0);
    }

    @Test
    void theLargestRadiusAPathTakesAndOneLarger() {
      var largest = new TestSite(bend(), 3).radius(33_554_432L);
      var larger = new TestSite(bend(), 3).radius(33_554_433L);

      // The largest one passes the members' check and is too large only for these legs.
      assertStop(largest, "A radius is too large", "radius", -1);
      assertStop(larger, "Radius 1 is 33554433", "radius", 0);
    }

    @Test
    void aRadiusOnAStraightCornerIsNoCurve() {
      var site =
          new TestSite(List.of(corner(0, DECK, 0), corner(10, DECK, 0), corner(22, DECK + 2, 0)), 3)
              .radius(4L);

      assertTrue(!site.rows().isEmpty());
    }

    @Test
    void aDeckWiderThanARoadTakes() {
      var site = new TestSite(bend(), 67);

      assertStop(site, "A road takes at most 65", "width", -1);
    }

    @Test
    void aLineLongerThanARoadTakes() {
      var line = new ArrayList<Position>();
      for (int i = 0; i <= 1100; i++) {
        line.add(corner(i % 2 == 0 ? 0 : 60, DECK, 0));
      }

      assertStop(new TestSite(line, 3), "66000 blocks long", "line", -1);
    }

    @Test
    void anEvenWidthAndAWidthWithNoRoomForASurface() {
      var even = new TestSite(bend(), 4);
      var narrow = new TestSite(bend(), 1);

      assertStop(even, "odd number of at least 3, not 4", "width", -1);
      assertStop(narrow, "odd number of at least 3, not 1", "width", -1);
    }

    @Test
    void aDeckWiderThanTheSite() {
      var site = new TestSite(bend(), 73);

      assertStop(site, "wider than the site", "width", -1);
    }
  }

  /// Lines that cannot be laid as a deck.
  @Nested
  class Lines {
    @Test
    void aLineThatDoublesStraightBack() {
      var site =
          new TestSite(List.of(corner(0, DECK, 0), corner(20, DECK, 0), corner(10, DECK, 0)), 3);

      assertStop(site, "cannot be laid", "line", -1);
    }

    @Test
    void aRadiusTooLargeForTheLegsBesideItsCorner() {
      var site = new TestSite(bend(), 3).radius(40L);

      assertStop(site, "A radius is too large", "radius", -1);
    }

    @Test
    void aDeckTooWideForTheTurnsOfTheLine() {
      var site =
          new TestSite(List.of(corner(9, DECK, 9), corner(8, DECK, 9), corner(11, DECK, 10)), 3);

      assertStop(site, "A deck this wide cannot be laid", "width", -1);
    }

    @Test
    void aLineThatFoldsPastOneOfItsCorners() {
      var site =
          new TestSite(List.of(corner(9, DECK, 9), corner(7, DECK, 11), corner(7, DECK, 8)), 3);

      assertStop(site, "misses one of its corners", "line", -1);
    }

    @Test
    void aDeckThatLeavesTheSite() {
      var site = new TestSite(List.of(corner(0, DECK, -8), corner(20, DECK, -8)), 3);

      assertStop(site, "The deck leaves the site at 0, -9", "width", -1);
      assertEquals(new Box(new Position(0, 0, -9), new Position(0, 127, -9)), site.stop().box());
    }
  }

  /// Heights the deck cannot be built to.
  @Nested
  class Heights {
    @Test
    void aCurveThatClimbsOnEitherSide() {
      var before =
          new TestSite(
                  List.of(corner(0, DECK, 0), corner(20, DECK + 1, 0), corner(20, DECK + 1, 20)), 3)
              .radius(4L);
      var after =
          new TestSite(
                  List.of(corner(0, DECK, 0), corner(20, DECK, 0), corner(20, DECK + 1, 20)), 3)
              .radius(4L);

      assertStop(before, "both curves and climbs at corner 2", "line", 1);
      assertStop(after, "both curves and climbs at corner 2", "line", 1);
    }

    @Test
    void aRunSteeperThanOneInSix() {
      var steep = new TestSite(List.of(corner(0, DECK, 0), corner(11, DECK + 2, 0)), 3);
      var steepest = new TestSite(List.of(corner(0, DECK, 0), corner(12, DECK + 2, 0)), 3);

      assertStop(
          steep, "from corner 1 to corner 2 climbs 2 blocks in 11, steeper than 1 in 6", "line", 1);
      assertEquals(
          new Box(new Position(0, DECK, 0), new Position(11, DECK + 2, 0)), steep.stop().box());
      assertTrue(!steepest.rows().isEmpty());
    }

    @Test
    void aClimbOnASlant() {
      var site = new TestSite(List.of(corner(0, DECK, 0), corner(30, DECK + 1, 30)), 3);

      assertStop(site, "climbs on a slant", "line", 1);
    }

    @Test
    void aClimbThatStartsAtASharpTurn() {
      var site =
          new TestSite(
              List.of(corner(0, DECK, 0), corner(20, DECK, 0), corner(20, DECK + 2, 20)), 3);

      assertStop(site, "too close to the turn at corner 2", "line", 1);
    }

    @Test
    void aClimbThatComesBackBesideItself() {
      var site =
          new TestSite(
              List.of(
                  corner(0, DECK, 0),
                  corner(30, DECK, 0),
                  corner(30, DECK, 3),
                  corner(28, DECK, 3),
                  corner(10, DECK + 3, 3)),
              3);

      assertStop(site, "comes back within its width of itself", "line", -1);
    }

    @Test
    void groundThatWasNotCaptured() {
      var site = new TestSite(bend(), 3).withoutCapture();

      assertStop(site, "no captured ground at 0, 0", "line", -1);
    }
  }

  /// A level line with one sharp corner between its ends.
  private static List<Position> bend() {
    return List.of(corner(0, DECK, 0), corner(10, DECK, 0), corner(10, DECK, 10));
  }

  /// The stop of a refused solve names the road's member, and its row when `row` is not -1.
  private static void assertStop(TestSite site, String reason, String member, int row) {
    Stop stop = site.stop();

    assertTrue(stop.reason().contains(reason), stop.reason());
    StopSubject subject = stop.subject().orElseThrow();
    assertEquals(new Name("road"), subject.element());
    assertEquals(new Name(member), subject.member());
    assertEquals(row < 0 ? OptionalInt.empty() : OptionalInt.of(row), subject.row());
  }
}
