package fixture.road.authoring;

import static fixture.road.authoring.TestSite.corner;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import fixture.road.SolvedFrom;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.SolvedMember;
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
    void keepsTheGroundItFoundFirstUnderAColumnItHolds() {
      var site = new TestSite(List.of(corner(0, DECK, 0), corner(8, DECK, 0)), 3);
      site.ground(2, 0, (int) DECK - 4).accept();
      // An earthwork fills under one station, and an abutment takes the ground under another.
      site.ground(2, 0, (int) DECK - 1).ground(5, 0, (int) DECK - 9);

      List<Integer> pinned =
          site.accept().rows().stream().map(Formation.Row::x).distinct().toList();

      assertEquals(List.of(0, 1, 3, 4, 5, 6, 7, 8), pinned);
    }

    @Test
    void readsAColumnThatIsNewToItFromTheWorld() {
      var site = new TestSite(List.of(corner(0, DECK, 0), corner(8, DECK, 0)), 3);
      site.accept();
      site.line(List.of(corner(0, DECK, 0), corner(12, DECK, 0))).ground(10, 0, (int) DECK - 9);

      List<Integer> pinned = site.rows().stream().map(Formation.Row::x).distinct().toList();

      assertEquals(List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 11, 12), pinned);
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

      assertStop(site, "Corner 2 of the road's line lies outside the assembly", "line", 1);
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
      for (int i = 0; i <= 660; i++) {
        line.add(corner(i % 2 == 0 ? 0 : 100, DECK, 0));
      }
      var site = new TestSite(line, 3).bounds(corner(-8, 0, -8), corner(127, 127, 63));

      assertStop(site, "66000 blocks long", "line", -1);
    }

    @Test
    void asManyCornersAsARoadTakesAndOneMore() {
      var most = new TestSite(straight(1024), 3).bounds(corner(-8, 0, -8), corner(1100, 127, 8));
      var more = new TestSite(straight(1025), 3).bounds(corner(-8, 0, -8), corner(1100, 127, 8));

      assertEquals(3 * 1024, most.rows().size());
      assertStop(more, "1025 corners. A road takes at most 1024", "line", -1);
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

      assertStop(site, "wider than the assembly", "width", -1);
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
    void aFoldTooDeepThatOnlyWalkingFinds() {
      var site =
          new TestSite(List.of(corner(2, DECK, 3), corner(0, DECK, 0), corner(1, DECK, 2)), 3);

      assertStop(site, "cannot be laid: the line folds back on itself too far", "line", -1);
    }

    @Test
    void aRadiusTooLargeForTheLegsBesideItsCorner() {
      var site = new TestSite(bend(), 3).radius(40L);

      assertStop(site, "A radius is too large", "radius", -1);
    }

    @Test
    void aDeckTooWideForTheTurnsOfTheLine() {
      var site =
          new TestSite(List.of(corner(0, DECK, 0), corner(20, DECK, 0), corner(20, DECK, 2)), 9);

      assertStop(site, "A deck this wide cannot be laid", "width", -1);
    }

    @Test
    void aLineThatFoldsPastOneOfItsCorners() {
      var site =
          new TestSite(List.of(corner(9, DECK, 9), corner(7, DECK, 11), corner(7, DECK, 8)), 3);

      assertStop(site, "folds back on itself at corner 2", "line", 1);
    }

    @Test
    void aNextLegThatTakesTheCornersCellOutOfTheWalk() {
      var site =
          new TestSite(List.of(corner(0, DECK, 0), corner(0, DECK, 4), corner(1, DECK, 2)), 3);

      assertStop(site, "folds back on itself at corner 2", "line", 1);
    }

    @Test
    void aFoldBeforeACornerTheWalkStillPasses() {
      var site =
          new TestSite(
                  List.of(
                      corner(4, DECK, 5),
                      corner(1, DECK, 1),
                      corner(2, DECK, 2),
                      corner(2, DECK, 3),
                      corner(1, DECK, 0)),
                  3)
              .radius(0L, 2L, 0L);

      assertStop(site, "folds back on itself at corner 2", "line", 1);
    }

    @Test
    void cornersWhoseStationsGoBackwards() {
      var site =
          new TestSite(
              List.of(
                  corner(0, DECK, 5), corner(1, DECK, 0), corner(1, DECK, 1), corner(0, DECK, 0)),
              3);

      assertStop(site, "folds back on itself at corner 3", "line", 2);
    }

    @Test
    void aDeckThatLeavesTheSite() {
      var site = new TestSite(List.of(corner(0, DECK, -8), corner(20, DECK, -8)), 3);

      assertStop(site, "The deck leaves the assembly at 0, -9", "width", -1);
      assertEquals(new Box(new Position(0, 0, -9), new Position(0, 127, -9)), site.stop().box());
    }
  }

  /// Lines that pass through a column twice, at one height, before they climb.
  @Nested
  class Loops {
    @Test
    void theClimbAfterACrossedCornerStartsAtTheSecondPass() {
      var site =
          new TestSite(
                  List.of(
                      corner(6, DECK, 2),
                      corner(6, DECK, 10),
                      corner(2, DECK, 10),
                      corner(2, DECK, 6),
                      corner(6, DECK, 6),
                      corner(31, DECK + 1, 6)),
                  3)
              .radius(1L, 1L, 1L, 0L);

      List<Formation.Row> climb =
          site.rows().stream().filter(row -> row.x() >= 8 && row.z() >= 5 && row.z() <= 7).toList();

      // The pinned ground is one below the deck, which steps up 13 cells past x = 6.
      assertEquals(3 * 24, climb.size());
      for (Formation.Row row : climb) {
        assertEquals(row.x() < 19 ? DECK - 1 : DECK, row.topY(), row.toString());
      }
    }

    @Test
    void aLongClimbStartsWhereTheLineCrossesItself() {
      var site =
          new TestSite(
                  List.of(
                      corner(0, DECK, 30),
                      corner(40, DECK, 30),
                      corner(40, DECK, 50),
                      corner(25, DECK, 50),
                      corner(25, DECK, 30),
                      corner(25, DECK + 6, -40)),
                  3)
              .radius(5L, 5L, 5L, 0L)
              .bounds(corner(-8, 0, -48), corner(63, 127, 63));

      List<Formation.Row> climb =
          site.rows().stream().filter(row -> row.x() == 25 && row.z() < 30).toList();

      // The ground carries the deck up to 2 blocks above where it started, the 29th cell north
      // of the crossing. The third block starts at the 30th.
      assertEquals(29, climb.size());
      for (Formation.Row row : climb) {
        int cell = 30 - row.z();
        long height = DECK + (cell >= 6 ? 1 : 0) + (cell >= 18 ? 1 : 0);
        assertEquals(height - 1, row.topY(), row.toString());
      }
    }
  }

  /// Heights the deck cannot be built to.
  @Nested
  class Heights {
    @Test
    void aCurveThatClimbsOnEitherSideStepsOneBlockAtATime() {
      var before =
          new TestSite(
                  List.of(corner(0, DECK, 0), corner(20, DECK + 1, 0), corner(20, DECK + 1, 20)), 3)
              .radius(4L);
      var after =
          new TestSite(
                  List.of(corner(0, DECK, 0), corner(20, DECK, 0), corner(20, DECK + 1, 20)), 3)
              .radius(4L);

      for (TestSite site : List.of(before, after)) {
        var tops = new HashMap<Position, Integer>();
        site.rows().forEach(row -> tops.put(new Position(row.x(), 0, row.z()), row.topY()));

        assertEquals(
            Set.of((int) DECK - 1, (int) DECK), new HashSet<>(tops.values()), tops.toString());
        tops.forEach((column, top) -> {
          for (Position beside :
              List.of(
                  new Position(column.x() + 1, 0, column.z()),
                  new Position(column.x(), 0, column.z() + 1))) {
            assertTrue(Math.abs(tops.getOrDefault(beside, top) - top) <= 1, column.toString());
          }
        });
      }
    }

    @Test
    void aClimbThatNoStepsOfOneBlockCanMake() {
      var site =
          new TestSite(
                  List.of(
                      corner(0, DECK, 0),
                      corner(12, DECK + 2, 0),
                      corner(12, DECK + 4, 12),
                      corner(0, DECK + 6, 12)),
                  17)
              .radius(1L, 1L);

      assertStop(
          site,
          "cannot climb its line in steps of one block. Use a larger radius, a narrower deck or"
              + " less grade.",
          "line",
          3);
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

  /// Lines that come back past a rounded corner, nearer to it than the arc of that corner does.
  @Nested
  class LaterPasses {
    @Test
    void leaveARoundedCornerItsOwnStation() {
      var site =
          wide(
                  corner(-60, 94, 0),
                  corner(0, 100, 0),
                  corner(100, 100, 0),
                  corner(100, 100, 100),
                  corner(160, 100, 100),
                  corner(160, 100, -12),
                  corner(100, 100, -12))
              .radius(0L, 40L, 40L, 20L, 20L);

      assertInstanceOf(Solution.class, site.solve());
    }

    @Test
    void doNotSpreadAClimbOverTheLineThatFollowsIt() {
      var site =
          wide(
                  corner(0, 100, 0),
                  corner(100, 125, 0),
                  corner(100, 125, 100),
                  corner(160, 125, 100),
                  corner(160, 125, -12),
                  corner(60, 125, -12))
              .radius(40L, 40L, 20L, 20L);

      assertStop(
          site, "from corner 1 to corner 2 climbs 25 blocks in 99, steeper than 1 in 6", "line", 1);
    }

    @Test
    void leaveEveryRunOfAClimbItsStations() {
      var site =
          wide(
                  corner(0, 100, 0),
                  corner(100, 110, 0),
                  corner(100, 120, 100),
                  corner(160, 126, 100),
                  corner(160, 140, -12),
                  corner(60, 150, -12))
              .radius(40L, 40L, 20L, 20L);

      assertInstanceOf(Solution.class, site.solve());
    }

    @Test
    void stopAShortLineThatDoublesBackWithAReason() {
      var site =
          new TestSite(
                  List.of(
                      corner(0, 101, 1),
                      corner(0, 100, 10),
                      corner(8, 100, 9),
                      corner(2, 100, 5),
                      corner(0, 100, 9)),
                  3)
              .radius(3L, 1L, 2L);

      assertStop(site, "comes back within its width of itself at another height", "line", -1);
    }

    private static TestSite wide(Position... corners) {
      return new TestSite(List.of(corners), 9)
          .bounds(new Position(-64, 0, -64), new Position(191, 191, 127));
    }
  }

  /// The deck's section, and what one solve answers for.
  @Nested
  class Decks {
    @Test
    void oneSolveGivesTheFormationAndWhatItWasSolvedFrom() {
      var site = new TestSite(bend(), 3);

      Solution solution = assertInstanceOf(Solution.class, site.solve());

      assertEquals(new Name("formation"), solution.member());
      SolvedMember solved = solution.others().getFirst();
      assertEquals(new Name("solved"), solved.member());
      assertNotNull(SolvedFrom.forms(solved.data(), site.element()));
    }

    @Test
    void theSavedFileNoLongerMatchesOnceAByteOfItDiffers() {
      var site = new TestSite(bend(), 3);
      ByteBuffer saved = assertInstanceOf(Solution.class, site.solve()).others().getFirst().data();

      for (int at : new int[] {0, 1, 32, 33, 64}) {
        ByteBuffer changed = ByteBuffer.allocate(saved.remaining()).put(saved.duplicate()).flip();
        changed.put(at, (byte) (changed.get(at) + 1));

        assertNull(SolvedFrom.forms(changed, site.element()), "byte " + at);
      }
      assertNull(SolvedFrom.forms(saved.duplicate().limit(64), site.element()));
    }

    @Test
    void aKitWithoutTheSectionOfTheDecksWidth() {
      var site = new TestSite(bend(), 3).deckRows(0);

      assertStop(site, "The kit plain has no section deck_3", "kit", -1);
    }

    @Test
    void aSectionMoreThanOneBlockThick() {
      var site = new TestSite(bend(), 3).deckRows(2);

      assertStop(site, "is not one block thick under the whole width of 3", "kit", -1);
    }

    @Test
    void aSectionNarrowerThanTheDeck() {
      var site = new TestSite(bend(), 3).columnsShort(1);

      assertStop(site, "is not one block thick under the whole width of 3", "kit", -1);
    }
  }

  /// A straight line along x with a corner in every cell.
  private static List<Position> straight(int corners) {
    return IntStream.range(0, corners).mapToObj(x -> corner(x, DECK, 0)).toList();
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
