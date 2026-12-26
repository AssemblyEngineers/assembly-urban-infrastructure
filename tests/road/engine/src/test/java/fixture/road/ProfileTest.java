package fixture.road;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The corners' stations and the heights of a run, worked out by hand, and the members a deck can
/// be laid from.
final class ProfileTest {
  private static Position at(long x, long z) {
    return new Position(x, 70, z);
  }

  @Test
  void aRisingRunRoundsItsHalvesUp() {
    long[] heights =
        LongStream.rangeClosed(0, 12).map(s -> Profile.height(70, 72, s, 12)).toArray();

    // Stations 3 and 9 are half a block and a block and a half up.
    assertArrayEquals(new long[] {70, 70, 70, 71, 71, 71, 71, 71, 71, 72, 72, 72, 72}, heights);
  }

  @Test
  void aFallingRunRoundsItsHalvesUpToo() {
    long[] heights =
        LongStream.rangeClosed(0, 12).map(s -> Profile.height(70, 68, s, 12)).toArray();

    // Stations 3 and 9 are half a block and a block and a half down.
    assertArrayEquals(new long[] {70, 70, 70, 70, 69, 69, 69, 69, 69, 69, 68, 68, 68}, heights);
  }

  @Test
  void takesMembersUpToItsLimits() {
    var line = List.of(at(0, 0), at(65_535, 0), at(65_535, 1));

    assertTrue(Profile.takes(line, true, List.of(0L), 3));
    assertTrue(Profile.takes(line, true, List.of(33_554_432L), 65));
    assertTrue(Profile.takes(line, false, List.of(), 3));
  }

  @Test
  void takesNoMembersPastItsLimits() {
    var line = List.of(at(0, 0), at(8, 0), at(8, 8));
    var sharp = List.of(0L);

    for (long width : List.of(-3L, 0L, 1L, 4L, 67L, 1_000_000_000_001L)) {
      assertFalse(Profile.takes(line, true, sharp, width), () -> "width " + width);
    }
    for (List<Long> radii : List.of(List.<Long>of(), List.of(0L, 0L))) {
      assertFalse(Profile.takes(line, true, radii, 3), () -> "radii " + radii);
    }
    assertFalse(Profile.takes(line, true, List.of(-1L), 3));
    assertFalse(Profile.takes(line, true, List.of(33_554_433L), 3));

    assertFalse(Profile.takes(List.of(), false, List.of(), 3));
    assertFalse(Profile.takes(List.of(at(0, 0)), false, List.of(), 3));
    assertFalse(Profile.takes(List.of(at(0, 0), at(0, 0)), false, List.of(), 3));
    assertFalse(Profile.takes(List.of(at(0, 0), at(65_537, 0)), false, List.of(), 3));
    assertFalse(Profile.takes(List.of(at(0, 0), at(65_536, 1)), false, List.of(), 3));
    var high = new Position(8, 33_554_433, 0);
    assertFalse(Profile.takes(List.of(at(0, 0), high), false, List.of(), 3));
  }

  @Test
  void findsACornerThatAnEarlierLegCrossesAtItsOwnStation() {
    var square = List.of(at(6, 2), at(6, 10), at(2, 10), at(2, 6), at(6, 6), at(31, 6));
    var crossing = List.of(at(0, 30), at(40, 30), at(40, 50), at(25, 50), at(25, 30), at(25, -40));

    assertArrayEquals(
        new int[] {0, -1, -1, -1, 20, 45}, stations(square, List.of(0L, 1L, 1L, 1L, 0L, 0L)));
    assertArrayEquals(
        new int[] {0, -1, -1, -1, 95, 165}, stations(crossing, List.of(0L, 5L, 5L, 5L, 0L, 0L)));
  }

  @Test
  void marksTheCornerWhereALineFoldsBack() {
    var dropped = List.of(at(0, 0), at(0, 4), at(1, 2));
    var before = List.of(at(4, 5), at(1, 1), at(2, 2), at(2, 3), at(1, 0));
    var backwards = List.of(at(0, 5), at(1, 0), at(1, 1), at(0, 0));
    // The whole walk is shorter than the one up to corner 2.
    var shorter = List.of(at(0, 0), at(5, 2), at(4, 2));

    assertEquals(1, Profile.folded(stations(dropped, List.of(0L, 0L, 0L))));
    assertEquals(1, Profile.folded(stations(before, List.of(0L, 0L, 2L, 0L, 0L))));
    assertEquals(2, Profile.folded(stations(backwards, List.of(0L, 0L, 0L, 0L))));
    assertEquals(1, Profile.folded(stations(shorter, List.of(0L, 0L, 0L))));
  }

  @Test
  void takesAsManyCornersAsARoadMayHave() {
    var most = IntStream.range(0, 1024).mapToObj(x -> at(x, 0)).toList();
    var more = IntStream.range(0, 1025).mapToObj(x -> at(x, 0)).toList();

    assertTrue(Profile.takes(most, false, List.of(), 3));
    assertFalse(Profile.takes(more, false, List.of(), 3));
  }

  @Test
  void givesARoundedCornerTheStationNearestToIt() {
    var corners = List.of(at(0, 0), at(10, 0), at(10, 10));
    var radii = List.of(0L, 4L, 0L);
    var walk = new Path(corners, radii, Path.Laying.WALKED).cells(0);
    var cells = walk.stream().map(Path.Cell::at).toList();

    int[] knots =
        Profile.knots(Profile.cornerStations(corners, radii, walk), corners, radii, cells);

    Position corner = cells.get(knots[1]);
    long nearest =
        cells.stream()
            .mapToLong(cell -> square(cell.x() - 10) + square(cell.z()))
            .min()
            .orElseThrow();
    assertEquals(nearest, square(corner.x() - 10) + square(corner.z()));
    assertArrayEquals(new int[] {0, knots[1], walk.size() - 1}, knots);
  }

  @Test
  void placesTheStepsOfARoadThatEndsAtTheHeightItStartsFrom() {
    var corners = List.of(new Position(0, 64, 30), new Position(0, 76, 0), new Position(60, 64, 0));
    var radii = List.of(0L, 0L, 0L);
    var path = new Path(Profile.level(corners, 64), radii, Path.Laying.WALKED);
    var walk = path.cells(0);
    var cells = walk.stream().map(Path.Cell::at).toList();
    int[] knots =
        Profile.knots(Profile.cornerStations(corners, radii, walk), corners, radii, cells);

    long[] heights = Profile.stepped(corners, knots, cells, path.band(-7, 7));

    long[] drawn = Profile.heights(corners, knots, cells.size());
    assertFalse(Arrays.equals(drawn, heights), Arrays.toString(heights));
  }

  /// The first leg passes 6 blocks from the last corner, nearer than the arc of that corner does.
  @Test
  void looksForARoundedCornerAfterTheStationOfTheCornerBeforeIt() {
    var corners = List.of(at(30, -6), at(70, -6), at(70, 40), at(40, 40), at(40, 0), at(0, 0));
    var radii = List.of(0L, 5L, 5L, 10L, 20L, 0L);
    var walk = new Path(corners, radii, Path.Laying.WALKED).cells(0);
    var cells = walk.stream().map(Path.Cell::at).toList();

    int[] knots =
        Profile.knots(Profile.cornerStations(corners, radii, walk), corners, radii, cells);

    for (int i = 1; i < knots.length; i++) {
      assertTrue(knots[i] > knots[i - 1], Arrays.toString(knots));
    }
  }

  @Test
  void laysCellByCellOnlyARoadThatClimbsBesideACornerItRounds() {
    var level = List.of(at(0, 0), at(10, 0), at(10, 10));
    var after = List.of(at(0, 0), at(10, 0), new Position(10, 71, 10));
    var before = List.of(new Position(0, 69, 0), at(10, 0), at(10, 10));
    var straight = List.of(at(0, 0), at(10, 0), new Position(20, 71, 0));
    var round = List.of(0L, 4L, 0L);

    assertFalse(Profile.climbsRound(level, round));
    assertTrue(Profile.climbsRound(after, round));
    assertTrue(Profile.climbsRound(before, round));
    assertFalse(Profile.climbsRound(straight, round));
    assertFalse(Profile.climbsRound(after, List.of(0L, 0L, 0L)));
  }

  private static long square(long length) {
    return length * length;
  }

  private static int[] stations(List<Position> corners, List<Long> radii) {
    var walk = new Path(corners, radii, Path.Laying.WALKED).cells(0);
    return Profile.cornerStations(corners, radii, walk);
  }

  @Test
  void halvesGoUpBelowZero() {
    assertEquals(-2, Profile.height(-3, -2, 3, 6));
    assertEquals(-3, Profile.height(-2, -3, 4, 6));
    assertEquals(-2, Profile.height(-2, -3, 3, 6));
  }
}
