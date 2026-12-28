package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import org.assemblyengine.studio.api.ProfileSource;
import org.assemblyengine.studio.api.Viewport;
import org.junit.jupiter.api.Test;

/// The rules of the cover and of the markers, on drawings written by hand for the cases that the
/// solved files of [BoreDrawingTest] do not have.
final class BoreLayersTest {
  /// A tunnel along x with its roof at 70 that needs ground at 74, and no ground at station 2.
  private static ShownStructure tunnel(List<Drawing.Line> lines, int... ground) {
    var stations = new ArrayList<Drawing.Column>();
    var cover = new ArrayList<OptionalInt>();
    for (int station = 0; station < ground.length; station++) {
      stations.add(new Drawing.Column(station, 0));
      cover.add(ground[station] == 0 ? OptionalInt.empty() : OptionalInt.of(ground[station]));
    }
    var drawing =
        new Drawing(
            0,
            stations,
            Map.of(
                "cover",
                cover,
                "cover_needed",
                Collections.nCopies(ground.length, OptionalInt.of(74)),
                "roof",
                Collections.nCopies(ground.length, OptionalInt.of(70))),
            List.of(),
            List.of(),
            lines);
    return new ShownStructure("arch", drawing, false, ClearHeights.UNWRITTEN);
  }

  private static Viewport.Overlay coverOf(ShownStructure shown) {
    return StructureLayers.ALL.stream()
        .filter(layer -> layer.id().equals("cover"))
        .findFirst()
        .orElseThrow()
        .draw()
        .apply(shown, (_, _) -> {});
  }

  private static List<Viewport.Primitive> parts(Viewport.Overlay overlay) {
    return overlay.primitives().stream()
        .flatMap(primitive ->
            primitive instanceof Viewport.Pickable item
                ? item.parts().stream()
                : List.of(primitive).stream())
        .toList();
  }

  /// The ends of each line of one style, along x and in height.
  private static List<String> lines(Viewport.Overlay overlay, Viewport.LineStyle style) {
    return parts(overlay).stream()
        .filter(Viewport.Line.class::isInstance)
        .map(Viewport.Line.class::cast)
        .filter(line -> line.style() == style)
        .map(line ->
            line.from().x() + " " + line.from().y() + " to " + line.to().x() + " " + line.to().y())
        .toList();
  }

  private static List<String> texts(Viewport.Overlay overlay) {
    return parts(overlay).stream()
        .filter(Viewport.Label.class::isInstance)
        .map(part -> ((Viewport.Label) part).text())
        .toList();
  }

  @Test
  void dashesTheCoverFromTheStationBeforeAThinStretchAndPostsOnlyWhatCoverThereIs() {
    // Station 4 has one block over the roof and station 6 has none.
    Viewport.Overlay drawn = coverOf(tunnel(List.of(), 80, 80, 0, 80, 71, 80, 70));

    assertEquals(List.of("0.5 81.0 to 1.5 81.0"), lines(drawn, Viewport.LineStyle.SOLID));
    assertEquals(
        List.of(
            "3.5 81.0 to 4.5 72.0",
            "4.5 72.0 to 5.5 81.0",
            "4.5 71.0 to 4.5 72.0",
            "5.5 81.0 to 6.5 71.0"),
        lines(drawn, Viewport.LineStyle.DASHED));
    assertEquals(List.of("Thin cover: 1 block", "Thin cover: 0 blocks"), texts(drawn));
  }

  @Test
  void takesTheEarlierOfTwoStationsThatAreAsNear() {
    Drawing drawing =
        new Drawing(
            0,
            List.of(new Drawing.Column(0, 0), new Drawing.Column(2, 0)),
            Map.of(),
            List.of(),
            List.of(),
            List.of());

    assertEquals(0, drawing.nearestStation(new Drawing.Position(1, 64, 0)));
  }

  @Test
  void givesTwoMarkersOfOneKindAtOneStationTheirOwnIds() {
    var rib =
        new Drawing.Line(
            "rib", List.of(new Drawing.Position(3, 65, 0), new Drawing.Position(3, 69, 0)));
    var profile = new StructureProfile();

    profile.show(tunnel(List.of(rib, rib), 80, 80, 80, 80));

    assertEquals(
        List.of("rib:3", "rib:3:2"),
        profile.markers().stream().map(ProfileSource.Marker::id).toList());
  }
}
