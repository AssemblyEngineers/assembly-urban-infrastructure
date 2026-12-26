package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

class FitTest {
  private static List<Bracing.Places> fit(Integer... seen) {
    return Fit.of(new TreeSet<>(List.of(seen)), new int[] {0, 40}, 0, 40, (from, to) -> false);
  }

  @Test
  void aSpacingCanLeaveOutItsEndPlaces() {
    var spaced = (Bracing.Places.Spaced) fit(8, 16, 24, 32).getFirst();

    assertEquals(8, spaced.every());
    assertEquals(1, spaced.start());
  }

  @Test
  void placesThatNoSpacingLaysAreEachAFraction() {
    var places = fit(3, 7, 30);

    assertEquals(3, places.size());
    assertEquals(new Fraction(3, 40), ((Bracing.Places.Once) places.getFirst()).at());
  }
}
