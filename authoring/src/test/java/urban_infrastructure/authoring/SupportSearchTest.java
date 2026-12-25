package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalLong;
import java.util.Random;
import org.junit.jupiter.api.Test;

/// The search for a layout, against every layout there is, on questions drawn at random. Rows stand
/// once or repeat, are sometimes built alike or the same, and the abutments are often longer than a
/// support may move.
class SupportSearchTest {
  private record Question(
      int length,
      int startAbutment,
      int endAbutment,
      OptionalLong span,
      List<List<SupportSearch.Slot>> rows,
      BitSet lies) {
    Question {
      rows = List.copyOf(rows);
    }

    Question(
        int length,
        int startAbutment,
        int endAbutment,
        OptionalLong span,
        List<List<SupportSearch.Slot>> rows) {
      this(length, startAbutment, endAbutment, span, rows, new BitSet());
    }
  }

  /// A question over a deck that lies on ground at a few stretches, sometimes with an open end.
  private static Question onGround(Random random, Question question, boolean mirrored) {
    int length = question.length();
    var lies = new BitSet();
    for (int stretch = random.nextInt(3); stretch >= 0; stretch--) {
      int from = random.nextInt(length + 1);
      lies.set(from, Math.min(length + 1, from + 1 + random.nextInt(5)));
    }
    if (mirrored) {
      lies.stream().boxed().toList().forEach(station -> lies.set(length - station));
    }
    int start = random.nextInt(4) == 0 ? 0 : question.startAbutment();
    int end = mirrored ? start : random.nextInt(4) == 0 ? 0 : question.endAbutment();
    return new Question(length, start, end, question.span(), question.rows(), lies);
  }

  private static int mirror(int length, SupportSearch.Slot slot, int place) {
    return length + 1 - slot.thick() - place;
  }

  private static List<SupportSearch.Slot> mirrored(int length, List<SupportSearch.Slot> row) {
    var slots = new ArrayList<SupportSearch.Slot>();
    for (SupportSearch.Slot slot : row) {
      slots.addFirst(
          new SupportSearch.Slot(
              mirror(length, slot, slot.wanted()),
              slot.thick(),
              slot.least(),
              slot.places().stream().map(place -> mirror(length, slot, place)).sorted().toList(),
              slot.kind()));
    }
    return slots;
  }

  /// A row of a number of supports, each with some of the places within a few of where it is
  /// wanted.
  private static List<SupportSearch.Slot> row(Random random, int length, int supports) {
    int kind = random.nextInt(2);
    int thick = 1 + kind;
    int least = supports == 1 ? 0 : 1 + random.nextInt(6);
    int reach = 1 + random.nextInt(3);
    var slots = new ArrayList<SupportSearch.Slot>();
    for (int i = 0; i < supports; i++) {
      int wanted =
          (int) Places.block(Ratio.of((long) length * (i + 1), supports + 1), length, thick);
      var places = new ArrayList<Integer>();
      for (int place = wanted - reach; place <= wanted + reach; place++) {
        if (place >= 0 && place + thick <= length + 1 && random.nextInt(4) > 0) {
          places.add(place);
        }
      }
      if (places.isEmpty()) {
        places.add(wanted);
      }
      slots.add(new SupportSearch.Slot(wanted, thick, least, places, kind));
    }
    return slots;
  }

  private static OptionalLong span(Random random) {
    return random.nextInt(4) == 0 ? OptionalLong.empty() : OptionalLong.of(2 + random.nextInt(12));
  }

  /// Up to five supports in up to four rows, some of them the same as an earlier one.
  private static Question question(Random random) {
    int length = 8 + random.nextInt(20);
    var rows = new ArrayList<List<SupportSearch.Slot>>();
    int left = 5;
    while (left > 0 && (rows.isEmpty() || random.nextInt(3) > 0)) {
      int supports = random.nextBoolean() ? 1 : 1 + random.nextInt(Math.min(3, left));
      List<SupportSearch.Slot> made =
          !rows.isEmpty() && random.nextInt(4) == 0 && rows.getLast().size() <= left
              ? rows.getLast()
              : row(random, length, supports);
      rows.add(made);
      left -= made.size();
    }
    return new Question(length, 1 + random.nextInt(7), 1 + random.nextInt(7), span(random), rows);
  }

  /// A question that is the same seen from either end: rows with their mirror images, and rows that
  /// are their own.
  private static Question symmetric(Random random) {
    int length = 8 + random.nextInt(20);
    var rows = new ArrayList<List<SupportSearch.Slot>>();
    int left = 6;
    while (left >= 2 && (rows.isEmpty() || random.nextInt(3) > 0)) {
      List<SupportSearch.Slot> one = row(random, length, 1);
      SupportSearch.Slot slot = one.getFirst();
      if (random.nextInt(3) == 0) {
        // A row that is its own mirror image, sometimes twice.
        int middle = (length + 1 - slot.thick()) / 2;
        var places = new ArrayList<Integer>();
        for (int place : slot.places()) {
          int near = Math.min(middle, Math.max(0, place));
          places.add(near);
          places.add(mirror(length, slot, near));
        }
        var own =
            new SupportSearch.Slot(
                middle, slot.thick(), 0, places.stream().distinct().sorted().toList(), slot.kind());
        if (2 * middle != length + 1 - slot.thick()) {
          continue;
        }
        rows.add(List.of(own));
        left--;
        if (random.nextBoolean() && left > 0) {
          rows.add(List.of(own));
          left--;
        }
      } else {
        List<SupportSearch.Slot> made =
            left >= 4 && random.nextBoolean() ? row(random, length, 2) : one;
        rows.add(made);
        rows.add(mirrored(length, made));
        left -= 2 * made.size();
      }
    }
    if (rows.isEmpty()) {
      List<SupportSearch.Slot> one = row(random, length, 1);
      rows.add(one);
      rows.add(mirrored(length, one));
    }
    Collections.shuffle(rows, random);
    int abutment = 1 + random.nextInt(7);
    return new Question(length, abutment, abutment, span(random), rows);
  }

  private static SupportSearch search(Question question) {
    return new SupportSearch(
        question.length(),
        question.startAbutment(),
        question.endAbutment(),
        question.span(),
        question.lies());
  }

  /// Every way to give each support one of its places.
  private static List<List<int[]>> all(Question question) {
    List<List<int[]>> found = new ArrayList<>(List.of(new ArrayList<>()));
    for (List<SupportSearch.Slot> row : question.rows()) {
      List<int[]> rows = new ArrayList<>(List.of(new int[0]));
      for (SupportSearch.Slot slot : row) {
        var longer = new ArrayList<int[]>();
        for (int[] places : rows) {
          for (int place : slot.places()) {
            int[] one = Arrays.copyOf(places, places.length + 1);
            one[places.length] = place;
            longer.add(one);
          }
        }
        rows = longer;
      }
      var next = new ArrayList<List<int[]>>();
      for (List<int[]> layout : found) {
        for (int[] places : rows) {
          var one = new ArrayList<>(layout);
          one.add(places);
          next.add(one);
        }
      }
      found = next;
    }
    return found;
  }

  /// Whether a layout keeps `least` and the span, worked out apart from the search.
  private static boolean valid(Question question, List<int[]> layout) {
    int length = question.length();
    var held = new ArrayList<int[]>();
    if (question.startAbutment() > 0) {
      held.add(new int[] {0, question.startAbutment() - 1});
    }
    if (question.endAbutment() > 0) {
      held.add(new int[] {length + 1 - question.endAbutment(), length});
    }
    question.lies().stream().forEach(station -> held.add(new int[] {station, station}));
    for (int row = 0; row < layout.size(); row++) {
      List<SupportSearch.Slot> slots = question.rows().get(row);
      for (int i = 0; i < slots.size(); i++) {
        SupportSearch.Slot slot = slots.get(i);
        int from = layout.get(row)[i];
        held.add(new int[] {from, from + slot.thick() - 1});
        if (i > 0) {
          SupportSearch.Slot before = slots.get(i - 1);
          long apart =
              Places.middle(from, slot.thick(), length)
                  - Places.middle(layout.get(row)[i - 1], before.thick(), length);
          long wanted =
              Places.middle(slot.wanted(), slot.thick(), length)
                  - Places.middle(before.wanted(), before.thick(), length);
          if (apart < Math.max(1, Math.min(slot.least(), wanted))) {
            return false;
          }
        }
      }
    }
    if (question.span().isEmpty() || held.isEmpty()) {
      return true;
    }
    held.sort(Comparator.comparingInt(stations -> stations[0]));
    long end = held.getFirst()[1];
    for (int[] next : held) {
      if (next[0] - end - 1 > question.span().getAsLong()) {
        return false;
      }
      end = Math.max(end, next[1]);
    }
    return true;
  }

  private static long total(Question question, List<int[]> layout) {
    long total = 0;
    for (int row = 0; row < layout.size(); row++) {
      for (int i = 0; i < layout.get(row).length; i++) {
        total += Math.abs(layout.get(row)[i] - question.rows().get(row).get(i).wanted());
      }
    }
    return total;
  }

  private static long largest(Question question, List<int[]> layout) {
    long largest = 0;
    for (int row = 0; row < layout.size(); row++) {
      for (int i = 0; i < layout.get(row).length; i++) {
        largest =
            Math.max(
                largest, Math.abs(layout.get(row)[i] - question.rows().get(row).get(i).wanted()));
      }
    }
    return largest;
  }

  /// What tells whether a layout of a question is the same seen from the other end.
  private static final class Turned {
    private final Question question;
    private final int[] kind;
    private final int[] other;

    Turned(Question question) {
      this.question = question;
      var rows = question.rows();
      kind = rows.stream().mapToInt(rows::indexOf).toArray();
      other =
          rows.stream().mapToInt(row -> rows.indexOf(mirrored(question.length(), row))).toArray();
    }

    /// Whether the rows with their places are the same rows with places seen from the other end.
    boolean itself(List<int[]> layout) {
      var here = new ArrayList<int[]>();
      var there = new ArrayList<int[]>();
      for (int row = 0; row < layout.size(); row++) {
        int[] places = layout.get(row);
        var same = new int[places.length + 1];
        var turned = new int[places.length + 1];
        same[0] = kind[row];
        turned[0] = other[row];
        for (int i = 0; i < places.length; i++) {
          same[i + 1] = places[i];
          turned[places.length - i] =
              mirror(question.length(), question.rows().get(row).get(i), places[i]);
        }
        here.add(same);
        there.add(turned);
      }
      here.sort(Arrays::compare);
      there.sort(Arrays::compare);
      for (int i = 0; i < here.size(); i++) {
        if (!Arrays.equals(here.get(i), there.get(i))) {
          return false;
        }
      }
      return true;
    }
  }

  private static String shown(List<int[]> layout) {
    return layout.stream().map(Arrays::toString).toList().toString();
  }

  /// Checks a layout against the best of those allowed.
  private static void assertBest(Question question, List<int[]> found, List<List<int[]>> allowed) {
    assertTrue(valid(question, found), question + " " + shown(found));
    long total = allowed.stream().mapToLong(layout -> total(question, layout)).min().orElseThrow();
    assertEquals(total, total(question, found), question + " " + shown(found));
    long largest =
        allowed.stream()
            .filter(layout -> total(question, layout) == total)
            .mapToLong(layout -> largest(question, layout))
            .min()
            .orElseThrow();
    assertEquals(largest, largest(question, found), question.toString());

    var equal =
        allowed.stream()
            .filter(layout -> total(question, layout) == total)
            .filter(layout -> largest(question, layout) == largest)
            .toList();
    long toward = equal.stream().mapToLong(layout -> toward(question, layout)).max().orElseThrow();
    assertEquals(toward, toward(question, found), question + " " + shown(found));
    int[] earliest =
        equal.stream()
            .filter(layout -> toward(question, layout) == toward)
            .map(SupportSearchTest::stations)
            .min(Arrays::compare)
            .orElseThrow();
    assertEquals(
        Arrays.toString(earliest), Arrays.toString(stations(found)), question + " " + shown(found));
  }

  private static long toward(Question question, List<int[]> layout) {
    long toward = 0;
    for (int row = 0; row < layout.size(); row++) {
      for (int i = 0; i < layout.get(row).length; i++) {
        SupportSearch.Slot slot = question.rows().get(row).get(i);
        long middle = question.length() + 1 - slot.thick();
        toward +=
            Math.abs(2L * slot.wanted() - middle) - Math.abs(2L * layout.get(row)[i] - middle);
      }
    }
    return toward;
  }

  /// The places of all rows together, in order.
  private static int[] stations(List<int[]> layout) {
    return layout.stream().flatMapToInt(Arrays::stream).sorted().toArray();
  }

  /// Each row with its places, in no order of the rows.
  private static List<String> byRow(List<List<SupportSearch.Slot>> rows, List<int[]> layout) {
    var found = new ArrayList<String>();
    for (int row = 0; row < rows.size(); row++) {
      found.add(rows.get(row) + " " + Arrays.toString(layout.get(row)));
    }
    Collections.sort(found);
    return found;
  }

  /// Checks that the rows in another order get the same places.
  private static void assertSameInAnotherOrder(Question question, List<int[]> found) {
    var rows = new ArrayList<>(question.rows());
    Collections.shuffle(rows, new Random(question.toString().hashCode()));
    var again = search(question).layout(rows).orElseThrow();
    assertEquals(byRow(question.rows(), found), byRow(rows, again), question.toString());
  }

  /// Checks the search's answers against every layout there is, mirrored ones first where the
  /// question is mirrored.
  private static boolean assertAnswers(Question question) {
    var valid = all(question).stream().filter(layout -> valid(question, layout)).toList();
    var found = search(question).layout(question.rows());
    var any = search(question).any(question.rows());

    assertEquals(!valid.isEmpty(), found.isPresent(), question.toString());
    assertEquals(!valid.isEmpty(), any.isPresent(), question.toString());
    if (valid.isEmpty()) {
      return false;
    }
    assertTrue(valid(question, any.get()), question.toString());
    assertEquals(
        valid.stream().mapToLong(layout -> total(question, layout)).min().orElseThrow(),
        total(question, any.get()),
        question.toString());

    assertSameInAnotherOrder(question, found.get());

    var turned = new Turned(question);
    boolean alike =
        question.startAbutment() == question.endAbutment()
            && question.lies().stream()
                .allMatch(station -> question.lies().get(question.length() - station))
            && turned.itself(wanted(question));
    var symmetric = alike ? valid.stream().filter(turned::itself).toList() : valid;
    if (alike && !symmetric.isEmpty()) {
      assertTrue(turned.itself(found.get()), question.toString());
      assertBest(question, found.get(), symmetric);
      return true;
    }
    assertBest(question, found.get(), valid);
    return false;
  }

  private static List<int[]> wanted(Question question) {
    return question.rows().stream()
        .map(row -> row.stream().mapToInt(SupportSearch.Slot::wanted).toArray())
        .toList();
  }

  @Test
  void countsAStationThatTheDeckLiesOnAsOneThatASupportHolds() {
    var random = new Random(346);
    for (int i = 0; i < 20_000; i++) {
      assertAnswers(onGround(random, question(random), false));
    }
    for (int i = 0; i < 5_000; i++) {
      assertAnswers(onGround(random, symmetric(random), true));
    }
  }

  @Test
  void findsTheBestLayoutWhereThereIsOne() {
    var random = new Random(208);
    for (int i = 0; i < 20_000; i++) {
      assertAnswers(question(random));
    }
  }

  @Test
  void givesMirroredRowsAMirroredLayoutWhereThereIsOne() {
    var random = new Random(8);
    int mirrored = 0;
    for (int i = 0; i < 8_000; i++) {
      if (assertAnswers(symmetric(random))) {
        mirrored++;
      }
    }
    assertTrue(mirrored > 2_000, "only " + mirrored + " mirrored layouts");
  }

  @Test
  void endsTheGapBeforeASupportWhereTheEndAbutmentBegins() {
    var inside = new SupportSearch.Slot(28, 1, 0, List.of(28), 0);

    var found = new SupportSearch(30, 5, 10, OptionalLong.of(20)).layout(List.of(List.of(inside)));

    assertTrue(found.isPresent());
  }

  @Test
  void countsTheLastGapUpToTheEndAbutmentWhateverTheStartOneIs() {
    var early = new SupportSearch.Slot(12, 1, 0, List.of(12), 0);

    var found = new SupportSearch(30, 10, 1, OptionalLong.of(15)).layout(List.of(List.of(early)));

    assertTrue(found.isEmpty());
  }

  @Test
  void mirrorsNothingWhereTheAbutmentsDiffer() {
    var middle = new SupportSearch.Slot(30, 1, 0, List.of(28, 32), 0);
    var rows = List.of(List.of(middle), List.of(middle));

    var alike = new SupportSearch(60, 3, 3, OptionalLong.empty()).layout(rows).orElseThrow();
    var unlike = new SupportSearch(60, 1, 5, OptionalLong.empty()).layout(rows).orElseThrow();

    assertEquals("[[28], [32]]", shown(alike));
    assertEquals("[[28], [28]]", shown(unlike));
  }

  @Test
  void holdsTheMirrorImagesOfTwoNeighborsApartToo() {
    // The second support of the first row stands at 4, the exact middle for one 2 long, where it
    // counts station 4 as its middle from either end. The two of the first row keep least, and
    // their mirror images, which the second row would be, come a station closer than it.
    var first =
        List.of(
            new SupportSearch.Slot(1, 2, 3, List.of(1), 0),
            new SupportSearch.Slot(4, 2, 3, List.of(3), 0));
    var second =
        List.of(
            new SupportSearch.Slot(4, 2, 3, List.of(5), 0),
            new SupportSearch.Slot(7, 2, 3, List.of(7), 0));

    var found = new SupportSearch(9, 1, 1, OptionalLong.empty()).layout(List.of(first, second));

    assertTrue(found.isEmpty());
  }
}
