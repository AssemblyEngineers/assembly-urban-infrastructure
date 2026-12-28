package urban_infrastructure.studio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BiFunction;
import org.assemblyengine.studio.api.Viewport;
import org.assemblyengine.studio.api.Workspace.Point;

/// The layers drawn over a structure, each switched in Studio's key. A kind of structure that draws
/// something more adds a row to [#ALL].
final class StructureLayers {
  private static final String CLEAR = "cad-dimension";
  private static final String TOO_LOW = "cad-conflict";
  private static final String SUPPORT = "cad-role-1";
  private static final String LEFT_OUT = "cad-plan-held";
  // Not the third role color, which high contrast cannot tell from what a plan writes. Its lines
  // are
  // dashed, since a selected path has a solid one of a similar color.
  private static final String FACE = "cad-role-6";
  private static final String OPENING = "cad-role-2";
  private static final String COVER = "cad-role-4";
  private static final String THIN = "cad-role-5";
  private static final String PROTECTION = "cad-protection";
  private static final String FIXTURE = "cad-role-1";

  private static final String STROKE = "stroke-selection";
  private static final String CAPTION = "ui-caption";

  /// What a click on something drawn does.
  interface Picker {
    /// @param station the station of what was clicked
    /// @param visit where the camera is to look, for what a click moves it to
    void pick(int station, Optional<Point> visit);
  }

  /// One layer.
  ///
  /// @param id the layer's id, from which Studio names it in the key
  /// @param draw what the layer has of a structure, with no primitives when it has nothing
  record Layer(String id, BiFunction<ShownStructure, Picker, Viewport.Overlay> draw) {}

  static final List<Layer> ALL =
      List.of(
          new Layer("clearance", StructureLayers::clearance),
          new Layer("supports", StructureLayers::supports),
          new Layer("faces", (shown, _) -> faces(shown)),
          new Layer("openings", (shown, _) -> openings(shown)),
          new Layer("cover", StructureLayers::cover),
          new Layer("protection", (shown, _) -> protection(shown)),
          new Layer("fixture-places", StructureLayers::fixtures));

  private StructureLayers() {}

  /// The primitives of a layer and, by their label, the colors among them.
  private static final class Drawn {
    final List<Viewport.Primitive> primitives = new ArrayList<>();
    final LinkedHashMap<String, String> legend = new LinkedHashMap<>();

    Viewport.Overlay overlay() {
      return new Viewport.Overlay(
          primitives,
          legend.entrySet().stream()
              .map(entry -> new Viewport.LegendEntry(entry.getKey(), entry.getValue()))
              .toList());
    }
  }

  // Clear heights

  /// Over each road and water: a dashed line along it, and at its middle a dashed line as high as
  /// the room that the solve found, with its figure. A road's figure stands half way up that line
  /// and water's a quarter up, so that the two stand apart where a road runs over water.
  private static Viewport.Overlay clearance(ShownStructure shown, Picker picker) {
    var drawn = new Drawn();
    Drawing drawing = shown.drawing();
    for (Drawing.Band band : drawing.bands()) {
      boolean low = shown.tooLow(band);
      String color = low ? TOO_LOW : shown.color(CLEAR);
      drawn.legend.put(low ? "Too little clear height" : "Clear height", color);

      double surface = band.surface() + 1.0;
      var parts = new ArrayList<Viewport.Primitive>();
      for (int station = band.first(); station < band.last(); station++) {
        parts.add(
            dashed(
                center(drawing.column(station), surface),
                center(drawing.column(station + 1), surface),
                color));
      }
      int middle = (band.first() + band.last()) / 2;
      Drawing.Column column = drawing.column(middle);
      if (band.found() > 0) {
        parts.add(dashed(center(column, surface), center(column, surface + band.found()), color));
      }
      double figure = surface + band.found() * (band.water() ? 0.25 : 0.5);
      parts.add(new Viewport.Label(center(column, figure), shown.clearance(band), color, CAPTION));
      drawn.primitives.add(
          new Viewport.Pickable(
              parts,
              "Mark station " + middle + " in the profile, " + shown.clearance(band),
              () -> picker.pick(middle, Optional.empty())));
    }
    return drawn.overlay();
  }

  // Supports

  /// A box one column wide in the middle of each leg, from its footing to its cap. One that was
  /// left out has no blocks, so it is drawn crossed through from the ground to the deck.
  private static Viewport.Overlay supports(ShownStructure shown, Picker picker) {
    var drawn = new Drawn();
    Drawing drawing = shown.drawing();
    for (Drawing.Mark mark : drawing.marks()) {
      int bottom = bottom(drawing, mark);
      int top = top(drawing, mark);
      var min = new Point(mark.x(), bottom, mark.z());
      var max = new Point(mark.x() + 1.0, top, mark.z() + 1.0);
      var middle = new Point(mark.x() + 0.5, top, mark.z() + 0.5);
      var parts = new ArrayList<Viewport.Primitive>();
      String color = shown.color(mark.skipped() ? LEFT_OUT : SUPPORT);

      if (mark.skipped()) {
        drawn.legend.put("Left out", color);
        parts.add(new Viewport.Outline(min, max, color, STROKE, Viewport.LineStyle.DASHED));
        parts.add(dashed(min, max, color));
        parts.add(
            dashed(
                new Point(min.x(), max.y(), min.z()), new Point(max.x(), min.y(), max.z()), color));
        parts.add(new Viewport.Label(middle, "Left out", color, CAPTION));
      } else if (mark.moved()) {
        drawn.legend.put("Moved support", color);
        parts.add(new Viewport.Outline(min, max, color, STROKE, Viewport.LineStyle.DASHED));
        parts.add(new Viewport.Label(middle, "Moved", color, CAPTION));
      } else {
        drawn.legend.put("Support", color);
        parts.add(new Viewport.Outline(min, max, color, STROKE, Viewport.LineStyle.SOLID));
      }

      Optional<Point> visit =
          mark.skipped()
              ? Optional.of(new Point(middle.x(), (bottom + top) / 2.0, middle.z()))
              : Optional.empty();
      drawn.primitives.add(
          new Viewport.Pickable(
              parts, description(mark), () -> picker.pick(mark.station(), visit)));
    }
    return drawn.overlay();
  }

  /// What the review says of a mark's leg, or where it stands when the review says nothing.
  private static String description(Drawing.Mark mark) {
    if (!mark.told().isEmpty()) {
      return mark.skipped() ? "Show: " + mark.told() : mark.told();
    }
    String side =
        switch (mark.side()) {
          case Drawing.Mark.LEFT -> ", left leg";
          case Drawing.Mark.RIGHT -> ", right leg";
          default -> "";
        };
    return "Support at station " + mark.station() + side;
  }

  /// The underside of a support: of one that was left out, the ground under its station, or a few
  /// blocks below the deck where no ground is known.
  static int bottom(Drawing drawing, Drawing.Mark mark) {
    if (!mark.skipped()) {
      return mark.lowest();
    }
    OptionalInt ground = drawing.height("ground", mark.station());
    int top = top(drawing, mark);
    return ground.isPresent() ? Math.min(ground.getAsInt() + 1, top - 1) : top - 4;
  }

  /// The top of a support: of one that was left out, the underside of the deck, which in a gap is
  /// taken from the nearest station that has a deck.
  static int top(Drawing drawing, Drawing.Mark mark) {
    if (!mark.skipped()) {
      return mark.highest() + 1;
    }
    return drawing.nearestHeight("soffit", mark.station()).orElse(0);
  }

  // Faces

  private static Viewport.Overlay faces(ShownStructure shown) {
    var drawn = new Drawn();
    String color = shown.color(FACE);
    for (List<Drawing.Position> face : shown.drawing().lines("face")) {
      drawn.legend.put("Earthwork face", color);
      for (int i = 1; i < face.size(); i++) {
        drawn.primitives.add(dashed(corner(face.get(i - 1)), corner(face.get(i)), color));
      }
    }
    return drawn.overlay();
  }

  // Openings and protection

  /// The outline of each box that the earthwork keeps empty, with one label for them all.
  private static Viewport.Overlay openings(ShownStructure shown) {
    var drawn = new Drawn();
    String color = shown.color(OPENING);
    for (List<Drawing.Position> box : shown.drawing().lines("opening")) {
      if (drawn.primitives.isEmpty()) {
        drawn.legend.put("Earthwork opening", color);
        drawn.primitives.add(new Viewport.Label(over(box), "Opening", color, CAPTION));
      }
      drawn.primitives.add(outline(box, color, Viewport.LineStyle.SOLID));
    }
    return drawn.overlay();
  }

  /// The dashed outline of the box that is proposed for a bore, with its label.
  private static Viewport.Overlay protection(ShownStructure shown) {
    var drawn = new Drawn();
    String color = shown.color(PROTECTION);
    for (List<Drawing.Position> box : shown.drawing().lines("protection")) {
      drawn.legend.put("Protection box", color);
      drawn.primitives.add(outline(box, color, Viewport.LineStyle.DASHED));
      drawn.primitives.add(new Viewport.Label(over(box), "Protection", color, CAPTION));
    }
    return drawn.overlay();
  }

  // Fixtures

  /// Around each part, from its lowest block to its highest, the edges of a diamond one column
  /// wide, so that it is not taken for a box. A click marks its station.
  private static Viewport.Overlay fixtures(ShownStructure shown, Picker picker) {
    var drawn = new Drawn();
    String color = shown.color(FIXTURE);
    for (List<Drawing.Position> part : shown.drawing().lines("fixture")) {
      drawn.legend.put("Fixture", color);
      int station = shown.drawing().nearestStation(part.getFirst());
      drawn.primitives.add(
          new Viewport.Pickable(
              diamond(part.getFirst(), part.getLast(), color),
              "Mark station " + station + " in the profile, fixture",
              () -> picker.pick(station, Optional.empty())));
    }
    return drawn.overlay();
  }

  private static List<Viewport.Primitive> diamond(
      Drawing.Position low, Drawing.Position high, String color) {
    double x = low.x() + 0.5;
    double z = low.z() + 0.5;
    double middle = (low.y() + high.y() + 1) / 2.0;
    var foot = new Point(x, low.y(), z);
    var head = new Point(x, high.y() + 1.0, z);
    List<Point> ring =
        List.of(
            new Point(x - 0.5, middle, z),
            new Point(x, middle, z - 0.5),
            new Point(x + 0.5, middle, z),
            new Point(x, middle, z + 0.5));
    var edges = new ArrayList<Viewport.Primitive>();
    for (int i = 0; i < ring.size(); i++) {
      Point corner = ring.get(i);
      edges.add(new Viewport.Line(foot, corner, color, STROKE));
      edges.add(new Viewport.Line(corner, ring.get((i + 1) % ring.size()), color, STROKE));
      edges.add(new Viewport.Line(corner, head, color, STROKE));
    }
    return edges;
  }

  private static Viewport.Outline outline(
      List<Drawing.Position> box, String color, Viewport.LineStyle style) {
    return new Viewport.Outline(
        corner(box.getFirst()), corner(box.getLast()), color, STROKE, style);
  }

  /// The middle of the top of a box.
  private static Point over(List<Drawing.Position> box) {
    Drawing.Position min = box.getFirst();
    Drawing.Position max = box.getLast();
    return new Point((min.x() + max.x()) / 2.0, max.y(), (min.z() + max.z()) / 2.0);
  }

  // Cover

  /// Along a tunnel or conduit, a line on top of the ground that is over its lining, with the
  /// figure where there is least of it. A stretch with no block to spare is dashed, with a line
  /// down to the lining and its own figure, and a click on it marks its station.
  private static Viewport.Overlay cover(ShownStructure shown, Picker picker) {
    var drawn = new Drawn();
    Drawing drawing = shown.drawing();
    String color = shown.color(COVER);
    int least = -1;
    for (int[] run : drawing.runs(station -> drawing.cover(station).isPresent())) {
      drawn.legend.put("Cover", color);
      for (int station = run[0]; station <= run[1]; station++) {
        if (least < 0 || drawing.cover(station).getAsInt() < drawing.cover(least).getAsInt()) {
          least = station;
        }
        boolean spare = !drawing.thin(station);
        if (spare && station < run[1] && !drawing.thin(station + 1)) {
          drawn.primitives.add(
              new Viewport.Line(
                  ground(drawing, station), ground(drawing, station + 1), color, STROKE));
        }
      }
    }
    if (least >= 0 && !drawing.thin(least)) {
      String figure = "Cover: " + blocks(drawing.cover(least).getAsInt());
      drawn.primitives.add(new Viewport.Label(ground(drawing, least), figure, color, CAPTION));
    }
    for (int[] run : drawing.runs(drawing::thin)) {
      drawn.primitives.add(thin(shown, run, picker));
      drawn.legend.put("Thin cover", shown.color(THIN));
    }
    return drawn.overlay();
  }

  /// A run of stations with no block of cover to spare.
  private static Viewport.Pickable thin(ShownStructure shown, int[] run, Picker picker) {
    Drawing drawing = shown.drawing();
    String color = shown.color(THIN);
    int middle = (run[0] + run[1]) / 2;
    var parts = new ArrayList<Viewport.Primitive>();
    // To the stations before and after, so that the line has no break where it turns thin.
    int from = Math.max(run[0] - 1, drawing.first());
    int to = Math.min(run[1] + 1, drawing.last());
    for (int station = from; station < to; station++) {
      if (drawing.cover(station).isPresent() && drawing.cover(station + 1).isPresent()) {
        parts.add(dashed(ground(drawing, station), ground(drawing, station + 1), color));
      }
    }
    Drawing.Column column = drawing.column(middle);
    double lining = drawing.height("roof", middle).orElse(0) + 1.0;
    if (drawing.cover(middle).orElse(0) > 0) {
      parts.add(dashed(center(column, lining), ground(drawing, middle), color));
    }
    String figure = "Thin cover: " + blocks(drawing.cover(middle).orElse(0));
    parts.add(new Viewport.Label(ground(drawing, middle), figure, color, CAPTION));
    return new Viewport.Pickable(
        parts,
        "Mark station " + middle + " in the profile, " + figure.toLowerCase(Locale.ROOT),
        () -> picker.pick(middle, Optional.empty()));
  }

  static String blocks(int count) {
    return count == 1 ? "1 block" : count + " blocks";
  }

  /// The top of the ground over the middle of a station's column.
  private static Point ground(Drawing drawing, int station) {
    return center(drawing.column(station), drawing.height("cover", station).orElse(0) + 1.0);
  }

  private static Point corner(Drawing.Position at) {
    return new Point(at.x(), at.y(), at.z());
  }

  private static Point center(Drawing.Column column, double y) {
    return new Point(column.x() + 0.5, y, column.z() + 0.5);
  }

  private static Viewport.Line dashed(Point from, Point to, String color) {
    return new Viewport.Line(from, to, color, STROKE, Viewport.LineStyle.DASHED);
  }
}
