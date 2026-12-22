package fixture.road;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.LongStream;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The heights of a run, worked out by hand, and the members a deck can be laid from.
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
  void halvesGoUpBelowZero() {
    assertEquals(-2, Profile.height(-3, -2, 3, 6));
    assertEquals(-3, Profile.height(-2, -3, 4, 6));
    assertEquals(-2, Profile.height(-2, -3, 3, 6));
  }
}
