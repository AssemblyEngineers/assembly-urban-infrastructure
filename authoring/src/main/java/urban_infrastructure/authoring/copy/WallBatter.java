package urban_infrastructure.authoring.copy;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/// The simplest fraction that gives the observed steps. For an irregular wall minimize the number
/// of blocks by which the proposed rows differ, breaking ties by denominator and numerator.
final class WallBatter {
  private WallBatter() {}

  /// Read one side of the body. Ignore a return and a buttress where they are wider than the usual
  /// face. A row with no body at that depth is no evidence of a batter.
  static String of(
      List<WallProfile> profiles,
      int sign,
      boolean coping,
      int deep,
      int returns,
      int thick,
      Runnable watch) {
    var rows = new TreeMap<Integer, Map<Integer, Integer>>();
    for (int i = 0; i < profiles.size(); i++) {
      if (sign < 0 && returns > 0 && (i < thick || i >= profiles.size() - thick)) {
        continue;
      }
      var profile = profiles.get(i);
      int top = profile.top(coping);
      for (int y = top; y >= profile.bottom(0) + deep; y--) {
        int out = profile.reach(sign, y);
        rows.computeIfAbsent(top - y, key -> new TreeMap<>()).merge(out, 1, Integer::sum);
      }
    }
    var steps = new TreeMap<Integer, Integer>();
    rows.forEach((depth, counts) ->
        steps.put(
            depth,
            counts.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey()));
    return fit(steps, watch);
  }

  /// Try the fractions in order of simplicity. If an exact fit exists, the highest lower bound from
  /// a row is a fit with denominator no greater than the greatest depth.
  private static String fit(TreeMap<Integer, Integer> steps, Runnable watch) {
    long best = Long.MAX_VALUE;
    String answer = "0";
    int limit = steps.isEmpty() ? 1 : Math.max(1, steps.lastKey());
    for (int den = 1; den <= limit; den++) {
      watch.run();
      for (int num = 0; num <= den; num++) {
        long error = 0;
        for (var row : steps.entrySet()) {
          error += Math.abs(row.getKey() * num / den - row.getValue());
          if (error >= best) {
            break;
          }
        }
        if (error < best) {
          best = error;
          answer = den == 1 ? Integer.toString(num) : num + "/" + den;
          if (error == 0) {
            return answer;
          }
        }
      }
    }
    return answer;
  }
}
