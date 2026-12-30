package urban_infrastructure.studio;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.DoubleUnaryOperator;
import java.util.function.ToDoubleFunction;
import org.assemblyengine.studio.api.Contributions.Picture;
import org.assemblyengine.studio.api.Contributions.Picture.Point;
import org.assemblyengine.studio.api.Contributions.Picture.Stroke;

/// The picture of a bridge type: its side on a level deck of [#LENGTH] stations over level ground,
/// drawn from the type's own supports, guides, sections and braces. A type that someone wrote is
/// drawn as a built-in one is. It is a sketch and not a solve: it asks no kit for its blocks, moves
/// no support and draws no cap, footing or slot.
final class TypePicture {
  /// Long enough that a type with a few supports and one with many look different.
  private static final int LENGTH = 96;

  /// How far under the deck the ground is drawn, unless the type reaches lower.
  private static final double DEPTH = 24;

  /// The deck line is the surface, so its block's underside is one below.
  private static final double DECK = -1;

  private static final double ABUTMENT = 3;
  private static final String MUTED = "text-muted";
  private static final String DRAWN = "";

  /// A support where the type wants it.
  ///
  /// @param at the station of its middle
  /// @param top the height of its highest block over the deck's surface
  private record Column(double at, double width, double top, double down, List<Step> steps) {}

  /// One step of a support's head.
  ///
  /// @param under how far under the support's top the step starts
  /// @param along how far it reaches past the leg on each side along the line
  private record Step(double under, double deep, double along) {}

  /// A guide's height at a station, for the stretches where it runs.
  private record Guide(List<Curve> curves) {
    Optional<Double> height(double station) {
      return curves.stream()
          .filter(curve -> station >= curve.from() && station <= curve.to())
          .findFirst()
          .map(curve -> curve.height(station));
    }
  }

  /// One run of a guide, from a station to another.
  ///
  /// @param shape the height a share of the way along, from 0 to 1
  /// @param corners the stations of the guide's points, where its line may turn or jump
  private record Curve(double from, double to, DoubleUnaryOperator shape, List<Double> corners) {
    double height(double station) {
      return shape.applyAsDouble(to > from ? (station - from) / (to - from) : 0);
    }
  }

  /// A point that a guide goes through, a share of the way along and at a height.
  private record Through(double at, double height) {}

  private final DesignText.Fields type;

  /// Under the deck, and under its underside where the type has one.
  private final double soffit;

  private final Map<String, Guide> guides = new HashMap<>();
  private final Map<String, List<Column>> supports = new HashMap<>();
  private final List<Column> columns = new ArrayList<>();
  private final List<Stroke> lines = new ArrayList<>();

  private TypePicture(DesignText.Fields type) {
    this.type = type;
    boolean covered = type.word("underside").isPresent();
    this.soffit = DECK - (covered ? number(type, "underside_deep", 1) : 0);
  }

  /// The picture of a bridge type, or empty for one that has nothing to draw or that says something
  /// this cannot read.
  static Optional<Picture> of(DesignText.Fields type) {
    try {
      return new TypePicture(type).draw();
    } catch (IllegalArgumentException unreadable) {
      return Optional.empty();
    }
  }

  private Optional<Picture> draw() {
    readSpanDividers();
    type.records("guides").forEach(this::guide);
    type.records("supports").forEach(this::support);
    builtGuides();
    type.records("braces").forEach(this::brace);
    if (columns.isEmpty() && lines.isEmpty()) return Optional.empty();
    return Optional.of(picture());
  }

  // Supports

  /// The stations that divide the structure into spans, which a guide of `over = span` repeats in.
  private final List<Double> dividers = new ArrayList<>();

  private void readSpanDividers() {
    dividers.add(0.0);
    type.records("supports").stream()
        .filter(support -> support.word("every").isPresent())
        .findFirst()
        .ifPresent(support ->
            // A support at an end of the picture divides nothing.
            places(support).stream()
                .filter(place -> place > 0 && place < LENGTH)
                .forEach(dividers::add));
    dividers.add((double) LENGTH);
  }

  /// Where the type wants a support: once at `at`, or repeated `every` stations.
  private List<Double> places(DesignText.Fields support) {
    Optional<String> every = support.word("every");
    if (every.isEmpty()) return List.of(number(support, "at", 0.5) * LENGTH);
    if (support.word("spacing").filter("fixed"::equals).isPresent()) {
      return fixedPlaces(support, number(every.get()));
    }
    int bays = bays(LENGTH, number(every.get()));
    // Supports too far apart for the picture to hold one are drawn as two, to show their shape.
    if (bays == 1) bays = 3;
    var places = new ArrayList<Double>();
    for (int i = 1; i < bays; i++) {
      places.add((double) LENGTH * i / bays);
    }
    return places;
  }

  /// The places of a support with `spacing = fixed` that hold the whole of it on the picture.
  private static List<Double> fixedPlaces(DesignText.Fields support, double every) {
    if (!(every >= 1)) throw new IllegalArgumentException("a spacing is at least 1");
    double thick = number(support, "long", 2);
    // Of an even length, the earlier of the two middle stations is at the place.
    double before = Math.floor((thick - 1) / 2);
    var places = new ArrayList<Double>();
    for (double place = number(support, "start", 0);
        place - before + thick <= LENGTH + 1;
        place += every) {
      if (place >= before) places.add(place);
    }
    return places;
  }

  private void support(DesignText.Fields support) {
    double width = Math.clamp(number(support, "long", 2), 1, LENGTH);
    var placed = new ArrayList<Column>();
    List<Step> steps = steps(support);
    for (double place : places(support)) {
      // What would reach past either end is moved in until it does not.
      double at = Math.clamp(place, width / 2, LENGTH - width / 2);
      placed.add(new Column(at, width, top(support, at), number(support, "down", 0), steps));
    }
    support.word("name").ifPresent(name -> supports.put(name, placed));
    columns.addAll(placed);
  }

  /// The steps of a support's head from the top down. The first starts under the cap, where there
  /// is one.
  private List<Step> steps(DesignText.Fields support) {
    Optional<String> name = support.word("name");
    var steps = new ArrayList<Step>();
    double under = support.word("cap").isPresent() ? number(support, "cap_deep", 1) : 0;
    for (DesignText.Fields head : type.records("heads")) {
      if (name.isEmpty() || !head.word("support").equals(name)) continue;
      double deep = number(head, "deep", 1);
      steps.add(new Step(under, deep, number(head, "along", number(head, "out", 1))));
      under += deep;
    }
    return steps;
  }

  /// The top of a support: under the deck or the guide it holds up, or its rise above either.
  private double top(DesignText.Fields support, double at) {
    double rise = number(support, "rise", 0) + number(support, "share_rise", 0) * LENGTH;
    Optional<Double> held = support.word("to").map(guides::get).flatMap(guide -> guide.height(at));
    if (held.isPresent()) return held.get() + rise;
    return rise == 0 ? soffit : rise;
  }

  // Guides

  private void guide(DesignText.Fields guide) {
    String name = guide.word("name").orElseThrow(IllegalArgumentException::new);
    boolean spans = guide.word("over").filter("span"::equals).isPresent();
    var curves = new ArrayList<Curve>();
    List<Double> ends = spans ? dividers : List.of(0.0, (double) LENGTH);
    for (int i = 1; i < ends.size(); i++) {
      curves.add(curve(guide, ends.get(i - 1), ends.get(i)));
    }
    guides.put(name, new Guide(curves));
  }

  /// The guide over one stretch, of which its fractions and shares are.
  private Curve curve(DesignText.Fields guide, double first, double last) {
    double length = last - first;
    double from = first + number(guide, "from", 0) * length;
    double to = first + number(guide, "to", 1) * length;
    double base = guide.word("base").filter("soffit"::equals).isPresent() ? soffit : 0;
    double up = number(guide, "up", 0);
    double share = number(guide, "share", 0);
    List<Through> points = points(guide, base + up + share * length, length);
    if (!points.isEmpty()) {
      var corners = points.stream().map(point -> from + point.at() * (to - from)).toList();
      return new Curve(from, to, through(points, guide.word("join").orElse("straight")), corners);
    }
    double start = base + up + share * length;
    double end = base + number(guide, "up_end", up) + number(guide, "share_end", share) * length;
    double bulge = number(guide, "share_middle", 0) * length;
    double middle =
        guide.word("up_middle").isPresent()
            ? base + number(guide, "up_middle", 0) + bulge
            : (start + end) / 2 + bulge;
    // The parabola through the two ends and the middle.
    DoubleUnaryOperator shape =
        t -> start + (4 * middle - 3 * start - end) * t + 2 * (start + end - 2 * middle) * t * t;
    return new Curve(from, to, shape, List.of());
  }

  /// The points of a guide, in the order that it passes them, none for a guide without.
  ///
  /// @param raised what the guide's own height adds to that of each
  private List<Through> points(DesignText.Fields guide, double raised, double length) {
    String name = guide.word("name").orElseThrow();
    var points = new ArrayList<Through>();
    for (DesignText.Fields point : type.records("points")) {
      if (!point.word("guide").filter(name::equals).isPresent()) continue;
      double at = number(point, "at", 0);
      if (!points.isEmpty() && at <= points.getLast().at()) {
        throw new IllegalArgumentException("the points of a guide are in order");
      }
      double height = raised + number(point, "up", 0) + number(point, "share", 0) * length;
      points.add(new Through(at, height));
    }
    return points;
  }

  /// The height along a guide through points, level before the first and after the last.
  private static DoubleUnaryOperator through(List<Through> points, String join) {
    return t -> {
      int next = 0;
      while (next < points.size() && points.get(next).at() <= t + 1e-9) next++;
      if (next == 0) return points.getFirst().height();
      Through before = points.get(next - 1);
      if (next == points.size() || join.equals("steps")) return before.height();
      Through after = points.get(next);
      double wide = after.at() - before.at();
      double u = (t - before.at()) / wide;
      if (!join.equals("smooth")) return before.height() + (after.height() - before.height()) * u;
      // A cubic in Hermite form.
      double first = slope(points, next - 1) * wide;
      double last = slope(points, next) * wide;
      return (2 * u * u * u - 3 * u * u + 1) * before.height()
          + (u * u * u - 2 * u * u + u) * first
          + (-2 * u * u * u + 3 * u * u) * after.height()
          + (u * u * u - u * u) * last;
    };
  }

  /// The slope of a smooth guide at a point: that between its two neighbors, and at an end that of
  /// the first or last piece.
  private static double slope(List<Through> points, int at) {
    Through before = points.get(Math.max(0, at - 1));
    Through after = points.get(Math.min(points.size() - 1, at + 1));
    return (after.height() - before.height()) / (after.at() - before.at());
  }

  /// The guides that are built, as themselves or by a section that follows them.
  private void builtGuides() {
    var followed =
        type.records("sections").stream()
            .flatMap(section -> section.word("follows").stream())
            .toList();
    for (DesignText.Fields guide : type.records("guides")) {
      String name = guide.word("name").orElseThrow();
      if (guide.word("part").isEmpty() && !followed.contains(name)) continue;
      boolean stepped = guide.word("join").filter("steps"::equals).isPresent();
      // Every guide of the type was put above.
      for (Curve curve : requireNonNull(guides.get(name)).curves()) {
        lines.add(new Stroke(traced(curve, stepped), false, DRAWN));
      }
    }
  }

  /// The line of a run, a point for each station of it and for each of the guide's points.
  private static List<Point> traced(Curve curve, boolean stepped) {
    var stations = new TreeSet<Double>(curve.corners());
    int steps = Math.max(1, (int) Math.ceil(curve.to() - curve.from()));
    for (int i = 0; i <= steps; i++) {
      stations.add(curve.from() + (curve.to() - curve.from()) * i / steps);
    }
    var traced = new ArrayList<Point>();
    for (double station : stations) {
      // A step holds its height up to the point that ends it, where the line stands upright.
      if (stepped && curve.corners().contains(station) && !traced.isEmpty()) {
        traced.add(new Point(station, traced.getLast().y()));
      }
      traced.add(new Point(station, curve.height(station)));
    }
    return traced;
  }

  // Braces

  /// A straight line for each place of a brace whose two ends run or stand there. One between a
  /// thing and itself crosses from side to side, which a view of the side does not show.
  private void brace(DesignText.Fields brace) {
    String from = brace.word("from").orElseThrow(IllegalArgumentException::new);
    String to = brace.word("to").orElseThrow(IllegalArgumentException::new);
    if (from.equals(to)) return;
    double reach = number(brace, "reach", 0) * LENGTH;
    if (brace.word("every").isPresent()) {
      repeated(brace, from, to);
    } else if (brace.word("at").isPresent()) {
      double station = number(brace, "at", 0) * LENGTH;
      line(brace, from, station, to, station + reach);
    } else {
      for (Column column : supports.getOrDefault(from, List.of())) {
        // Reach counts from the support's last station forward and its first one back.
        double station = column.at() + Math.signum(reach) * column.width() / 2;
        line(brace, from, station, to, station + reach);
      }
      for (Column column : supports.getOrDefault(to, List.of())) {
        line(brace, from, column.at() + reach, to, column.at());
      }
    }
  }

  private void repeated(DesignText.Fields brace, String from, String to) {
    double[] stretch = stretch(from, to);
    int bays = bays(stretch[1] - stretch[0], number(brace, "every", 0));
    double bay = (stretch[1] - stretch[0]) / bays;
    int left = (int) Math.clamp(number(brace, "start", 0), 0, bays);
    double step = number(brace, "step", 0) * bay;
    for (int i = left; i <= bays - left; i++) {
      double station = stretch[0] + i * bay;
      line(brace, from, station, to, station + step);
    }
  }

  /// The stations where both ends run.
  private double[] stretch(String from, String to) {
    var stretch = new double[] {0, LENGTH};
    for (String end : List.of(from, to)) {
      Guide guide = guides.get(end);
      if (guide == null || guide.curves().isEmpty()) continue;
      stretch[0] = Math.max(stretch[0], guide.curves().getFirst().from());
      stretch[1] = Math.min(stretch[1], guide.curves().getLast().to());
    }
    return stretch;
  }

  private void line(DesignText.Fields brace, String from, double start, String to, double end) {
    Optional<Double> low = height(from, start);
    Optional<Double> high = height(to, end);
    if (low.isEmpty() || high.isEmpty()) return;
    double first = low.get() + number(brace, "from_up", 0);
    double last = high.get() + number(brace, "to_up", 0);
    String where = brace.word("where").orElse("any");
    if (where.equals("above") && first <= last || where.equals("below") && first >= last) return;
    lines.add(new Stroke(List.of(new Point(start, first), new Point(end, last)), false, MUTED));
  }

  /// The height of a brace's end at a station, on a guide or at the top of a support there.
  private Optional<Double> height(String end, double station) {
    if (station < 0 || station > LENGTH) return Optional.empty();
    Guide guide = guides.get(end);
    if (guide != null) return guide.height(station);
    return supports.getOrDefault(end, List.of()).stream()
        .min((first, second) -> Double.compare(off(first, station), off(second, station)))
        .filter(column -> off(column, station) <= column.width())
        .map(Column::top);
  }

  private static double off(Column column, double station) {
    return Math.abs(column.at() - station);
  }

  // The canvas

  /// Ground, then the abutments and supports, the deck and the lines, raised so that the lowest of
  /// them is at 0.
  private Picture picture() {
    double lowest = Math.min(-DEPTH, extreme(Point::y, false) - 2);
    double highest = Math.max(1, extreme(Point::y, true));
    for (Column column : columns) {
      highest = Math.max(highest, column.top());
    }
    var strokes = new ArrayList<Stroke>();
    strokes.add(new Stroke(List.of(new Point(0, lowest), new Point(LENGTH, lowest)), false, MUTED));
    String ends = type.word("abutments").orElse("both");
    if (ends.equals("both") || ends.equals("start")) {
      strokes.add(box(0, ABUTMENT, lowest, soffit));
    }
    if (ends.equals("both") || ends.equals("end")) {
      strokes.add(box(LENGTH - ABUTMENT, LENGTH, lowest, soffit));
    }
    for (Column column : columns) {
      // A leg that hangs further than the picture reaches is cut off at its edge.
      double foot = column.down() > 0 ? Math.max(lowest, column.top() - column.down()) : lowest;
      double half = column.width() / 2;
      strokes.add(box(column.at() - half, column.at() + half, foot, column.top()));
      for (Step step : column.steps()) {
        // A step is cut off at the ends of the bridge, and where its leg ends.
        double top = column.top() - step.under();
        double bottom = Math.max(foot, top - step.deep());
        if (bottom >= top) continue;
        double left = Math.max(0, column.at() - half - step.along());
        double right = Math.min(LENGTH, column.at() + half + step.along());
        strokes.add(box(left, right, bottom, top));
      }
    }
    strokes.add(box(0, LENGTH, soffit, 0));
    strokes.addAll(lines);
    return new Picture(
        LENGTH, highest - lowest, strokes.stream().map(stroke -> raised(stroke, -lowest)).toList());
  }

  private double extreme(ToDoubleFunction<Point> of, boolean greatest) {
    var values =
        lines.stream()
            .flatMap(stroke -> stroke.points().stream())
            .mapToDouble(of)
            .summaryStatistics();
    if (values.getCount() == 0) return 0;
    return greatest ? values.getMax() : values.getMin();
  }

  private static Stroke box(double left, double right, double bottom, double top) {
    return new Stroke(
        List.of(
            new Point(left, bottom),
            new Point(right, bottom),
            new Point(right, Math.max(bottom, top)),
            new Point(left, Math.max(bottom, top))),
        true,
        DRAWN);
  }

  private static Stroke raised(Stroke stroke, double by) {
    return new Stroke(
        stroke.points().stream().map(point -> new Point(point.x(), point.y() + by)).toList(),
        stroke.filled(),
        stroke.colorToken());
  }

  // Values

  /// The whole number of bays nearest to a stretch's length over a spacing, at least 1.
  private static int bays(double length, double every) {
    if (!(every >= 1)) throw new IllegalArgumentException("a spacing is at least 1");
    return (int) Math.max(1, Math.round(length / every));
  }

  private static double number(DesignText.Fields fields, String member, double otherwise) {
    return fields.word(member).map(TypePicture::number).orElse(otherwise);
  }

  /// A whole number, a decimal or a fraction such as `1/8`.
  private static double number(String text) {
    int slash = text.indexOf('/');
    double value =
        slash < 0
            ? Double.parseDouble(text)
            : Double.parseDouble(text.substring(0, slash))
                / Double.parseDouble(text.substring(slash + 1));
    if (!(Math.abs(value) <= 4096)) throw new IllegalArgumentException("not a number of a type");
    return value;
  }
}
