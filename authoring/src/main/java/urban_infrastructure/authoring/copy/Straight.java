package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.List;
import java.util.NavigableSet;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// The line along x or z through the middle of a layer that can be walked. The layer is cut into
/// slices across the axis it runs farther along, and the line is the middle of the two edges that
/// most slices have. A slice leaves the line where both its edges lie to the same side of those, as
/// on a slant or a bend, or where it reaches to one side by more than the deck is wide, as at a
/// turn.
///
/// @param from the first cell of the line, at the height of no station
/// @param to the last cell of the line
/// @param eastward whether the line runs farther along x than along z, so that its stations count
///   toward the east and not toward the south
/// @param curved whether part of the layer was left out because it leaves the line
record Straight(Position from, Position to, boolean eastward, boolean curved) {
  /// The fewest slices of a stretch that a layer which leaves its line is read from.
  static final int LEAST_STRETCH = 12;

  /// The most slices in a row that can leave the line and come back to it within one stretch.
  private static final int MOST_ASIDE = 3;

  /// The outermost columns of one slice.
  private record Edges(long low, long high) implements Comparable<Edges> {
    boolean leaves(Edges line) {
      boolean shifted = (low - line.low) * (high - line.high) > 0;
      long past = Math.max(line.low - low, high - line.high);
      return shifted || past > line.high - line.low + 1;
    }

    @Override
    public int compareTo(Edges other) {
      int lows = Long.compare(low, other.low);
      return lows != 0 ? lows : Long.compare(high, other.high);
    }
  }

  /// The line of a layer, or null when the layer leaves it and no stretch along x or z is long
  /// enough.
  static @Nullable Straight of(NavigableSet<Position> layer) {
    boolean eastward = spread(layer, true) >= spread(layer, false);
    var slices = new TreeMap<Long, Edges>();
    for (Position at : layer) {
      long u = eastward ? at.x() : at.z();
      long v = eastward ? at.z() : at.x();
      slices.merge(
          u,
          new Edges(v, v),
          (held, next) -> new Edges(Math.min(held.low, next.low), Math.max(held.high, next.high)));
    }
    var edges = new ArrayList<>(slices.values());
    Edges line = Tally.most(edges);

    int[] stretch = stretch(edges, line);
    boolean curved = stretch[1] - stretch[0] + 1 < edges.size();
    if (curved && stretch[1] - stretch[0] + 1 < LEAST_STRETCH) {
      return null;
    }
    var us = new ArrayList<>(slices.keySet());
    long middle = Math.floorDiv(line.low + line.high, 2);
    return new Straight(
        end(us.get(stretch[0]), middle, eastward),
        end(us.get(stretch[1]), middle, eastward),
        eastward,
        curved);
  }

  private static Position end(long u, long v, boolean eastward) {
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

  /// The first and last slice of the longest stretch that does not leave the line for more than a
  /// few slices. An end of it where the line is left is drawn back to a slice with the line's own
  /// edges.
  private static int[] stretch(List<Edges> edges, Edges line) {
    var gone = gone(edges, line);
    int[] best = {0, -1};
    int start = 0;
    for (int i = 0; i <= edges.size(); i++) {
      if (i == edges.size() || gone[i]) {
        if (i - 1 - start > best[1] - best[0]) {
          best = new int[] {start, i - 1};
        }
        start = i + 1;
      }
    }
    int first = best[0];
    int last = best[1];
    while (first <= last && edges.get(first).leaves(line)) {
      first++;
    }
    while (last >= first && edges.get(last).leaves(line)) {
      last--;
    }
    while (first > 0 && first <= last && !edges.get(first).equals(line)) {
      first++;
    }
    while (last < edges.size() - 1 && last >= first && !edges.get(last).equals(line)) {
      last--;
    }
    return new int[] {first, last};
  }

  /// The slices that are of a run too long to be something on the deck.
  private static boolean[] gone(List<Edges> edges, Edges line) {
    var gone = new boolean[edges.size()];
    int run = 0;
    for (int i = 0; i < edges.size(); i++) {
      run = edges.get(i).leaves(line) ? run + 1 : 0;
      if (run > MOST_ASIDE) {
        java.util.Arrays.fill(gone, i + 1 - run, i + 1, true);
      }
    }
    return gone;
  }
}
