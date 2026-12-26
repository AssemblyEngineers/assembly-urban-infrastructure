package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.List;
import java.util.NavigableSet;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Position;

/// The straight line through the middle of a layer that can be walked, by one rule: the layer is
/// cut into slices across the axis it runs farther along, and the line is fitted to the middles of
/// the longest run of slices whose middles stay within a block of one straight line.
///
/// @param from the first cell of the line, at the height of no station
/// @param to the last cell of the line
/// @param eastward whether the line runs farther along x than along z, so that its stations count
///   toward the east and not toward the south
/// @param curved whether part of the layer was left out because it leaves the straight line
record Straight(Position from, Position to, boolean eastward, boolean curved) {
  /// The fewest slices of a stretch that a curved layer is read from.
  static final int LEAST_STRETCH = 12;

  /// The share of the slices that one straight line has to take for the layer to be straight.
  private static final int STRAIGHT_PERCENT = 90;

  /// Twice the most that the middle of a slice may lie from the line.
  private static final double MOST_OFF = 2.0;

  /// The line of a layer, or null when the layer is curved and no straight stretch of it is long
  /// enough.
  static Straight of(NavigableSet<Position> layer) {
    boolean eastward = spread(layer, true) >= spread(layer, false);
    var slices = new TreeMap<Long, long[]>();
    for (Position at : layer) {
      long u = eastward ? at.x() : at.z();
      long v = eastward ? at.z() : at.x();
      long[] held = slices.computeIfAbsent(u, key -> new long[] {v, v});
      held[0] = Math.min(held[0], v);
      held[1] = Math.max(held[1], v);
    }
    var us = new ArrayList<>(slices.keySet());
    var middles = new ArrayList<Long>();
    slices.values().forEach(held -> middles.add(held[0] + held[1]));

    int[] stretch = longest(us, middles);
    int length = stretch[1] - stretch[0] + 1;
    boolean curved = length * 100 < us.size() * STRAIGHT_PERCENT;
    if (curved && length < LEAST_STRETCH) {
      return null;
    }
    int first = curved ? stretch[0] : 0;
    int last = curved ? stretch[1] : us.size() - 1;
    double[] line = fit(us, middles, stretch[0], stretch[1]);
    return new Straight(
        end(us.get(first), line, eastward), end(us.get(last), line, eastward), eastward, curved);
  }

  private static Position end(long u, double[] line, boolean eastward) {
    long v = Math.floorDiv(Math.round(line[0] + line[1] * u), 2L);
    return eastward ? new Position(u, 0, v) : new Position(v, 0, u);
  }

  private static double spread(NavigableSet<Position> layer, boolean alongX) {
    double sum = 0;
    double squares = 0;
    for (Position at : layer) {
      double value = alongX ? at.x() : at.z();
      sum += value;
      squares += value * value;
    }
    return squares - sum * sum / layer.size();
  }

  /// The first and last slice of the longest run whose middles stay near one line.
  private static int[] longest(List<Long> us, List<Long> middles) {
    int[] best = {0, 0};
    int start = 0;
    for (int end = 1; end < us.size(); end++) {
      while (start < end && !near(us, middles, start, end)) {
        start++;
      }
      if (end - start > best[1] - best[0]) {
        best = new int[] {start, end};
      }
    }
    return best;
  }

  private static boolean near(List<Long> us, List<Long> middles, int start, int end) {
    double[] line = fit(us, middles, start, end);
    for (int i = start; i <= end; i++) {
      if (Math.abs(middles.get(i) - line[0] - line[1] * us.get(i)) > MOST_OFF) {
        return false;
      }
    }
    return true;
  }

  /// The least squares line of the middles over the slices, as its value at 0 and its slope.
  private static double[] fit(List<Long> us, List<Long> middles, int start, int end) {
    double count = end - start + 1.0;
    double sumU = 0;
    double sumV = 0;
    for (int i = start; i <= end; i++) {
      sumU += us.get(i);
      sumV += middles.get(i);
    }
    double meanU = sumU / count;
    double meanV = sumV / count;
    double with = 0;
    double own = 0;
    for (int i = start; i <= end; i++) {
      with += (us.get(i) - meanU) * (middles.get(i) - meanV);
      own += (us.get(i) - meanU) * (us.get(i) - meanU);
    }
    double slope = own == 0 ? 0 : with / own;
    return new double[] {meanV - slope * meanU, slope};
  }
}
