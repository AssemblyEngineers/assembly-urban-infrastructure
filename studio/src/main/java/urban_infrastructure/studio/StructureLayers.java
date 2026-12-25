package urban_infrastructure.studio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BiFunction;
import org.assemblyengine.studio.api.Viewport;
import org.assemblyengine.studio.api.Workspace.Point;
import urban_infrastructure.words.ReasonWords;

/// The layers drawn over a structure, each switched in Studio's key. A kind of structure that draws
/// something more adds a row to [#ALL].
final class StructureLayers {
  private static final String CLEAR = "cad-dimension";
  private static final String TOO_LOW = "cad-conflict";
  private static final String SUPPORT = "cad-role-1";
  private static final String LEFT_OUT = "cad-plan-held";
  private static final String FACE = "cad-role-3";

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
          new Layer("faces", (shown, _) -> faces(shown)));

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

  private static String description(Drawing.Mark mark) {
    String side =
        switch (mark.side()) {
          case Drawing.Mark.LEFT -> ", left leg";
          case Drawing.Mark.RIGHT -> ", right leg";
          default -> "";
        };
    String at = "station " + mark.station() + side;
    String reason = ReasonWords.support(mark.reason());
    if (mark.skipped()) {
      return "Show the support left out at " + at + ": " + reason;
    }
    if (mark.moved()) {
      return "Support at " + at + ", moved from station " + mark.planned() + ": " + reason;
    }
    return "Support at " + at;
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
    for (List<Drawing.Position> face : shown.drawing().faces()) {
      drawn.legend.put("Earthwork face", color);
      for (int i = 1; i < face.size(); i++) {
        drawn.primitives.add(
            new Viewport.Line(corner(face.get(i - 1)), corner(face.get(i)), color, STROKE));
      }
    }
    return drawn.overlay();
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
