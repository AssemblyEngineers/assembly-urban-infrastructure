package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Which block joins a loose end. Each case is described in the terms of a line: how far a block is
/// toward the middle of the structure, how far to the right and how far up from the end. It is then
/// turned to each of the four ways a station can face, and has to give the same answer.
final class LineJoinsTest {
  private static final List<Position> FACINGS =
      List.of(
          new Position(1, 0, 0),
          new Position(0, 0, 1),
          new Position(-1, 0, 0),
          new Position(0, 0, -1));

  private static final Position END = new Position(10, 64, 20);

  /// A block seen from the end.
  private record Seen(int middle, int right, int up) {}

  private static final Seen TO_LINE_LEFT = new Seen(0, 1, 0);
  private static final Seen TO_MIDDLE = new Seen(1, 0, 0);
  private static final Seen FROM_MIDDLE = new Seen(-1, 0, 0);
  private static final Seen FROM_LINE_LEFT = new Seen(0, -1, 0);
  private static final Seen BELOW = new Seen(0, 0, -1);
  private static final Seen ABOVE = new Seen(0, 0, 1);

  /// The six blocks beside an end that is left of the line, in the order they are taken.
  private static final List<Seen> LEFT =
      List.of(TO_LINE_LEFT, TO_MIDDLE, FROM_MIDDLE, FROM_LINE_LEFT, BELOW, ABOVE);

  private static Position world(Seen seen, Position ahead, boolean onward) {
    int along = onward ? seen.middle() : -seen.middle();
    var right = new Position(-ahead.z(), 0, ahead.x());
    return new Position(
        END.x() + along * ahead.x() + seen.right() * right.x(),
        END.y() + seen.up(),
        END.z() + along * ahead.z() + seen.right() * right.z());
  }

  /// The block chosen for an end, seen from it, the same however the line is turned.
  private static Optional<Seen> choose(
      long across,
      boolean moved,
      Predicate<Seen> free,
      Predicate<Seen> deck,
      Predicate<Seen> part) {
    return choose(across, moved, free, deck, part, _ -> false);
  }

  private static Optional<Seen> choose(
      long across,
      boolean moved,
      Predicate<Seen> free,
      Predicate<Seen> deck,
      Predicate<Seen> part,
      Predicate<Seen> over) {
    var answers = new ArrayList<Optional<Seen>>();
    for (Position ahead : FACINGS) {
      for (boolean onward : new boolean[] {true, false}) {
        var seen = new ArrayList<Seen>();
        for (int middle = -2; middle <= 2; middle++) {
          for (int right = -2; right <= 2; right++) {
            for (int up = -2; up <= 2; up++) {
              seen.add(new Seen(middle, right, up));
            }
          }
        }
        Function<Predicate<Seen>, Predicate<Position>> turned =
            rule ->
                at ->
                    seen.stream().anyMatch(s -> rule.test(s) && at.equals(world(s, ahead, onward)));
        var end = new LineJoins.Loose(END, ahead, across, onward, moved);
        Optional<Position> chosen =
            LineJoins.choose(
                end,
                turned.apply(free),
                turned.apply(deck),
                turned.apply(part),
                turned.apply(over));
        answers.add(
            chosen.map(at ->
                seen.stream()
                    .filter(s -> at.equals(world(s, ahead, onward)))
                    .findFirst()
                    .orElseThrow()));
      }
    }
    assertEquals(1, Set.copyOf(answers).size(), answers::toString);
    return answers.getFirst();
  }

  /// Every block that is not beside the end is the deck, so that each block beside it shares a face
  /// with the deck.
  private static boolean around(Seen seen) {
    return Math.abs(seen.middle()) + Math.abs(seen.right()) + Math.abs(seen.up()) == 2;
  }

  @Test
  void theBlocksBesideAnEndAreTakenInTheOrderTheRuleNames() {
    for (int taken = 0; taken < LEFT.size(); taken++) {
      List<Seen> gone = LEFT.subList(0, taken);

      var chosen = choose(-3, false, s -> !gone.contains(s), LineJoinsTest::around, _ -> false);

      assertEquals(Optional.of(LEFT.get(taken)), chosen);
    }
    assertEquals(Optional.empty(), choose(-3, true, _ -> false, LineJoinsTest::around, _ -> true));
  }

  @Test
  void theMiddleIsOnwardInTheFirstHalfOfAStructureAndBehindInTheSecond() {
    assertTrue(LineJoins.onward(10, 10, 30));
    assertTrue(LineJoins.onward(20, 10, 30));
    assertFalse(LineJoins.onward(21, 10, 30));
    assertFalse(LineJoins.onward(30, 10, 30));
  }

  @Test
  void towardTheLineIsTheOtherWayForAnEndRightOfIt() {
    assertEquals(
        Optional.of(new Seen(0, -1, 0)),
        choose(3, false, _ -> true, LineJoinsTest::around, _ -> false));
  }

  @Test
  void anEndOnTheLineTakesTheLineAheadAndBehindFirstAndThenRightBeforeLeft() {
    var order = List.of(TO_MIDDLE, FROM_MIDDLE, new Seen(0, 1, 0), new Seen(0, -1, 0));
    for (int taken = 0; taken < order.size(); taken++) {
      List<Seen> gone = order.subList(0, taken);
      // Right and left are told apart by the way the station faces, not by the way to the middle.
      for (Position ahead : FACINGS) {
        var end = new LineJoins.Loose(END, ahead, 0, true, false);
        Optional<Position> chosen =
            LineJoins.choose(
                end,
                at -> gone.stream().noneMatch(s -> at.equals(world(s, ahead, true))),
                _ -> true,
                _ -> false,
                _ -> false);
        assertEquals(Optional.of(world(order.get(taken), ahead, true)), chosen, ahead::toString);
      }
    }
  }

  @Test
  void aBlockThatReachesTheDeckComesBeforeOneThatReachesAPart() {
    Seen beyondAbove = new Seen(0, 0, 2);

    var chosen = choose(-3, true, _ -> true, beyondAbove::equals, _ -> true);

    assertEquals(Optional.of(ABOVE), chosen);
  }

  @Test
  void onlyAnEndThatWasMovedOffTheDeckReachesForAPart() {
    Seen underTheSecond = new Seen(1, 0, -1);

    assertEquals(
        Optional.of(TO_MIDDLE), choose(-3, true, _ -> true, _ -> false, underTheSecond::equals));
    assertEquals(
        Optional.empty(), choose(-3, false, _ -> true, _ -> false, underTheSecond::equals));
  }

  @Test
  void aBlockOverTheDeckIsPassedOverForALaterOneThatReachesTheDeck() {
    assertEquals(
        Optional.of(TO_MIDDLE),
        choose(-3, false, _ -> true, LineJoinsTest::around, _ -> false, TO_LINE_LEFT::equals));
  }

  @Test
  void aMovedEndReachesAPartBesideTheDeckBeforeItTakesABlockOverIt() {
    // Only the first block reaches the deck, and it stands over it.
    Seen besideTheFirst = new Seen(0, 2, 0);
    Seen underTheSecond = new Seen(1, 0, -1);

    assertEquals(
        Optional.of(TO_MIDDLE),
        choose(
            -3,
            true,
            _ -> true,
            besideTheFirst::equals,
            underTheSecond::equals,
            TO_LINE_LEFT::equals));
  }

  @Test
  void theBlocksOverTheDeckAreTakenInTheSameOrderWhenNoOtherWillDo() {
    assertEquals(
        Optional.of(TO_LINE_LEFT),
        choose(-3, false, _ -> true, LineJoinsTest::around, _ -> false, _ -> true));
    assertEquals(
        Optional.of(TO_MIDDLE),
        choose(
            -3, false, s -> !s.equals(TO_LINE_LEFT), LineJoinsTest::around, _ -> false, _ -> true));
  }
}
