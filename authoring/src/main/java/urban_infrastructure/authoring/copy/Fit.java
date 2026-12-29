package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.List;
import java.util.NavigableSet;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.authoring.Places;

/// Reads the places of a brace's lines as a spacing where one lays them all and no line that would
/// show besides, and else as one fraction each.
final class Fit {
  /// The longest spacing that is looked for.
  private static final int MOST_EVERY = 64;

  /// The most places that are left out at the ends.
  private static final int MOST_START = 3;

  private Fit() {}

  /// The places of lines that start at some stations and end `over` stations further on.
  ///
  /// @param seen the stations of the structure at which lines were seen to start
  /// @param stretch the first and last station that both ends run at
  /// @param over how far along the line each line ends
  /// @param length the number of the structure's last station
  /// @param hidden whether a line from one station to another would not show
  static List<Bracing.Places> of(
      NavigableSet<Integer> seen,
      int[] stretch,
      int over,
      int length,
      BiPredicate<Integer, Integer> hidden) {
    Bracing.Places spaced = spaced(seen, stretch, over, hidden);
    if (spaced != null) {
      return List.of(spaced);
    }
    var once = new ArrayList<Bracing.Places>();
    for (int station : seen) {
      once.add(new Bracing.Places.Once(new Fraction(station, length), new Fraction(over, length)));
    }
    return once;
  }

  private static Bracing.@Nullable Places spaced(
      NavigableSet<Integer> seen, int[] stretch, int over, BiPredicate<Integer, Integer> hidden) {
    int span = stretch[1] - stretch[0];
    if (seen.size() < 2 || span <= 0) {
      return null;
    }
    for (int start = 0; start <= MOST_START; start++) {
      Bracing.Places.Spaced best = null;
      long off = Long.MAX_VALUE;
      for (int every = 1; every <= Math.min(MOST_EVERY, span); every++) {
        var places = Places.even(span, every, 1);
        long bays = places.size() - 1L;
        if (!lays(places, stretch, start, over, seen, hidden)) {
          continue;
        }
        long away = Math.abs(every * bays - span);
        if (away < off) {
          off = away;
          best = new Bracing.Places.Spaced(every, false, start, new Fraction(over * bays, span));
        }
      }
      if (best != null) {
        return best;
      }
    }
    return null;
  }

  /// Whether a spacing lays a line at every station seen, and none other that would show.
  private static boolean lays(
      List<Long> places,
      int[] stretch,
      int start,
      int over,
      NavigableSet<Integer> seen,
      BiPredicate<Integer, Integer> hidden) {
    var laid = new TreeSet<Integer>();
    for (int k = start; k < places.size() - start; k++) {
      int from = stretch[0] + Math.toIntExact(places.get(k));
      int to = from + over;
      if (to < stretch[0] || to > stretch[1]) {
        continue;
      }
      laid.add(from);
      if (!seen.contains(from) && !hidden.test(from, to)) {
        return false;
      }
    }
    return laid.containsAll(seen);
  }
}
