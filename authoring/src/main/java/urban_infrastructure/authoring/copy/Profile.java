package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/// The heights of a member as a type writes them: a straight line or a curve through its two ends
/// and its middle, which scales with the length of the structure, and points where no curve is
/// within a block of it.
///
/// @param fields the fields of the guide's record that give its heights
/// @param points the places of its points along its stretch, with the height at each, or none
record Profile(List<String> fields, List<Point> points) {
  /// How far either side of the height at the middle station the curve's middle is looked for,
  /// twice over.
  private static final int REACH = 6;

  /// The most a middle differs from the straight line between the ends and is still on it, twice
  /// over.
  private static final int BEND = 2;

  /// The most points that a guide has.
  private static final int MOST_POINTS = 64;

  record Point(Fraction at, int up) {}

  /// The heights of a member, counted from `base`.
  ///
  /// @param top its height at each station of its stretch
  /// @param length the number of the structure's last station
  static Profile of(int[] top, int base, long length) {
    var heights = new int[top.length];
    for (int i = 0; i < top.length; i++) {
      heights[i] = top[i] - base;
    }
    int n = heights.length - 1;
    int first = heights[0];
    int last = heights[n];
    if (java.util.Arrays.stream(heights).allMatch(height -> height == first)) {
      return new Profile(up(first), List.of());
    }
    int middle = middle(heights);
    if (error(heights, middle) > 1) {
      return points(heights);
    }
    return new Profile(curve(first, last, middle, length), List.of());
  }

  private static List<String> up(int height) {
    return height == 0 ? List.of() : List.of("up = " + height);
  }

  /// Twice the height in the middle of the curve through the ends that is nearest to the heights.
  private static int middle(int[] heights) {
    int near = 2 * heights[(heights.length - 1) / 2];
    int best = near;
    long off = Long.MAX_VALUE;
    for (int twice = near - REACH; twice <= near + REACH; twice++) {
      long worst = error(heights, twice);
      long sum = 0;
      for (int i = 0; i < heights.length; i++) {
        sum += Math.abs(heights[i] - at(heights, twice, i));
      }
      long cost = worst * 1_000_000 + sum * 10 + Math.abs(twice - near);
      if (cost < off) {
        off = cost;
        best = twice;
      }
    }
    return best;
  }

  private static int error(int[] heights, int twice) {
    int worst = 0;
    for (int i = 0; i < heights.length; i++) {
      worst = Math.max(worst, Math.abs(heights[i] - at(heights, twice, i)));
    }
    return worst;
  }

  /// The height the Engine's curve has at a station, a half going up.
  private static int at(int[] heights, int twice, int i) {
    long n = heights.length - 1L;
    if (n == 0) {
      return heights[0];
    }
    long a = heights[0];
    long b = heights[heights.length - 1];
    long value = a * n * n + (2L * twice - 3 * a - b) * i * n + 2 * (a + b - twice) * i * i;
    return Math.toIntExact(Math.floorDiv(2 * value + n * n, 2 * n * n));
  }

  /// The fields of a curve. An arch rises by a share of the length, a cable that dips hangs its ends
  /// that share over its middle, and a slope keeps its lower end and raises the other.
  private static List<String> curve(int first, int last, int twice, long length) {
    int bend = twice - first - last;
    var fields = new ArrayList<String>();
    if (bend > BEND) {
      fields.addAll(up(first));
      if (last != first) {
        fields.add("up_end = " + last);
      }
      fields.add("share_middle = " + new Fraction(bend, 2 * length).written());
    } else if (bend < -BEND) {
      int middle = Math.floorDiv(twice, 2);
      fields.add("up = " + middle);
      fields.add("up_middle = " + middle);
      fields.add("up_end = " + middle);
      fields.add("share = " + new Fraction(first - middle, length).written());
      if (twice != 2 * middle) {
        fields.add("share_middle = " + new Fraction(twice - 2L * middle, 2 * length).written());
      }
      fields.add("share_end = " + new Fraction(last - middle, length).written());
    } else {
      fields.addAll(slope(first, last, length));
      if (bend != 0) {
        fields.add("up_middle = " + Math.floorDiv(twice, 2));
      }
    }
    return fields;
  }

  private static List<String> slope(int first, int last, long length) {
    int low = Math.min(first, last);
    var fields = new ArrayList<String>(up(low));
    if (first != last) {
      fields.add("up_end = " + low);
      String share = new Fraction(Math.abs(last - first), length).written();
      fields.add((first > last ? "share = " : "share_end = ") + share);
      if (first > last) {
        fields.add("share_end = 0");
      }
    }
    return fields;
  }

  /// Points that keep within a block of the heights, joined straight.
  private static Profile points(int[] heights) {
    int n = heights.length - 1;
    var held = new TreeSet<Integer>(List.of(0, n));
    while (held.size() < MOST_POINTS) {
      int worst = -1;
      double off = 0.7;
      for (int i = 1; i < n; i++) {
        double away = Math.abs(heights[i] - between(heights, held.floor(i), held.ceiling(i), i));
        if (away > off) {
          off = away;
          worst = i;
        }
      }
      if (worst < 0) {
        break;
      }
      held.add(worst);
    }
    var points = new ArrayList<Point>();
    held.forEach(i -> points.add(new Point(new Fraction(i, n), heights[i])));
    return new Profile(List.of(), points);
  }

  private static double between(int[] heights, int from, int to, int i) {
    return to == from
        ? heights[from]
        : heights[from] + (double) (heights[to] - heights[from]) * (i - from) / (to - from);
  }
}
