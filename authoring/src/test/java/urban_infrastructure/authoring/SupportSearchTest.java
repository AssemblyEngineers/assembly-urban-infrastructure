package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.Random;
import org.junit.jupiter.api.Test;

/// The search for a layout, against every layout there is, on questions drawn at random.
class SupportSearchTest {
  private record Question(
      int length, int abutment, OptionalLong span, List<List<SupportSearch.Slot>> rows) {
    Question {
      rows = List.copyOf(rows);
    }
  }

  private static Question question(Random random) {
    int length = 8 + random.nextInt(20);
    int thick = 1 + random.nextInt(2);
    var rows = new ArrayList<List<SupportSearch.Slot>>();
    int count = 1 + random.nextInt(2);
    for (int row = 0; row < count; row++) {
      int supports = 1 + random.nextInt(count == 1 ? 3 : 2);
      int least = 1 + random.nextInt(6);
      var slots = new ArrayList<SupportSearch.Slot>();
      for (int i = 0; i < supports; i++) {
        int wanted =
            (int) Places.block(Ratio.of((long) length * (i + 1), supports + 1), length, thick);
        var places = new ArrayList<Integer>();
        for (int place = wanted - 3; place <= wanted + 3; place++) {
          if (place >= 0 && place + thick <= length + 1 && random.nextInt(3) > 0) {
            places.add(place);
          }
        }
        if (places.isEmpty()) {
          places.add(wanted);
        }
        slots.add(new SupportSearch.Slot(wanted, thick, least, places));
      }
      rows.add(slots);
    }
    OptionalLong span =
        random.nextBoolean() ? OptionalLong.empty() : OptionalLong.of(2 + random.nextInt(12));
    return new Question(length, 1 + random.nextInt(2), span, rows);
  }

  /// The same question with every place seen from the other end.
  private static Question mirrored(Question question) {
    var rows = new ArrayList<List<SupportSearch.Slot>>();
    for (List<SupportSearch.Slot> row : question.rows()) {
      var slots = new ArrayList<SupportSearch.Slot>();
      for (SupportSearch.Slot slot : row) {
        int mirror = question.length() + 1 - slot.thick();
        slots.addFirst(
            new SupportSearch.Slot(
                mirror - slot.wanted(),
                slot.thick(),
                slot.least(),
                slot.places().stream().map(place -> mirror - place).sorted().toList()));
      }
      rows.add(slots);
    }
    return new Question(question.length(), question.abutment(), question.span(), rows);
  }

  /// The question and its mirror image in one, row by row.
  private static Question symmetric(Question question) {
    Question other = mirrored(question);
    var rows = new ArrayList<List<SupportSearch.Slot>>();
    for (int row = 0; row < question.rows().size(); row++) {
      var half = question.rows().get(row).getFirst();
      int mirror = question.length() + 1 - half.thick();
      // One support on each side of the middle.
      int wanted = Math.min(half.wanted(), Math.max(0, mirror / 2 - 2));
      var places = half.places().stream().filter(place -> place <= mirror / 2 + 1).toList();
      if (places.isEmpty()) {
        places = List.of(wanted);
      }
      rows.add(
          List.of(
              new SupportSearch.Slot(wanted, half.thick(), half.least(), places),
              new SupportSearch.Slot(
                  mirror - wanted,
                  half.thick(),
                  half.least(),
                  places.stream().map(place -> mirror - place).sorted().toList())));
    }
    return new Question(other.length(), question.abutment(), question.span(), rows);
  }

  private static SupportSearch search(Question question) {
    return new SupportSearch(
        question.length(), question.abutment(), question.abutment(), question.span());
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
            int[] one = java.util.Arrays.copyOf(places, places.length + 1);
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
    held.add(new int[] {0, question.abutment() - 1});
    held.add(new int[] {length + 1 - question.abutment(), length});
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
    if (question.span().isEmpty()) {
      return true;
    }
    held.sort(java.util.Comparator.comparingInt(stations -> stations[0]));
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

  private static boolean mirrorsItself(Question question, List<int[]> layout) {
    for (int row = 0; row < layout.size(); row++) {
      int[] places = layout.get(row);
      for (int i = 0; i < places.length; i++) {
        int mirror = question.length() + 1 - question.rows().get(row).get(i).thick();
        if (places[i] + places[places.length - 1 - i] != mirror) {
          return false;
        }
      }
    }
    return true;
  }

  /// Checks the search's answer against the best of every layout there is.
  private static void assertBest(Question question, List<List<int[]>> allowed) {
    var found = search(question).layout(question.rows());
    var valid = allowed.stream().filter(layout -> valid(question, layout)).toList();

    assertEquals(!valid.isEmpty(), found.isPresent(), question.toString());
    if (found.isEmpty()) {
      return;
    }
    assertTrue(valid(question, found.get()), question.toString());
    long total = valid.stream().mapToLong(layout -> total(question, layout)).min().orElseThrow();
    assertEquals(total, total(question, found.get()), question.toString());
    long largest =
        valid.stream()
            .filter(layout -> total(question, layout) == total)
            .mapToLong(layout -> largest(question, layout))
            .min()
            .orElseThrow();
    assertEquals(largest, largest(question, found.get()), question.toString());
  }

  @Test
  void findsTheBestLayoutWhereThereIsOne() {
    var random = new Random(208);
    for (int i = 0; i < 20_000; i++) {
      Question question = question(random);
      // A question that mirrors itself is judged among its mirrored layouts first.
      Question other = mirrored(question);
      if (other.equals(question)) {
        continue;
      }
      assertBest(question, all(question));
    }
  }

  @Test
  void givesMirroredSupportsAMirroredLayoutWhereThereIsOne() {
    var random = new Random(8);
    int mirrored = 0;
    for (int i = 0; i < 20_000; i++) {
      Question question = symmetric(question(random));
      var symmetric =
          all(question).stream()
              .filter(layout -> mirrorsItself(question, layout))
              .filter(layout -> valid(question, layout))
              .toList();
      if (symmetric.isEmpty()) {
        assertBest(question, all(question));
      } else {
        mirrored++;
        var found = search(question).layout(question.rows()).orElseThrow();
        assertTrue(mirrorsItself(question, found), question.toString());
        assertBest(question, symmetric);
      }
    }
    assertTrue(mirrored > 5_000, "only " + mirrored + " mirrored layouts");
  }

  @Test
  void endsTheGapBeforeASupportWhereTheEndAbutmentBegins() {
    var inside = new SupportSearch.Slot(28, 1, 0, List.of(28));

    var found = new SupportSearch(30, 5, 10, OptionalLong.of(20)).layout(List.of(List.of(inside)));

    assertTrue(found.isPresent());
  }
}
