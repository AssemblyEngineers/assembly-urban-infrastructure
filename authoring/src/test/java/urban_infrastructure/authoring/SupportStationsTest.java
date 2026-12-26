package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import urban_infrastructure.words.SupportStations;

/// The way from a support's middle station back to its first one, which Studio takes to say where a
/// support on its cap stands, held to the solver's own places.
final class SupportStationsTest {
  @Test
  void givesAFirstStationThatHasTheMiddle() {
    for (int length = 1; length <= 80; length++) {
      for (int thick = 1; thick <= Math.min(12, length + 1); thick++) {
        for (int from = 0; from + thick <= length + 1; from++) {
          int middle = SupportStations.middle(from, thick, length);

          int first = SupportStations.first(middle, thick, length);

          assertEquals(
              middle,
              SupportStations.middle(first, thick, length),
              "length " + length + ", thick " + thick + ", from " + from);
        }
      }
    }
  }

  @Test
  void takesTheFirstStationThatTheSolverTakesAtTheMiddle() {
    for (int length = 1; length <= 80; length++) {
      for (int thick = 1; thick <= Math.min(12, length + 1); thick++) {
        int solvers = (int) Places.block(Ratio.of(length, 2), length, thick);
        int middle = Places.middle(solvers, thick, length);

        assertEquals(
            solvers,
            SupportStations.first(middle, thick, length),
            "length " + length + ", thick " + thick);
      }
    }
  }
}
