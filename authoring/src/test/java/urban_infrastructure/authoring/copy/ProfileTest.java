package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import org.junit.jupiter.api.Test;

class ProfileTest {
  @Test
  void aLevelMemberHasOneHeight() {
    assertEquals(List.of(), Profile.of(new int[] {3, 3, 3}, 3, 2).fields());
    assertEquals(List.of("up = -2"), Profile.of(new int[] {1, 1, 1}, 3, 2).fields());
  }

  @Test
  void aClimbingMemberKeepsItsLowerEndAndRaisesTheOther() {
    var fields = Profile.of(new int[] {0, 1, 2, 3, 4}, 0, 4).fields();

    assertEquals(List.of("up_end = 0", "share_end = 1"), fields);
  }

  @Test
  void anArchRisesByAShareOfTheLength() {
    var heights = new int[17];
    for (int i = 0; i < heights.length; i++) {
      heights[i] = (int) Math.round(8.0 * 4 * i * (16 - i) / 256);
    }

    assertEquals(List.of("share_middle = 1/2"), Profile.of(heights, 0, 16).fields());
  }

  @Test
  void aDippingCableHangsItsEndsAShareOverItsMiddle() {
    var heights = new int[17];
    for (int i = 0; i < heights.length; i++) {
      heights[i] = (int) Math.round(8 - 4.0 * 4 * i * (16 - i) / 256);
    }

    assertEquals(
        List.of("up = 4", "up_middle = 4", "up_end = 4", "share = 1/4", "share_end = 1/4"),
        Profile.of(heights, 0, 16).fields());
  }

  @Test
  void heightsThatNoCurveHoldsArePoints() {
    var profile = Profile.of(new int[] {0, 0, 0, 0, 6, 0, 0, 0, 0}, 0, 8);

    assertEquals(List.of(), profile.fields());
    assertFalse(profile.points().isEmpty());
  }
}
