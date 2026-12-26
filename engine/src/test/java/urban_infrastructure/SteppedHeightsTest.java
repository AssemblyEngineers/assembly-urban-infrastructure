package urban_infrastructure;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Heights worked out by hand for a line of seven stations toward +x, with a deck that joins
/// stations some way apart where a test needs it.
final class SteppedHeightsTest {
  private static final List<Position> WALK = IntStream.range(0, 7).mapToObj(x -> at(x, 0)).toList();

  private static final int[] ENDS = {0, 6};

  private static Position at(long x, long z) {
    return new Position(x, 0, z);
  }

  /// A deck of one column for each station, and beside it for each pair two columns that share a
  /// side and take the pair's stations.
  private static SteppedHeights.Deck deck(long width, int[]... pairs) {
    var columns = new ArrayList<Position>(WALK);
    var stations = new ArrayList<>(IntStream.range(0, WALK.size()).boxed().toList());
    for (int pair = 0; pair < pairs.length; pair++) {
      columns.add(at(0, 10 + 2L * pair));
      columns.add(at(1, 10 + 2L * pair));
      stations.add(pairs[pair][0]);
      stations.add(pairs[pair][1]);
    }
    return new SteppedHeights.Deck(
        columns, stations.stream().mapToInt(Integer::intValue).toArray(), width);
  }

  /// The corners of a line that does not turn, at some stations of a walk and at these heights.
  private static List<Position> corners(List<Position> walk, int[] at, long... heights) {
    return IntStream.range(0, at.length)
        .mapToObj(i -> new Position(walk.get(at[i]).x(), heights[i], walk.get(at[i]).z()))
        .toList();
  }

  private static long[] place(long from, long to, SteppedHeights.Deck deck) {
    return SteppedHeights.place(WALK, corners(WALK, ENDS, from, to), ENDS, List.of(deck), 1);
  }

  @Test
  void keepsTheGradeRoundedWithHalvesUpWhereItKeepsTheStep() {
    long[] heights = place(70, 73, deck(9, new int[] {1, 4}));

    assertArrayEquals(new long[] {70, 71, 71, 72, 72, 73, 73}, heights);
  }

  @Test
  void placesAStepLaterWhereStationsThatShareASideWouldBeTwoApart() {
    // The highest heights at or below the grade are 70, 70.5, 71, 71.5, 72, 72 and 73, and the
    // lowest at or above it 70, 70.5, 71.5, 71.5, 72, 72.5 and 73.
    long[] heights = place(70, 73, deck(3, new int[] {2, 5}));

    assertArrayEquals(new long[] {70, 71, 71, 72, 72, 72, 73}, heights);
  }

  @Test
  void roundsAFallsHalvesUpToo() {
    long[] heights = place(73, 70, deck(3, new int[] {2, 5}));

    assertArrayEquals(new long[] {73, 73, 72, 72, 71, 71, 70}, heights);
  }

  @Test
  void keepsTheStepInEveryDeckItIsGiven() {
    var one = deck(3, new int[] {0, 2});
    var other = deck(3, new int[] {2, 5});

    long[] heights =
        SteppedHeights.place(WALK, corners(WALK, ENDS, 70, 73), ENDS, List.of(one, other), 1);

    assertEquals(1, heights[2] - heights[0]);
    assertEquals(1, heights[5] - heights[2]);
  }

  @Test
  void givesNothingWhereTheEndsCannotBeReachedInSteps() {
    assertNull(place(70, 73, deck(9, new int[] {0, 6})));
    assertNull(place(70, 77, deck(9)));
  }

  @Test
  void roundsTheMeanOfTheHighestAndTheLowestHeights() {
    // The highest heights at or below the grade are 70, 70.33, 70.67, 71, 71.33, 71.33 and 72.
    long[] heights = place(70, 72, deck(3, new int[] {0, 5}));

    assertArrayEquals(new long[] {70, 71, 71, 71, 71, 71, 72}, heights);
  }

  @Test
  void holdsTheRoundedMeanToWhatTheEndsLeave() {
    // The mean rounds to 71 at station 0, which has to keep its written height, and to 72 at
    // station 4, which may be one step above it.
    long[] heights = place(70, 73, deck(9, new int[] {0, 4}));

    assertArrayEquals(new long[] {70, 71, 71, 71, 71, 72, 73}, heights);
  }

  @Test
  void joinsColumnsFarApartOnlyWhereHeightsAllowIt() {
    long[] drawn = {70, 71, 71, 72, 72, 73, 73};

    assertArrayEquals(drawn, place(70, 73, deck(2, new int[] {0, 5})));
    assertNull(place(70, 73, deck(3, new int[] {0, 6})));
  }

  @Test
  void joinsColumnsFarApartWithOneTurnBetweenThem() {
    var once =
        List.of(
            new Position(0, 70, 0),
            new Position(2, 71, 0),
            new Position(2, 72, 2),
            new Position(2, 73, 4));
    var twice = List.of(once.get(0), once.get(1), once.get(2), new Position(0, 73, 2));
    int[] at = {0, 2, 4, 6};
    var decks = List.of(deck(1, new int[] {1, 5}));

    assertArrayEquals(
        new long[] {70, 71, 71, 72, 72, 72, 73}, SteppedHeights.place(WALK, once, at, decks, 1));
    assertArrayEquals(
        new long[] {70, 71, 71, 72, 72, 73, 73}, SteppedHeights.place(WALK, twice, at, decks, 1));
    // A turn at the farther station is not between the two.
    var toTheTurn = List.of(deck(1, new int[] {0, 4}));
    assertArrayEquals(
        new long[] {70, 71, 71, 71, 71, 72, 73},
        SteppedHeights.place(WALK, twice, at, toTheTurn, 1));
  }

  /// The heights of 13 stations along x with corners at these stations and heights, and columns
  /// that join the two stations of each pair.
  private static long[] humped(int[] at, long[] written, int[]... pairs) {
    var walk = IntStream.range(0, 13).mapToObj(x -> at(x, 0)).toList();
    var columns = new ArrayList<Position>(walk);
    var stations = new ArrayList<>(IntStream.range(0, walk.size()).boxed().toList());
    for (int pair = 0; pair < pairs.length; pair++) {
      columns.add(at(0, 10 + 2L * pair));
      columns.add(at(1, 10 + 2L * pair));
      stations.add(pairs[pair][0]);
      stations.add(pairs[pair][1]);
    }
    var deck =
        new SteppedHeights.Deck(
            columns, stations.stream().mapToInt(Integer::intValue).toArray(), 9);
    return SteppedHeights.place(walk, corners(walk, at, written), at, List.of(deck), 1);
  }

  @Test
  void keepsALevelLegBeforeAClimbFromTurningBack() {
    // Without the condition on the level leg, station 3 stands a block above those beside it.
    assertArrayEquals(
        new long[] {70, 70, 70, 71, 71, 71, 71, 71, 71, 71, 72, 72, 73},
        humped(new int[] {0, 6, 12}, new long[] {70, 70, 73}, new int[] {3, 11}));
  }

  @Test
  void keepsALevelLegAfterAClimbFromTurningBack() {
    assertArrayEquals(
        new long[] {70, 71, 71, 71, 71, 71, 71, 71, 71, 72, 73, 73, 73},
        humped(new int[] {0, 6, 12}, new long[] {70, 73, 73}, new int[] {0, 8}));
  }

  @Test
  void letsALevelLegBetweenAClimbAndAFallGoEitherWay() {
    assertArrayEquals(
        new long[] {70, 71, 72, 72, 73, 73, 73, 73, 72, 71, 71, 71, 70},
        humped(new int[] {0, 4, 8, 12}, new long[] {70, 73, 73, 70}, new int[] {9, 12}));
  }

  @Test
  void letsALevelLegTurnBackWhereNoHeightsKeepItFromThat() {
    assertArrayEquals(
        new long[] {70, 71, 72, 72, 72, 73, 73, 73, 73, 72, 71, 72, 73},
        humped(
            new int[] {0, 6, 12}, new long[] {70, 73, 73}, new int[] {7, 12}, new int[] {0, 10}));
  }

  @Test
  void keepsARunThatClimbsFromFallingBackOnTheWay() {
    var walk = IntStream.range(0, 13).mapToObj(x -> at(x, 0)).toList();
    var columns = new ArrayList<Position>(walk);
    var stations = new ArrayList<>(IntStream.range(0, walk.size()).boxed().toList());
    columns.add(at(0, 10));
    columns.add(at(1, 10));
    stations.add(2);
    stations.add(8);
    var deck =
        new SteppedHeights.Deck(
            columns, stations.stream().mapToInt(Integer::intValue).toArray(), 9);

    int[] ends = {0, 12};
    long[] heights =
        SteppedHeights.place(walk, corners(walk, ends, 70, 76), ends, List.of(deck), 1);

    for (int station = 1; station < heights.length; station++) {
      long rise = heights[station] - heights[station - 1];
      assertEquals(true, rise == 0 || rise == 1, "station " + station + " rises " + rise);
    }
    assertEquals(1, heights[8] - heights[2]);
  }

  @Test
  void keepsStationsSideBySideToTheStepWhereADeckGivesSomeNoColumn() {
    var walk = IntStream.range(0, 13).mapToObj(x -> at(x, 0)).toList();

    int[] ends = {0, 12};
    long[] heights =
        SteppedHeights.place(
            walk, corners(walk, ends, 70, 76), ends, List.of(deck(4, new int[] {2, 9})), 1);

    for (int station = 1; station < heights.length; station++) {
      long rise = heights[station] - heights[station - 1];
      assertEquals(true, rise == 0 || rise == 1, "station " + station + " rises " + rise);
    }
    assertEquals(1, heights[9] - heights[2]);
  }

  @Test
  void givesAColumnItsNearestStationAndTheEarlierOfTwoAsNear() {
    var walk = List.of(at(0, 0), at(1, 0), at(1, 1), at(1, 2), at(0, 2));

    int[] stations = SteppedHeights.stationsOf(walk, List.of(at(0, 1), at(2, 2), at(0, 3)));

    assertArrayEquals(new int[] {0, 3, 4}, stations);
  }

  @Test
  void givesARoundedCornerTheNearestStationOfThoseAskedAbout() {
    var walk = List.of(at(0, 0), at(1, 0), at(1, 1), at(2, 1));
    var corners = List.of(at(0, 0), at(2, 0), at(2, 1));
    var radii = List.of(0L, 1L, 0L);

    assertEquals(1, SteppedHeights.cornerStation(walk, corners, radii, 1, 0));
    assertEquals(3, SteppedHeights.cornerStation(walk, corners, radii, 1, 2));
  }

  /// The arc at the first corner passes 8 blocks from it, and the last leg of the line 6.
  @Test
  void givesARoundedCornerAStationOfItsOwnArcThoughALaterPassComesNearer() {
    var corners = List.of(at(0, 0), at(40, 0), at(40, 40), at(70, 40), at(70, -6), at(30, -6));
    var radii = List.of(0L, 20L, 10L, 5L, 5L, 0L);
    var walk =
        new Path(corners, radii, Path.Laying.WALKED).cells(0).stream().map(Path.Cell::at).toList();

    int station = SteppedHeights.cornerStation(walk, corners, radii, 1, 0);

    Position nearest = walk.get(station);
    assertTrue(nearest.x() < 40 && nearest.z() > 0, "station " + station + " at " + nearest);
  }

  @Test
  void takesTheColumnsAndTheWidthOfABandForADeckOfNearestStations() {
    var band =
        new Path(List.of(at(0, 0), at(6, 0)), List.of(0L, 0L), Path.Laying.WALKED).band(-1, 1);

    var decks = List.of(SteppedHeights.Deck.nearest(WALK, band));
    long[] heights = SteppedHeights.place(WALK, corners(WALK, ENDS, 70, 73), ENDS, decks, 1);

    assertArrayEquals(new long[] {70, 71, 71, 72, 72, 73, 73}, heights);
  }
}
