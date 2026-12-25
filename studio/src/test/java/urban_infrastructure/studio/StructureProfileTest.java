package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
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

  /// A deck with no heights at stations 4 to 6, and a support left out at station 5.
  private static ShownStructure gapped() {
    var heights = new ArrayList<OptionalInt>(Collections.nCopies(11, OptionalInt.of(64)));
    for (int station = 4; station <= 6; station++) {
      heights.set(station, OptionalInt.empty());
    }
    var drawing =
        new Drawing(
            0,
            Collections.nCopies(11, new Drawing.Column(0, 0)),
            Map.of(
                "deck_top",
                heights,
                "soffit",
                heights,
                "ground",
                Collections.nCopies(11, OptionalInt.of(40))),
            List.of(new Drawing.Mark(5, 5, 5, 0, 0, 2, "keep", 0, 0)),
            List.of(),
            List.of());
    return new ShownStructure("arch", drawing, false, ClearHeights.UNWRITTEN);
  }

  @Test
  void breaksTheDeckAtAGapAndKeepsTheGroundUnderIt() {
    var profile = new StructureProfile();

    profile.show(gapped());

    assertEquals(
        List.of("Deck 0.0 4.0", "Deck 7.0 11.0", "Ground 0.0 11.0"),
        profile.lines().stream()
            .map(line ->
                line.label()
                    + " "
                    + line.points().getFirst().distance()
                    + " "
                    + line.points().getLast().distance())
            .toList());
    assertEquals(2, profile.bands().size());
  }

  /// The deck beside the gap gives the height that the support would have reached.
  @Test
  void drawsASupportLeftOutInAGapUpToTheDeckBesideIt() {
    var profile = new StructureProfile();

    profile.show(gapped());

    var marker = profile.markers().getFirst();
    assertEquals(41, marker.low());
    assertEquals(64, marker.high());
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
