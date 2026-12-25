package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import org.assemblyengine.studio.api.ProfileSource;
import org.junit.jupiter.api.Test;

/// The profile of structures that the solved file of the other tests does not cover.
final class StructureProfileTest {
  /// A structure from station 10 to station 30, as one that begins past its line's start.
  private static ShownStructure from10(List<Drawing.Band> bands) {
    var drawing =
        new Drawing(
            10,
            Collections.nCopies(21, new Drawing.Column(0, 0)),
            Map.of(),
            List.of(),
            bands,
            List.of());
    return new ShownStructure("arch", drawing, false, ClearHeights.UNWRITTEN);
  }

  @Test
  void countsTheMarkedStationFromTheStructuresFirst() {
    var profile = new StructureProfile();
    profile.show(from10(List.of()));

    profile.select(12);

    assertEquals(OptionalDouble.of(2.5), profile.selectedAt());
  }

  /// Two passes of one road can begin at the same station, one on each side of the bridge.
  @Test
  void givesTheMarkersOfTwoBandsThatBeginTogetherTheirOwnIds() {
    var profile = new StructureProfile();

    profile.show(
        from10(
            List.of(
                new Drawing.Band("road", "lane", 12, 14, 56, 4, 7),
                new Drawing.Band("road", "lane", 12, 18, 50, 4, 13))));

    assertEquals(
        List.of("clear:road:lane:12", "clear:road:lane:12:2"),
        profile.markers().stream().map(ProfileSource.Marker::id).toList());
  }
}
