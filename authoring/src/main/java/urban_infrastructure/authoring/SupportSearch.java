package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;

/// The exact search for where the supports stand, among the places each of them can take. It places
/// them in the order of the stations they end up at, and keeps, for each way the ones so far can
/// end, the best way to get there.
///
/// Two ways end alike when what comes after them cannot tell them apart, so a way keeps only that:
/// for each row how many of its supports are placed, and the place of the last of them for as long
/// as `least` can still reach it, then the latest place and the last station covered. A way is
/// dropped as soon as some row has a support that can no longer be placed. Of rows that have the
/// same supports, the earlier stays ahead, and of single supports the one wanted earlier goes first
/// wherever the two could change places. Both lose no layout that another does not equal.
///
/// Cost: with `w` places for each support, `r` rows that repeat and `n` supports, the search takes
/// `O(n * w^2 * (least + 1)^(r - 1))` steps for rows that repeat alone. Where a support is longer
/// than its row's `least`, ways with the same places also differ in how far they cover, which
/// multiplies the steps by up to that length. Rows that stand once add nothing where each can
/// change places with its neighbors. Where their places differ so that they cannot, the ways can
/// double with each row whose places overlap the others', and only the number of such rows at one
/// spot bounds them.
///
/// Stations here count from the start of the structure.
final class SupportSearch {
  /// One support to place.
  ///
  /// @param wanted the first station it is wanted at
  /// @param least the closest it may come to the one before it in its row, 0 for a support that
  ///   does not repeat
  /// @param places the first stations it can stand at, in order
  /// @param kind the same for two rows that are built alike, so that one can stand for the other
  ///   seen from the other end
  record Slot(int wanted, int thick, long least, List<Integer> places, int kind) {
    Slot {
      places = List.copyOf(places);
    }
  }

  /// One way to place the supports so far.
  ///
  /// @param total how far they have moved in all
  /// @param toward how much closer to the middle their moves have brought them
  private record Way(long total, long toward, @Nullable Way before, int row, int place) {}

  /// One run of the search.
  ///
  /// @param rows the supports it places
  /// @param mate for each row, the row that mirrors it, when the two share the supports of one of
  ///   them between their first halves, else -1
  /// @param ahead for each row, an earlier row with the same supports, which stays ahead of it,
  ///   else -1
  /// @param whole the rows whose first halves `rows` holds, or null when `rows` is all of them
  /// @param lacking for two single rows, what [#lacking] found, plus 2, or 0 before it was asked
  private record Pass(
      List<List<Slot>> rows,
      int[] mate,
      int[] ahead,
      @Nullable List<List<Slot>> whole,
      int[][] lacking) {
    Pass(List<List<Slot>> rows, int[] mate, int[] ahead, @Nullable List<List<Slot>> whole) {
      this(rows, mate, ahead, whole, new int[rows.size()][rows.size()]);
    }

    int count() {
      int count = 0;
      for (int row = 0; row < rows.size(); row++) {
        if (mate[row] < 0 || mate[row] > row) {
          count += rows.get(row).size();
        }
      }
      return count;
    }
  }

  /// An order of the rows that does not depend on the order they came in. Rows that it leaves apart
  /// are the same to the search.
  private static final Comparator<Slot> SLOTS =
      Comparator.comparingInt(Slot::wanted)
          .thenComparingInt(Slot::thick)
          .thenComparingLong(Slot::least)
          .thenComparingInt(Slot::kind)
          .thenComparing(slot -> slot.places().toString());

  private final int length;
  private final int startAbutment;
  private final int endAbutment;
  private final OptionalLong span;

  /// The stations at which the deck lies on ground, which holds it there as a support does.
  private final BitSet lies;

  /// @param length the number of the structure's last station
  /// @param startAbutment the stations of the abutment at the first station, 0 where that end has
  ///   none and what hangs over it is no span
  /// @param endAbutment the same at the last station
  /// @param span the most stations between two neighbors, or empty for no limit
  SupportSearch(int length, int startAbutment, int endAbutment, OptionalLong span) {
    this(length, startAbutment, endAbutment, span, new BitSet());
  }

  /// @param lies the stations at which the deck lies on ground
  SupportSearch(int length, int startAbutment, int endAbutment, OptionalLong span, BitSet lies) {
    this.lies = (BitSet) lies.clone();
    this.length = length;
    this.startAbutment = startAbutment;
    this.endAbutment = endAbutment;
    this.span = span;
  }

  /// The first station of each support of the best layout, row by row, or empty when there is no
  /// layout. Where the rows mirror themselves or one another, it is the best layout that mirrors
  /// itself, if there is one. The best has the smallest total move, then the smallest largest move,
  /// then the moves that lead toward the middle, then the earlier stations.
  ///
  /// @param rows the supports of each row, in the order of their wanted places
  Optional<List<int[]>> layout(List<List<Slot>> rows) {
    Optional<List<int[]>> mirrored = mirrored(rows);
    return mirrored.isPresent() ? mirrored : plain(rows);
  }

  /// The best layout that mirrors itself, empty when the rows do not or there is none.
  Optional<List<int[]>> mirrored(List<List<Slot>> rows) {
    return ordered(
        rows, sorted -> partners(sorted).flatMap(partner -> best(halves(sorted, partner))));
  }

  /// The best layout, whether or not it mirrors itself.
  Optional<List<int[]>> plain(List<List<Slot>> rows) {
    return ordered(rows, sorted -> best(all(sorted)));
  }

  /// Searches the rows in the order of what they are, so that the order they came in decides
  /// nothing, and gives the places back row by row as they came.
  private static Optional<List<int[]>> ordered(
      List<List<Slot>> rows, Function<List<List<Slot>>, Optional<List<int[]>>> search) {
    List<Integer> order =
        IntStream.range(0, rows.size())
            .boxed()
            .sorted((one, other) -> compare(rows.get(one), rows.get(other)))
            .toList();
    return search
        .apply(order.stream().map(rows::get).toList())
        .map(found -> {
          var places = new int[order.size()][];
          for (int i = 0; i < order.size(); i++) {
            places[order.get(i)] = found.get(i);
          }
          return List.of(places);
        });
  }

  private static int compare(List<Slot> one, List<Slot> other) {
    for (int i = 0; i < Math.min(one.size(), other.size()); i++) {
      int order = SLOTS.compare(one.get(i), other.get(i));
      if (order != 0) {
        return order;
      }
    }
    return Integer.compare(one.size(), other.size());
  }

  /// Some layout, the one with the smallest total move, or empty when there is none. It is found in
  /// one run of the search.
  Optional<List<int[]>> any(List<List<Slot>> rows) {
    Pass pass = all(rows);
    return run(pass, Integer.MAX_VALUE).map(way -> places(way, pass));
  }

  /// The row that mirrors each row, itself for one that mirrors itself alone, or empty when the
  /// rows are not the same seen from either end. Rows with the same supports that mirror themselves
  /// are taken two at a time, so that one can move one way and the other the other.
  Optional<int[]> partners(List<List<Slot>> rows) {
    if (startAbutment != endAbutment
        || lies.stream().anyMatch(station -> !lies.get(length - station))) {
      return Optional.empty();
    }
    var partner = new int[rows.size()];
    Arrays.fill(partner, -1);
    for (int row = 0; row < rows.size(); row++) {
      if (partner[row] >= 0) {
        continue;
      }
      int other = row + 1;
      while (other < rows.size()
          && !(partner[other] < 0 && mirrors(rows.get(row), rows.get(other)))) {
        other++;
      }
      if (other < rows.size()) {
        partner[row] = other;
        partner[other] = row;
      } else if (mirrors(rows.get(row), rows.get(row))) {
        partner[row] = row;
      } else {
        return Optional.empty();
      }
    }
    return Optional.of(partner);
  }

  private int mirror(Slot slot, int place) {
    return length + 1 - slot.thick() - place;
  }

  /// Whether one row is the other seen from the other end.
  private boolean mirrors(List<Slot> row, List<Slot> other) {
    if (row.size() != other.size()) {
      return false;
    }
    for (int i = 0; i < row.size(); i++) {
      Slot one = row.get(i);
      Slot two = other.get(row.size() - 1 - i);
      boolean alike =
          one.kind() == two.kind()
              && one.thick() == two.thick()
              && one.least() == two.least()
              && mirror(one, one.wanted()) == two.wanted()
              && one.places().size() == two.places().size()
              && one.places().stream().allMatch(place -> has(two, mirror(one, place)));
      if (!alike) {
        return false;
      }
    }
    return true;
  }

  private Pass all(List<List<Slot>> rows) {
    var mate = new int[rows.size()];
    Arrays.fill(mate, -1);
    var ahead = new int[rows.size()];
    for (int row = 0; row < rows.size(); row++) {
      ahead[row] = rows.subList(0, row).lastIndexOf(rows.get(row));
    }
    return new Pass(rows, mate, ahead, null);
  }

  /// What the search places for a layout that mirrors itself: of a row that mirrors itself alone,
  /// its first half, and of two rows that mirror each other, as many supports of the two together
  /// as one of them has. All of them stand before the middle or on it.
  private Pass halves(List<List<Slot>> rows, int[] partner) {
    var halves = new ArrayList<List<Slot>>();
    var mate = new int[rows.size()];
    var ahead = new int[rows.size()];
    for (int row = 0; row < rows.size(); row++) {
      List<Slot> whole = rows.get(row);
      boolean alone = partner[row] == row;
      mate[row] = alone ? -1 : partner[row];
      // Two rows with the same supports can always be read as the one ahead and its mirror image.
      boolean twins = !alone && partner[row] < row && whole.equals(rows.get(partner[row]));
      ahead[row] = twins ? partner[row] : -1;

      var half = new ArrayList<Slot>();
      for (int i = 0; i < (alone ? whole.size() / 2 : whole.size()); i++) {
        half.add(before(whole.get(i)));
      }
      if (alone && whole.size() % 2 == 1) {
        Slot middle = whole.get(whole.size() / 2);
        List<Integer> own =
            middle.places().stream().filter(place -> mirror(middle, place) == place).toList();
        half.add(at(middle, own));
      }
      halves.add(half);
    }
    return new Pass(halves, mate, ahead, rows);
  }

  /// A support held to the places before the middle or on it.
  private Slot before(Slot slot) {
    return at(slot, slot.places().stream().filter(place -> place <= mirror(slot, place)).toList());
  }

  private static Slot at(Slot slot, List<Integer> places) {
    return new Slot(slot.wanted(), slot.thick(), slot.least(), places, slot.kind());
  }

  /// The least largest move with which the total stays the smallest, and the layout with it.
  private Optional<List<int[]>> best(Pass pass) {
    Optional<Way> widest = run(pass, Integer.MAX_VALUE);
    if (widest.isEmpty()) {
      return Optional.empty();
    }
    long total = widest.get().total();
    int low = 0;
    int high = largestMove(widest.get(), pass);
    while (low < high) {
      int middle = low + (high - low) / 2;
      Optional<Way> found = run(pass, middle);
      if (found.isPresent() && found.get().total() == total) {
        high = middle;
      } else {
        low = middle + 1;
      }
    }
    return Optional.of(places(run(pass, high).orElseThrow(), pass));
  }

  private static int largestMove(Way way, Pass pass) {
    var left = new int[pass.rows().size()];
    for (Way at = way; at.before() != null; at = at.before()) {
      left[at.row()]++;
    }
    int most = 0;
    for (Way at = way; at.before() != null; at = at.before()) {
      int wanted = pass.rows().get(at.row()).get(--left[at.row()]).wanted();
      most = Math.max(most, Math.abs(at.place() - wanted));
    }
    return most;
  }

  /// The place of each support of each whole row.
  private List<int[]> places(Way way, Pass pass) {
    List<List<Slot>> rows = pass.rows();
    var taken = new ArrayList<List<Integer>>();
    rows.forEach(_ -> taken.add(new ArrayList<>()));
    for (Way at = way; at.before() != null; at = at.before()) {
      taken.get(at.row()).addFirst(at.place());
    }
    if (pass.whole() == null) {
      return taken.stream().map(row -> row.stream().mapToInt(Integer::intValue).toArray()).toList();
    }

    var whole = new ArrayList<int[]>();
    for (int row = 0; row < rows.size(); row++) {
      List<Slot> slots = pass.whole().get(row);
      var places = new int[slots.size()];
      int mate = pass.mate()[row] < 0 ? row : pass.mate()[row];
      for (int i = 0; i < taken.get(row).size(); i++) {
        places[i] = taken.get(row).get(i);
      }
      // The rest are the mirror images of what the row's mate, or the row itself, has before.
      for (int i = 0; i < taken.get(mate).size(); i++) {
        int last = places.length - 1 - i;
        places[last] = mirror(slots.get(last), taken.get(mate).get(i));
      }
      whole.add(places);
    }
    return whole;
  }

  /// The best way through the supports with no move larger than `bound`.
  private Optional<Way> run(Pass pass, int bound) {
    int rows = pass.rows().size();
    // For each way: the supports placed in each row and the place of the last of them, or -1 when
    // nothing that follows depends on it, then the latest place and the last station covered.
    Map<int[], Way> ways = new TreeMap<>(Arrays::compare);
    var start = new int[2 * rows + 2];
    for (int row = 0; row < rows; row++) {
      start[2 * row + 1] = -1;
    }
    start[start.length - 1] = startAbutment - 1;
    ways.put(start, new Way(0, 0, null, -1, -1));

    for (int step = 0; step < pass.count(); step++) {
      Map<int[], Way> next = new TreeMap<>(Arrays::compare);
      for (Map.Entry<int[], Way> way : ways.entrySet()) {
        for (int row = 0; row < rows; row++) {
          extend(next, way.getKey(), way.getValue(), pass, row, bound);
        }
      }
      ways = next;
    }

    Way found = null;
    for (Map.Entry<int[], Way> way : ways.entrySet()) {
      int[] key = way.getKey();
      if (pass.whole() == null ? reachesEnd(key) : meets(key)) {
        found = found == null ? way.getValue() : better(found, way.getValue(), pass);
      }
    }
    return Optional.ofNullable(found);
  }

  /// Whether a row of a way has all its supports, counting those of the row's mate.
  private static boolean done(int[] key, Pass pass, int row) {
    int mate = pass.mate()[row];
    int placed = key[2 * row] + (mate < 0 ? 0 : key[2 * mate]);
    return placed >= pass.rows().get(row).size();
  }

  /// Adds the next support of a row to a way, at each place it can take.
  private void extend(Map<int[], Way> next, int[] key, Way way, Pass pass, int row, int bound) {
    int placed = key[2 * row];
    int ahead = pass.ahead()[row];
    if (done(key, pass, row) || ahead >= 0 && key[2 * ahead] <= placed) {
      return;
    }
    List<Slot> slots = pass.rows().get(row);
    Slot slot = slots.get(placed);
    int latest = key[key.length - 2];
    int covered = key[key.length - 1];
    for (int place : slot.places()) {
      long move = Math.abs(place - slot.wanted());
      boolean early = place < latest;
      boolean apart = span.isPresent() && gap(covered, place) > span.getAsLong();
      boolean close = key[2 * row + 1] >= 0 && close(pass, row, placed, key[2 * row + 1], place);
      if (move > bound || early || apart || close || passes(key, pass, row, place)) {
        continue;
      }
      int[] reached = key.clone();
      reached[2 * row] = placed + 1;
      reached[2 * row + 1] = place;
      reached[key.length - 2] = place;
      reached[key.length - 1] = Math.max(covered, place + slot.thick() - 1);
      if (!joins(reached, pass, row) || !forget(reached, pass)) {
        continue;
      }
      var longer = new Way(way.total() + move, way.toward() + toward(slot, place), way, row, place);
      next.merge(reached, longer, (one, other) -> better(one, other, pass));
    }
  }

  /// The most stations in a row that nothing holds between what is covered and a support, or the
  /// end abutment where the support stands in it. What hangs before anything holds it, at an end
  /// without an abutment, is no span.
  private long gap(int covered, int place) {
    int from = open(covered) ? lies.nextSetBit(0) : covered;
    if (open(covered) && from < 0) {
      return 0;
    }
    return Places.longestUnheld(lies, from, (int) Math.min(place, length + 1L - endAbutment));
  }

  /// Whether nothing is held by an abutment or a support yet: the first end has no abutment and no
  /// support is placed.
  private boolean open(int covered) {
    return startAbutment == 0 && covered < 0;
  }

  /// Whether a single support would be placed here although another support could take the place
  /// and lose nothing. That is its mate, when the support is wanted past the middle and the two are
  /// halves, or a support wanted before it that could take this place and leave this one any place
  /// it may go to later. The layout with the two changed over covers the same stations and moves no
  /// more, so it is the one to find.
  private boolean passes(int[] key, Pass pass, int row, int place) {
    if (!single(pass, row)) {
      return false;
    }
    Slot slot = pass.rows().get(row).getFirst();
    int mate = pass.mate()[row];
    if (mate >= 0 && far(slot)) {
      return has(pass.rows().get(mate).getFirst(), place);
    }
    for (int other = 0; other < pass.rows().size(); other++) {
      if (other != row && yields(key, pass, row, other, place)) {
        return true;
      }
    }
    return false;
  }

  /// Whether a single support should leave a place to another row's, which is wanted before it.
  private boolean yields(int[] key, Pass pass, int row, int other, int place) {
    if (!single(pass, other) || done(key, pass, other) || key[2 * other] > 0) {
      return false;
    }
    Slot slot = pass.rows().get(row).getFirst();
    Slot first = pass.rows().get(other).getFirst();
    int theirs = pass.mate()[other];
    boolean before =
        first.wanted() < slot.wanted() || first.wanted() == slot.wanted() && other < row;
    return before
        && !(theirs >= 0 && far(first))
        && first.thick() == slot.thick()
        && has(first, place)
        && place > lacking(pass, row, other)
        && (theirs < 0 || place > lacking(pass, row, theirs));
  }

  /// Whether a support is wanted past the middle of the structure.
  private boolean far(Slot slot) {
    return mirror(slot, slot.wanted()) < slot.wanted();
  }

  /// The last place of one single row that another does not have, or -1 when it has them all. A row
  /// can take each place of the other past it.
  private static int lacking(Pass pass, int row, int other) {
    int[] found = pass.lacking()[row];
    if (found[other] == 0) {
      Slot slot = pass.rows().get(row).getFirst();
      List<Integer> places = pass.rows().get(other).getFirst().places();
      int last = places.size() - 1;
      while (last >= 0 && has(slot, places.get(last))) {
        last--;
      }
      found[other] = (last < 0 ? -1 : places.get(last)) + 2;
    }
    return found[other] - 2;
  }

  private static boolean has(Slot slot, int place) {
    return Collections.binarySearch(slot.places(), place) >= 0;
  }

  /// Whether a row has one support in all, so that nothing but the span ties it to another place.
  private static boolean single(Pass pass, int row) {
    return (pass.whole() == null ? pass.rows() : pass.whole()).get(row).size() == 1;
  }

  /// Whether two neighbors of a half, or their mirror images, come closer than `least`. The two
  /// differ where an even support stands at the exact middle.
  private boolean close(Pass pass, int row, int placed, int before, int place) {
    List<Slot> slots = pass.rows().get(row);
    Slot slot = slots.get(placed);
    if (close(slots.get(placed - 1), before, slot, place)) {
      return true;
    }
    if (pass.whole() == null) {
      return false;
    }
    List<Slot> turned = pass.whole().get(mateOf(pass, row));
    Slot first = turned.get(turned.size() - 1 - placed);
    Slot second = turned.get(turned.size() - placed);
    return close(first, mirror(first, place), second, mirror(second, before));
  }

  private static int mateOf(Pass pass, int row) {
    return pass.mate()[row] < 0 ? row : pass.mate()[row];
  }

  /// Whether the support just placed, when it is the last of two halves, keeps `least` from the
  /// mirror images that follow: in its own row and in its mate's.
  private boolean joins(int[] key, Pass pass, int row) {
    if (pass.whole() == null || !done(key, pass, row)) {
      return true;
    }
    int mate = mateOf(pass, row);
    return join(key, pass, row, mate) && join(key, pass, mate, row);
  }

  private boolean join(int[] key, Pass pass, int row, int mate) {
    int mine = key[2 * row];
    int theirs = key[2 * mate];
    List<Slot> slots = requireNonNull(pass.whole()).get(row);
    // With nothing to mirror, and at the middle support of an odd row, nothing is left to join.
    boolean odd = mate == row && slots.size() % 2 == 1;
    if (odd || mine == 0 || theirs == 0 || key[2 * row + 1] < 0 || key[2 * mate + 1] < 0) {
      return true;
    }
    Slot after = slots.get(mine);
    return !close(slots.get(mine - 1), key[2 * row + 1], after, mirror(after, key[2 * mate + 1]));
  }

  /// Drops from a way what nothing that follows depends on, and says whether every row can still be
  /// filled.
  private boolean forget(int[] key, Pass pass) {
    int latest = key[key.length - 2];
    for (int row = 0; row < pass.rows().size(); row++) {
      if (done(key, pass, row)) {
        key[2 * row + 1] = -1;
      } else if (key[2 * row + 1] >= 0 && passed(key, pass, row, latest)) {
        key[2 * row + 1] = -1;
      }
    }

    for (int row = 0; row < pass.rows().size(); row++) {
      int mate = pass.mate()[row];
      if (!done(key, pass, row)
          && !fits(key, pass, row, latest)
          && (mate < 0 || !fits(key, pass, mate, latest))) {
        return false;
      }
    }
    return true;
  }

  /// Whether the last support of a row is so far behind that `least` no longer reaches it. `least`
  /// is at least the gap that any two neighbors are held to.
  private boolean passed(int[] key, Pass pass, int row, int latest) {
    List<Slot> slots = pass.rows().get(row);
    Slot slot = slots.get(Math.min(key[2 * row], slots.size() - 1));
    return Places.middle(latest, slot.thick(), length)
            - Places.middle(key[2 * row + 1], slot.thick(), length)
        > Math.max(1, slot.least());
  }

  /// Whether the next support of a row has a place left.
  private boolean fits(int[] key, Pass pass, int row, int latest) {
    List<Slot> slots = pass.rows().get(row);
    int placed = key[2 * row];
    if (placed >= slots.size() || slots.get(placed).places().isEmpty()) {
      return false;
    }
    Slot slot = slots.get(placed);
    int farthest = slot.places().getLast();
    int last = key[2 * row + 1];
    return farthest >= latest && (last < 0 || !close(slots.get(placed - 1), last, slot, farthest));
  }

  /// Whether two neighbors of a row come closer than `least`, middle to middle. They never have to
  /// stand farther apart than where they are wanted.
  private boolean close(Slot before, int beforePlace, Slot slot, int place) {
    long wanted =
        Places.middle(slot.wanted(), slot.thick(), length)
            - Places.middle(before.wanted(), before.thick(), length);
    long floor = Math.max(1, Math.min(slot.least(), wanted));
    return Places.middle(place, slot.thick(), length)
            - Places.middle(beforePlace, before.thick(), length)
        < floor;
  }

  /// How much closer to the middle of the structure a place is than the wanted one, in half
  /// stations.
  private long toward(Slot slot, int place) {
    long middle = length + 1 - slot.thick();
    return Math.abs(2L * slot.wanted() - middle) - Math.abs(2L * place - middle);
  }

  /// The better of two ways that have placed as many supports: the smaller total move, then moves
  /// that lead more toward the middle, then the earlier stations. The first when neither is.
  private Way better(Way first, Way second, Pass pass) {
    if (second.total() != first.total()) {
      return second.total() < first.total() ? second : first;
    }
    if (second.toward() != first.toward()) {
      return second.toward() > first.toward() ? second : first;
    }
    return earlier(second, first, pass) ? second : first;
  }

  /// Whether one way's supports stand at earlier stations than another's, all of them taken in
  /// order, with their mirror images when the ways hold first halves. Only what the two do not
  /// share can decide.
  private boolean earlier(Way way, Way than, Pass pass) {
    var one = new ArrayList<Integer>();
    var other = new ArrayList<Integer>();
    Way a = way;
    Way b = than;
    while (a != b) {
      places(one, a, pass);
      places(other, b, pass);
      // Both have placed as many supports from the one start, where they meet at the latest.
      a = requireNonNull(a.before());
      b = requireNonNull(b.before());
    }
    Collections.sort(one);
    Collections.sort(other);
    for (int i = 0; i < one.size(); i++) {
      int order = Integer.compare(one.get(i), other.get(i));
      if (order != 0) {
        return order < 0;
      }
    }
    return false;
  }

  /// Adds the place that a way's last step took, and its mirror image when that stands for one.
  private void places(List<Integer> to, Way way, Pass pass) {
    to.add(way.place());
    if (pass.whole() != null) {
      to.add(mirror(pass.rows().get(way.row()).getFirst(), way.place()));
    }
  }

  private boolean reachesEnd(int[] key) {
    if (span.isEmpty()) {
      return true;
    }
    int covered = key[key.length - 1];
    if (endAbutment > 0) {
      return gap(covered, length + 1) <= span.getAsLong();
    }
    // Past the last support of an open end, only ground that the deck lies on further on leaves a
    // span.
    return lies.isEmpty() || gap(covered, lies.length() - 1) <= span.getAsLong();
  }

  /// Whether the span holds across the middle. The covered stations of the first halves end at
  /// `covered`, so those of their mirror images start at `length - covered`.
  private boolean meets(int[] key) {
    int covered = key[key.length - 1];
    if (span.isEmpty()) {
      return true;
    }
    // Where nothing is placed and both ends are open, only ground on both sides makes a span.
    int from = open(covered) ? lies.nextSetBit(0) : covered;
    int to = open(covered) ? lies.length() - 1 : length - covered;
    return from < 0 || Places.longestUnheld(lies, from, to) <= span.getAsLong();
  }
}
