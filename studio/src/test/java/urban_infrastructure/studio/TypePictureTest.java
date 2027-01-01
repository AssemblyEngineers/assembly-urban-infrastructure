package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.assemblyengine.studio.api.Contributions.Picture;
import org.assemblyengine.studio.api.Contributions.Picture.Point;
import org.junit.jupiter.api.Test;

/// The picture of a bridge type, drawn from its own members: the built-in types, the types of the
/// fixture site, and small ones whose lines can be counted.
final class TypePictureTest {
  private static List<DesignText.Element> bridgeTypes(String file) throws IOException {
    return DesignText.elements(Files.readString(Path.of(file))).stream()
        .filter(element -> element.kind().equals("bridge_type"))
        .toList();
  }

  private static Optional<Picture> picture(String members) {
    return TypePicture.of(
        DesignText.elements("bridge_type t { " + members + " }").getFirst().fields());
  }

  /// The strokes that are lines and not filled blocks, without the ground line.
  private static List<List<Point>> lines(Picture picture) {
    return picture.strokes().stream()
        .skip(1)
        .filter(stroke -> !stroke.filled())
        .map(Picture.Stroke::points)
        .toList();
  }

  @Test
  void drawsEveryBuiltInTypeAndEveryBridgeTypeOfTheFixtureSite() throws IOException {
    var built = bridgeTypes("library/bridges.ae");
    var written = new ArrayList<>(bridgeTypes("fixture/bay/types.ae"));
    for (String design : List.of("covered", "buttress", "fan", "floating", "broken")) {
      written.addAll(bridgeTypes("fixture/unplanned/" + design + ".ae"));
    }

    assertEquals(7, built.size());
    assertEquals(
        List.of(
            "covered_bridge",
            "cable_stayed_fan",
            "covered_rafters",
            "buttressed_walk",
            "stayed_fan",
            "floating_bowstring",
            "ruined_arches"),
        written.stream().map(DesignText.Element::name).toList());
    for (var type : built) {
      assertTrue(TypePicture.of(type.fields()).isPresent(), type.name());
    }
    for (var type : written) {
      assertTrue(TypePicture.of(type.fields()).isPresent(), type.name());
    }
  }

  @Test
  void standsASupportAtEachPlaceThatTheTypeWantsOne() {
    Picture picture = picture("supports = [{ part = pier every = 32 }]").orElseThrow();

    // Two abutments, the piers at 32 and 64, and the deck.
    assertEquals(5, picture.strokes().stream().filter(Picture.Stroke::filled).count());
    assertEquals(96, picture.width());
  }

  /// The filled blocks of a support with a head of two steps, each as its left, right, bottom and
  /// top with the deck's surface at the height 0. The deck is left out.
  private static List<List<Double>> headed(String cap) {
    Picture picture =
        picture(
                "abutments = none supports = [{ name = leg part = pier at = 1/2 long = 2 "
                    + cap
                    + " }] heads = [{ support = leg part = flare deep = 2 out = 3 },"
                    + " { support = leg part = neck along = 1 }]")
            .orElseThrow();
    var filled = picture.strokes().stream().filter(Picture.Stroke::filled).toList();
    // The deck is one block thick and the last of them, so its top is the height of its surface.
    double surface = filled.getLast().points().stream().mapToDouble(Point::y).max().orElseThrow();
    return filled.subList(0, filled.size() - 1).stream()
        .map(stroke -> {
          var x = stroke.points().stream().mapToDouble(Point::x).summaryStatistics();
          var y = stroke.points().stream().mapToDouble(Point::y).summaryStatistics();
          return List.of(x.getMin(), x.getMax(), y.getMin() - surface, y.getMax() - surface);
        })
        .toList();
  }

  @Test
  void drawsTheStepsOfASupportsHeadFromTheTopDown() {
    var drawn = headed("");

    assertEquals(3, drawn.size());
    assertEquals(List.of(47.0, 49.0, -24.0, -1.0), drawn.get(0));
    assertEquals(List.of(44.0, 52.0, -3.0, -1.0), drawn.get(1));
    assertEquals(List.of(46.0, 50.0, -4.0, -3.0), drawn.get(2));
  }

  @Test
  void drawsTheStepsOfASupportsHeadUnderItsCap() {
    var drawn = headed("cap = beam cap_deep = 2");

    assertEquals(List.of(44.0, 52.0, -5.0, -3.0), drawn.get(1));
    assertEquals(List.of(46.0, 50.0, -6.0, -5.0), drawn.get(2));
  }

  /// The left edge of each support of a picture, the abutments and the deck aside.
  private static List<Double> supportEdges(String support) {
    var filled =
        picture("abutments = none supports = [{ part = pier " + support + " }]")
            .orElseThrow()
            .strokes()
            .stream()
            .filter(Picture.Stroke::filled)
            .map(stroke -> stroke.points().getFirst().x())
            .toList();
    return filled.subList(0, filled.size() - 1);
  }

  @Test
  void standsSupportsWithAStartExactlyEveryApartFromIt() {
    assertEquals(
        List.of(4.0, 34.0, 64.0, 94.0), supportEdges("every = 30 spacing = fixed start = 5"));
    // Only where the whole of one is on the picture, which is 96 long.
    assertEquals(
        List.of(27.0, 57.0, 87.0), supportEdges("every = 30 spacing = fixed long = 4 start = 29"));
    assertEquals(List.of(28.5, 58.5, 88.5), supportEdges("every = 30 spacing = fixed long = 3"));
    // The fourth would cover 95 to 98, though its place is on the picture.
    assertEquals(
        List.of(4.0, 34.0, 64.0), supportEdges("every = 30 spacing = fixed long = 4 start = 6"));
    // Nothing of it is on the picture, which leaves nothing to draw without abutments.
    assertEquals(
        Optional.empty(),
        picture(
            "abutments = none supports = [{ part = pier every = 30 spacing = fixed start = 200 }]"));
  }

  @Test
  void drawsASupportFromStationZeroAndNoneThatReachesPastTheLastOne() {
    // 2 long where the type leaves long out, so the one at 96 would reach past the picture. The
    // one at 0 is drawn moved in.
    assertEquals(List.of(0.0, 47.0), supportEdges("every = 48 spacing = fixed"));
  }

  @Test
  void standsAnAbutmentOnlyWhereTheTypeHasOne() {
    // The left edge of each filled block: the abutments, then the deck.
    Function<String, List<Double>> edges =
        ends ->
            picture("guides = [{ name = rib part = rib }] abutments = " + ends)
                .orElseThrow()
                .strokes()
                .stream()
                .filter(Picture.Stroke::filled)
                .map(stroke -> stroke.points().getFirst().x())
                .toList();

    assertEquals(List.of(0.0, 93.0, 0.0), edges.apply("both"));
    assertEquals(List.of(0.0, 0.0), edges.apply("start"));
    assertEquals(List.of(93.0, 0.0), edges.apply("end"));
    assertEquals(List.of(0.0), edges.apply("none"));
  }

  @Test
  void drawsTheDeckThickerByItsUndersideAndWhatStandsAtTheSoffitUnderIt() {
    String type = "guides = [{ name = rib base = soffit up = -4 part = rib }] ";

    // How thick the deck is, and how far under the deck's surface the abutments and the rib are.
    Function<String, List<Double>> heights =
        underside -> {
          Picture picture = picture(type + underside).orElseThrow();
          var filled = picture.strokes().stream().filter(Picture.Stroke::filled).toList();
          double surface =
              filled.getLast().points().stream().mapToDouble(Point::y).max().orElseThrow();
          double under =
              filled.getLast().points().stream().mapToDouble(Point::y).min().orElseThrow();
          double abutment =
              filled.getFirst().points().stream().mapToDouble(Point::y).max().orElseThrow();
          return List.of(
              surface - under,
              surface - abutment,
              surface - lines(picture).getFirst().getFirst().y());
        };

    assertEquals(List.of(1.0, 1.0, 5.0), heights.apply(""));
    assertEquals(List.of(2.0, 2.0, 6.0), heights.apply("underside = beam"));
    assertEquals(List.of(4.0, 4.0, 8.0), heights.apply("underside = beam underside_deep = 3"));
  }

  @Test
  void liftsAGuideByItsShareOfTheLengthInTheMiddle() {
    Picture picture =
        picture("guides = [{ name = rib up = -10 up_middle = 2 share_middle = 1/8 part = rib }]")
            .orElseThrow();

    var rib = lines(picture).getFirst();
    double start = rib.getFirst().y();
    double middle = rib.get(rib.size() / 2).y();
    // From -10 to 2 and an eighth of 96 over that.
    assertEquals(24, middle - start, 1e-9);
    assertEquals(start, rib.getLast().y(), 1e-9);
  }

  @Test
  void hangsABraceAtEachPlaceAboveOrBelow() {
    String guides =
        "guides = [{ name = rib up = -10 up_middle = 10 part = rib }, { name = edge }] ";

    Picture every = picture(guides + "braces = [{ from = rib to = edge every = 8 }]").orElseThrow();
    Picture above =
        picture(guides + "braces = [{ from = rib to = edge every = 8 where = above }]")
            .orElseThrow();

    // The rib and a brace at each of 13 places.
    assertEquals(14, lines(every).size());
    assertTrue(lines(above).size() < lines(every).size());
    assertTrue(lines(above).stream().skip(1).allMatch(line -> line.get(0).y() > line.get(1).y()));
  }

  @Test
  void leansARepeatedBraceByItsStepOfABay() {
    Picture picture =
        picture(
                "guides = [{ name = top up = 10 }, { name = bottom up = -10 }]"
                    + " braces = [{ from = bottom to = top every = 24 step = 1/2 }]")
            .orElseThrow();

    assertEquals(
        List.of(12.0, 12.0, 12.0, 12.0),
        lines(picture).stream().map(line -> line.get(1).x() - line.get(0).x()).toList());
  }

  @Test
  void cutsOffAtItsEdgeALegThatHangsFurtherThanThePictureReaches() {
    Picture picture =
        picture("supports = [{ part = leg every = 32 bearing = none down = 60 }]").orElseThrow();

    for (var stroke : picture.strokes()) {
      for (Point point : stroke.points()) {
        assertTrue(point.y() >= 0 && point.y() <= picture.height(), point.toString());
      }
    }
  }

  @Test
  void drawsTwoSupportsOfAKindThatStandsFurtherApartThanThePictureIsLong() {
    for (int every : new int[] {65, 384}) {
      Picture picture = picture("supports = [{ part = pier every = " + every + " }]").orElseThrow();

      // Two abutments, the two piers and the deck.
      assertEquals(5, picture.strokes().stream().filter(Picture.Stroke::filled).count());
    }
  }

  /// The line of a guide through points at 0, 1/4, 1/2, 3/4 and 1, as `docs/types.md` draws it.
  private static List<Point> pointed(String join) {
    Picture picture =
        picture(
                "guides = [{ name = rib up = -2 part = rib join = "
                    + join
                    + " }] points = [{ guide = rib at = 0 }, { guide = rib at = 1/4 up = 8 },"
                    + " { guide = rib at = 1/2 up = 8 }, { guide = rib at = 3/4 up = 2 },"
                    + " { guide = rib at = 1 up = 6 }]")
            .orElseThrow();
    return lines(picture).getFirst();
  }

  /// The height over the first point of a line, at the last place that it has at a station.
  private static double rise(List<Point> line, double station) {
    double height = line.stream().filter(point -> point.x() == station).toList().getLast().y();
    return height - line.getFirst().y();
  }

  @Test
  void drawsAGuideThroughItsPointsAsItsJoinSays() {
    // Halfway from the first point to the second, and at the second.
    assertEquals(4, rise(pointed("straight"), 12), 1e-9);
    assertEquals(8, rise(pointed("straight"), 24), 1e-9);
    assertEquals(0, rise(pointed("steps"), 12), 1e-9);
    assertEquals(8, rise(pointed("steps"), 24), 1e-9);
    // Its slope at the second point is that from the first to the third, 8 over half the length,
    // and at the first that of the first piece.
    assertEquals(4.5, rise(pointed("smooth"), 12), 1e-9);
    assertEquals(8, rise(pointed("smooth"), 24), 1e-9);
    // A step stands upright.
    assertEquals(
        List.of(0.0, 8.0),
        pointed("steps").stream()
            .filter(point -> point.x() == 24)
            .map(point -> point.y() - pointed("steps").getFirst().y())
            .toList());
  }

  @Test
  void holdsAGuideLevelBeforeItsFirstPointAndAfterItsLast() {
    Picture picture =
        picture(
                "guides = [{ name = rib part = rib }] points = [{ guide = rib at = 1/4 up = 4 },"
                    + " { guide = rib at = 3/4 up = 10 }]")
            .orElseThrow();

    var line = lines(picture).getFirst();
    assertEquals(line.getFirst().y(), rise(line, 24) + line.getFirst().y(), 1e-9);
    assertEquals(6, rise(line, 96), 1e-9);
  }

  @Test
  void repeatsAGuideOverEachSpan() {
    Picture picture =
        picture(
                "supports = [{ part = pier every = 48 }] guides = [{ name = rib over = span up = -8"
                    + " up_middle = -2 up_end = -8 part = rib }]")
            .orElseThrow();

    assertEquals(2, lines(picture).size());
    assertEquals(48, lines(picture).getLast().getFirst().x(), 1e-9);
  }

  @Test
  void dividesNoSpanAtASupportOnAnEndOfThePicture() {
    Picture picture =
        picture(
                "supports = [{ part = pier every = 48 spacing = fixed long = 1 }]"
                    + " guides = [{ name = rib over = span up = -8 up_middle = -2 part = rib }]")
            .orElseThrow();

    // Supports at 0, 48 and 96, and a rib in each of the two spans.
    assertEquals(2, lines(picture).size());
  }

  @Test
  void leavesATypeThatItCannotDrawToThePlainFallback() {
    assertEquals(Optional.empty(), picture("max_span = 16"));
    assertEquals(Optional.empty(), picture("supports = [{ part = pier every = none }]"));
    assertEquals(
        Optional.empty(), picture("supports = [{ part = pier every = 0 spacing = fixed }]"));
    assertEquals(Optional.empty(), picture("guides = [{ part = rib }]"));
  }
}
