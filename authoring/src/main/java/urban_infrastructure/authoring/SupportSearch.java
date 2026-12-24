package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.TreeMap;

/// The exact search for where the supports stand, among the places each of them can take. It places
/// them in the order of the stations they end up at, and keeps, for each way the ones so far can
/// end, the best way to get there.
///
/// Stations here count from the start of the structure.
final class SupportSearch {
  /// One support to place.
  ///
  /// @param wanted the first station it is wanted at
  /// @param least the closest it may come to the one before it in its row, 0 for a support that
  ///   does not repeat
  /// @param places the first stations it can stand at, in order
  record Slot(int wanted, int thick, long least, List<Integer> places) {
    Slot {
      places = List.copyOf(places);
    }
  }

  /// One way to place the supports so far.
  ///
  /// @param total how far they have moved in all
  /// @param toward how much closer to the middle their moves have brought them
  private record Way(long total, long toward, Way before, int row, int place) {}

  private final int length;
  private final int startAbutment;
  private final int endAbutment;
  private final OptionalLong span;

  /// @param length the number of the structure's last station
  /// @param span the most stations between two neighbors, or empty for no limit
  SupportSearch(int length, int startAbutment, int endAbutment, OptionalLong span) {
    this.length = length;
    this.startAbutment = startAbutment;
    this.endAbutment = endAbutment;
    this.span = span;
  }

  /// The first station of each support of the best layout, row by row, or empty when there is no
  /// layout. Supports that mirror themselves get the best layout that mirrors itself, where there
  /// is one. The best has the smallest total move, then the smallest largest move, then the moves
  /// that lead toward the middle, then the earlier stations.
  ///
  /// @param rows the supports of each row, in the order of their wanted places
  Optional<List<int[]>> layout(List<List<Slot>> rows) {
    if (mirrored(rows)) {
      Optional<List<int[]>> both = best(halves(rows), rows);
      if (both.isPresent()) {
        return both;
      }
    }
    return best(rows, null);
  }

  /// The least largest move with which the total stays the smallest, and the layout with it.
  ///
  /// @param placed the supports the search places
  /// @param mirrorOf the whole rows when `placed` is their first halves, else null
  private Optional<List<int[]>> best(List<List<Slot>> placed, List<List<Slot>> mirrorOf) {
    Optional<Way> widest = run(placed, mirrorOf, Integer.MAX_VALUE);
    if (widest.isEmpty()) {
      return Optional.empty();
    }
    long total = widest.get().total();
    int low = 0;
    int high = largestMove(placed, places(widest.get(), placed));
    while (low < high) {
      int middle = low + (high - low) / 2;
      Optional<Way> found = run(placed, mirrorOf, middle);
      if (found.isPresent() && found.get().total() == total) {
        high = middle;
      } else {
        low = middle + 1;
      }
    }
    List<int[]> found = places(run(placed, mirrorOf, high).orElseThrow(), placed);
    return Optional.of(mirrorOf == null ? found : whole(found, mirrorOf));
  }

  private static int largestMove(List<List<Slot>> rows, List<int[]> places) {
    int most = 0;
    for (int row = 0; row < rows.size(); row++) {
      for (int i = 0; i < places.get(row).length; i++) {
        most = Math.max(most, Math.abs(places.get(row)[i] - rows.get(row).get(i).wanted()));
      }
    }
    return most;
  }

  private static List<int[]> places(Way way, List<List<Slot>> rows) {
    var places = new ArrayList<int[]>();
    var left = new int[rows.size()];
    for (int row = 0; row < rows.size(); row++) {
      left[row] = rows.get(row).size();
      places.add(new int[left[row]]);
    }
    for (Way at = way; at.before() != null; at = at.before()) {
      places.get(at.row())[--left[at.row()]] = at.place();
    }
    return places;
  }

  private int mirror(Slot slot, int place) {
    return length + 1 - slot.thick() - place;
  }

  /// Whether the supports and what they can take are the same seen from either end.
  private boolean mirrored(List<List<Slot>> rows) {
    if (startAbutment != endAbutment) {
      return false;
    }
    for (List<Slot> row : rows) {
      for (int i = 0; i < row.size(); i++) {
        Slot one = row.get(i);
        Slot other = row.get(row.size() - 1 - i);
        boolean alike =
            one.thick() == other.thick()
                && one.least() == other.least()
                && mirror(one, one.wanted()) == other.wanted()
                && one.places().size() == other.places().size()
                && one.places().stream()
                    .allMatch(place -> other.places().contains(mirror(one, place)));
        if (!alike) {
          return false;
        }
      }
    }
    return true;
  }

  /// The first half of each row. A support in the middle of an odd row can only take the place that
  /// is its own mirror image.
  private List<List<Slot>> halves(List<List<Slot>> rows) {
    var halves = new ArrayList<List<Slot>>();
    for (List<Slot> row : rows) {
      var half = new ArrayList<Slot>(row.subList(0, row.size() / 2));
      if (row.size() % 2 == 1) {
        Slot middle = row.get(row.size() / 2);
        List<Integer> own =
            middle.places().stream().filter(place -> mirror(middle, place) == place).toList();
        half.add(new Slot(middle.wanted(), middle.thick(), middle.least(), own));
      }
      halves.add(half);
    }
    return halves;
  }

  /// Both halves of each row.
  private List<int[]> whole(List<int[]> halves, List<List<Slot>> rows) {
    var whole = new ArrayList<int[]>();
    for (int row = 0; row < rows.size(); row++) {
      var places = new int[rows.get(row).size()];
      for (int i = 0; i < halves.get(row).length; i++) {
        int place = halves.get(row)[i];
        places[places.length - 1 - i] = mirror(rows.get(row).get(i), place);
        places[i] = place;
      }
      whole.add(places);
    }
    return whole;
  }

  /// The best way through the supports with no move larger than `bound`.
  private Optional<Way> run(List<List<Slot>> rows, List<List<Slot>> mirrorOf, int bound) {
    // For each way: the supports placed in each row and the place of the last of them, or -1, then
    // the latest place and the last station covered.
    Map<int[], Way> ways = new TreeMap<>(Arrays::compare);
    var start = new int[2 * rows.size() + 2];
    Arrays.fill(start, -1);
    for (int row = 0; row < rows.size(); row++) {
      start[2 * row] = 0;
    }
    start[start.length - 2] = 0;
    start[start.length - 1] = startAbutment - 1;
    ways.put(start, new Way(0, 0, null, -1, -1));

    int count = rows.stream().mapToInt(List::size).sum();
    for (int step = 0; step < count; step++) {
      Map<int[], Way> next = new TreeMap<>(Arrays::compare);
      for (Map.Entry<int[], Way> way : ways.entrySet()) {
        for (int row = 0; row < rows.size(); row++) {
          extend(next, way.getKey(), way.getValue(), rows.get(row), row, bound);
        }
      }
      ways = next;
    }

    Way found = null;
    for (Map.Entry<int[], Way> way : ways.entrySet()) {
      int[] key = way.getKey();
      if (mirrorOf == null ? reachesEnd(key) : joins(key, mirrorOf)) {
        found = found == null ? way.getValue() : better(found, way.getValue());
      }
    }
    return Optional.ofNullable(found);
  }

  /// Adds the next support of a row to a way, at each place it can take.
  private void extend(
      Map<int[], Way> next, int[] key, Way way, List<Slot> slots, int row, int bound) {
    int placed = key[2 * row];
    if (placed == slots.size()) {
      return;
    }
    Slot slot = slots.get(placed);
    int latest = key[key.length - 2];
    int covered = key[key.length - 1];
    for (int place : slot.places()) {
      long move = Math.abs(place - slot.wanted());
      boolean early = place < latest;
      // The gap before a support that stands in the end abutment ends where the abutment begins.
      int ends = Math.min(place, length + 1 - endAbutment);
      boolean apart = span.isPresent() && ends - covered - 1 > span.getAsLong();
      boolean close = placed > 0 && close(slots.get(placed - 1), key[2 * row + 1], slot, place);
      if (move > bound || early || apart || close) {
        continue;
      }
      int[] reached = key.clone();
      reached[2 * row] = placed + 1;
      reached[2 * row + 1] = place;
      reached[key.length - 2] = place;
      reached[key.length - 1] = Math.max(covered, place + slot.thick() - 1);
      var longer = new Way(way.total() + move, way.toward() + toward(slot, place), way, row, place);
      next.merge(reached, longer, SupportSearch::better);
    }
  }

  /// Whether two neighbors of a row come closer than `least`, middle to middle. They never have to
  /// stand farther apart than where they are wanted.
  private boolean close(Slot before, int beforePlace, Slot slot, int place) {
    long floor = Math.max(1, Math.min(slot.least(), apart(before, before.wanted(), slot)));
    return Places.middle(place, slot.thick(), length)
            - Places.middle(beforePlace, before.thick(), length)
        < floor;
  }

  private long apart(Slot before, int beforePlace, Slot slot) {
    return Places.middle(slot.wanted(), slot.thick(), length)
        - Places.middle(beforePlace, before.thick(), length);
  }

  /// How much closer to the middle of the structure a place is than the wanted one, in half
  /// stations.
  private long toward(Slot slot, int place) {
    long middle = length + 1 - slot.thick();
    return Math.abs(2L * slot.wanted() - middle) - Math.abs(2L * place - middle);
  }

  /// The better of two ways, the first when neither is.
  private static Way better(Way first, Way second) {
    boolean shorter = second.total() < first.total();
    boolean inward = second.total() == first.total() && second.toward() > first.toward();
    return shorter || inward ? second : first;
  }

  private boolean reachesEnd(int[] key) {
    long gap = length + 1L - endAbutment - key[key.length - 1] - 1;
    return span.isEmpty() || gap <= span.getAsLong();
  }

  /// Whether the first halves and their mirror images keep `least` and the span across the middle.
  /// The support in the middle of an odd row was checked against the one before it already.
  private boolean joins(int[] key, List<List<Slot>> rows) {
    for (int row = 0; row < rows.size(); row++) {
      int count = rows.get(row).size();
      int half = count / 2;
      if (count % 2 == 1 || count == 0) {
        continue;
      }
      Slot last = rows.get(row).get(half - 1);
      Slot first = rows.get(row).get(half);
      int place = key[2 * row + 1];
      if (close(last, place, first, mirror(last, place))) {
        return false;
      }
    }
    // The covered stations of the first halves end at `covered`, so those of their mirror images
    // start at length - covered.
    long gap = length - 2L * key[key.length - 1] - 1;
    return span.isEmpty() || gap <= span.getAsLong();
  }
}
