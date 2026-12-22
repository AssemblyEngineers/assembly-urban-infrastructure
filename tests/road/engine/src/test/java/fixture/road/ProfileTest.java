package fixture.road;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

/// The heights of a run, worked out by hand.
final class ProfileTest {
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
  void halvesGoUpBelowZero() {
    assertEquals(-2, Profile.height(-3, -2, 3, 6));
    assertEquals(-3, Profile.height(-2, -3, 4, 6));
    assertEquals(-2, Profile.height(-2, -3, 3, 6));
  }
}
