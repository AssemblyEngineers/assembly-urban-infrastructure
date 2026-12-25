package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;

/// One quantity of a guide that has points, its height or how far it is moved across, at each share
/// of its stretch. Before the first point and after the last, their values hold. The values are
/// exact, so that they can be rounded once.
///
/// A smooth curve stays within a third of the spread of its values of the highest and the lowest of
/// them: a slope is that between two neighbors, and no piece is longer than the stretch between
/// them. So what a type can write rounds to a `long`.
///
/// @param places the `at` of each point, two or more, strictly rising
/// @param values the value at each point
record GuideCurve(List<Ratio> places, List<Ratio> values, TypeSpec.Join join) {
  /// The height over the guide's base, with shares of `shared`.
  static GuideCurve height(TypeSpec.Guide guide, long shared) {
    Ratio start = Ratio.of(guide.up()).plus(guide.share().times(shared));
    return new GuideCurve(
        guide.points().stream().map(TypeSpec.Point::at).toList(),
        guide.points().stream()
            .map(point -> start.plus(Ratio.of(point.up())).plus(point.share().times(shared)))
            .toList(),
        guide.join());
  }

  /// How far the points move the guide across, outward on a side.
  static GuideCurve across(TypeSpec.Guide guide) {
    return new GuideCurve(
        guide.points().stream().map(TypeSpec.Point::at).toList(),
        guide.points().stream().map(point -> Ratio.of(point.across())).toList(),
        guide.join());
  }

  /// The value at a share of the stretch. In steps, a point's own share takes that point.
  Ratio at(Ratio t) {
    if (t.compareTo(places.getFirst()) <= 0) {
      return values.getFirst();
    }
    if (t.compareTo(places.getLast()) >= 0) {
      return values.getLast();
    }
    int i = 0;
    while (places.get(i + 1).compareTo(t) <= 0) {
      i++;
    }
    return switch (join) {
      case STEPS -> values.get(i);
      case STRAIGHT -> {
        Ratio share = t.minus(places.get(i)).over(piece(i));
        yield values.get(i).plus(values.get(i + 1).minus(values.get(i)).times(share));
      }
      case SMOOTH -> cubic(i, t);
    };
  }

  /// A value that [#at] is nowhere below.
  Ratio lowest() {
    Ratio lowest = values.getFirst();
    for (Ratio value : controls()) {
      lowest = value.compareTo(lowest) < 0 ? value : lowest;
    }
    return lowest;
  }

  /// A value that [#at] is nowhere above.
  Ratio highest() {
    Ratio highest = values.getFirst();
    for (Ratio value : controls()) {
      highest = value.compareTo(highest) > 0 ? value : highest;
    }
    return highest;
  }

  /// Values that the curve lies between: those of the points, and of a smooth one the two inner
  /// control points of each piece as a Bezier curve.
  private List<Ratio> controls() {
    var controls = new ArrayList<>(values);
    if (join == TypeSpec.Join.SMOOTH) {
      for (int i = 0; i + 1 < values.size(); i++) {
        Ratio third = piece(i).over(3);
        controls.add(values.get(i).plus(third.times(slope(i))));
        controls.add(values.get(i + 1).minus(third.times(slope(i + 1))));
      }
    }
    return controls;
  }

  private Ratio piece(int i) {
    return places.get(i + 1).minus(places.get(i));
  }

  /// The slope at a point: that between its two neighbors, at an end that of the first or last
  /// piece.
  private Ratio slope(int i) {
    int before = Math.max(0, i - 1);
    int after = Math.min(values.size() - 1, i + 1);
    Ratio run = places.get(after).minus(places.get(before));
    return values.get(after).minus(values.get(before)).over(run);
  }

  /// The cubic of the piece from point `i`, in Hermite form.
  private Ratio cubic(int i, Ratio t) {
    Ratio length = piece(i);
    Ratio s = t.minus(places.get(i)).over(length);
    Ratio square = s.times(s);
    Ratio cube = square.times(s);
    Ratio end = square.times(3).minus(cube.times(2));
    Ratio startSlope = cube.minus(square.times(2)).plus(s).times(length).times(slope(i));
    Ratio endSlope = cube.minus(square).times(length).times(slope(i + 1));
    return values
        .get(i)
        .times(Ratio.ONE.minus(end))
        .plus(values.get(i + 1).times(end))
        .plus(startSlope)
        .plus(endSlope);
  }
}
