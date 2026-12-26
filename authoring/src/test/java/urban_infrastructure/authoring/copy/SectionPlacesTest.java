package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.BitSet;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import urban_infrastructure.authoring.Places;

class SectionPlacesTest {
  @Test
  void legsAtNoEvenSpacingAreDrawnAtTheirOwnStations() {
    var places = SectionPlaces.of(40, List.of(leg(6, 7), leg(14, 15), leg(34, 35)));

    assertEquals(List.of(6, 7, 14, 15, 34, 35), drawn(40, places));
  }

  @Test
  void aLegOfOneStationIsDrawnThereAlone() {
    for (int station : new int[] {0, 7, 20, 40}) {
      var places = SectionPlaces.of(40, List.of(leg(station, station)));

      assertEquals(List.of(station), drawn(40, places), "station " + station);
    }
  }

  @Test
  void evenlySpacedLegsTakeOneRecord() {
    var places = SectionPlaces.of(40, List.of(leg(10, 10), leg(20, 20), leg(30, 30)));

    assertEquals(1, places.size());
    assertEquals(List.of(10, 20, 30), drawn(40, places));
  }

  /// The stations that records draw at, as a bridge lays them: the places of the spacing over the
  /// whole line, within the guide's stretch.
  private static List<Integer> drawn(int length, List<SectionPlaces> records) {
    var drawn = new BitSet();
    for (SectionPlaces record : records) {
      var own = new BitSet();
      if (record.every() == 0) {
        own.set(0, length + 1);
      } else {
        for (long place : Places.even(length, record.every(), record.thick())) {
          own.set((int) place, (int) place + record.thick());
        }
      }
      IntStream.rangeClosed(record.from(), record.to()).filter(own::get).forEach(drawn::set);
    }
    return drawn.stream().boxed().toList();
  }

  private static Leg leg(int first, int last) {
    return new Leg(0, 1, first, last, -1, Scenes.STONE, null, null, null, true);
  }
}
