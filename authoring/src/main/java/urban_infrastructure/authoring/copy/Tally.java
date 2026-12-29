package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.List;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/// Counting what occurs most often.
final class Tally {
  private Tally() {}

  /// The value that occurs most often, the least of those that occur as often. There has to be a
  /// value.
  static <V extends Comparable<? super V>> V most(List<V> values) {
    return requireNonNull(mostOrNone(values));
  }

  /// The same for values of which there may be none.
  static <V extends Comparable<? super V>> @Nullable V mostOrNone(List<V> values) {
    var counts = new TreeMap<V, Integer>();
    values.forEach(value -> counts.merge(value, 1, Integer::sum));
    V best = null;
    int most = 0;
    for (var entry : counts.entrySet()) {
      if (entry.getValue() > most) {
        most = entry.getValue();
        best = entry.getKey();
      }
    }
    return best;
  }
}
