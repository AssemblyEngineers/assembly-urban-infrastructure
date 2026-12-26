package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.function.BiPredicate;
import java.util.function.Function;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

final class SupportRoundsTest {
  /// Two piers, wanted at stations 10 and 30. A pier's legs stand in a keep box where `barred`
  /// holds of the moves and it is at its wanted station, so it then stands one station before.
  private static Function<Map<Integer, Integer>, Supports.Question> piers(
      List<Map<Integer, Integer>> asked, BiPredicate<Integer, Map<Integer, Integer>> barred) {
    return moves -> {
      asked.add(moves);
      SupportAsk ask = SupportAsk.straight(40, SupportTerrain.flat(40));
      ask.keep.add(new Box(new Position(-100, -64, 5), new Position(100, 100, 5)));
      ask.rows.add(pier(ask, 0, 10, moves, barred));
      ask.rows.add(pier(ask, 1, 30, moves, barred));
      return ask.question();
    };
  }

  private static Supports.Row pier(
      SupportAsk ask,
      int row,
      int wanted,
      Map<Integer, Integer> moves,
      BiPredicate<Integer, Map<Integer, Integer>> barred) {
    Function<Long, Supports.Row> legged =
        across ->
            new Supports.Row(
                List.of(new Supports.Across(across, across)),
                0,
                0,
                1,
                SupportAsk.at(wanted, 40),
                _ -> ask.deck - 1,
                Optional.empty());
    Supports.Row plain = legged.apply(0L);
    return new Supports.Row(
        plain.legs(),
        plain.footingOut(),
        plain.footingDeep(),
        plain.thick(),
        plain.spacing(),
        plain.top(),
        plain.cap(),
        plain.bearing(),
        plain.down(),
        Optional.of(from -> legged.apply(from == wanted && barred.test(row, moves) ? 5L : 0L)));
  }

  private static Map<Ratio, Integer> every(Map<Integer, Integer> moves) {
    var felt = new TreeMap<Ratio, Integer>();
    moves.forEach((row, move) -> {
      if (move != 0) {
        felt.put(Ratio.of(row), move);
      }
    });
    return felt;
  }

  @Test
  void tellsTheMoveThatTheLayoutMakesAndNotTheNearestFreeOne() {
    SupportAsk ask = SupportAsk.straight(40, SupportTerrain.flat(40));
    ask.maxSpan = OptionalLong.of(16);
    ask.rows.add(ask.pier(SupportAsk.at(1, 4)));
    ask.rows.add(ask.pier(SupportAsk.at(3, 4)));
    var placement = new SupportPlacement(ask.question());

    var placed = assertInstanceOf(Supports.Answer.Placed.class, placement.answer());

    // Each pier is free where it is wanted, but the two are then farther apart than max_span.
    List<Integer> moves = placed.places().stream().map(Supports.Place::move).toList();
    assertTrue(moves.stream().anyMatch(move -> move != 0), moves.toString());
    assertEquals(Map.of(0, moves.get(0), 1, moves.get(1)), placement.moves());
  }

  @Test
  void takesTheEarlierOfTwoPlacesAsNearForASupportOfARefusedQuestion() {
    SupportAsk ask = SupportAsk.straight(40, SupportTerrain.flat(40));
    // No two places for one pier give spans this short, so the question is refused.
    ask.maxSpan = OptionalLong.of(5);
    ask.rows.add(ask.pier(SupportAsk.at(1, 2)));
    // Stations 16 and 22 are the free places nearest to station 19, where the pier is wanted: it is
    // 2 long, and its footing reaches one station past each end.
    ask.keep(19, 20);
    var placement = new SupportPlacement(ask.question());

    assertInstanceOf(Supports.Answer.Refused.class, placement.answer());

    assertEquals(Map.of(0, -3), placement.moves());
  }

  @Test
  void restsASupportLeftOutOnTheGroundUnderTheLegsWhereItsGuideHasTakenThem() {
    SupportAsk ask = SupportAsk.straight(40, SupportTerrain.flat(40));
    // A keep box bars every place of a pier whose legs a guide has taken 5 out, where natural
    // ground is directly under the deck. Nothing is under the deck where the pier is written.
    ask.keep.add(new Box(new Position(-100, -64, 5), new Position(100, 100, 5)));
    Supports.Row written =
        new Supports.Row(
            List.of(new Supports.Across(0, 0)),
            0,
            0,
            1,
            new Supports.Every(20, 10),
            _ -> ask.deck - 1,
            Optional.empty());
    Supports.Row swung =
        new Supports.Row(
            List.of(new Supports.Across(5, 5)),
            0,
            0,
            1,
            written.spacing(),
            written.top(),
            written.cap());
    ask.rows.add(
        new Supports.Row(
            written.legs(),
            written.footingOut(),
            written.footingDeep(),
            written.thick(),
            written.spacing(),
            written.top(),
            written.cap(),
            written.bearing(),
            written.down(),
            Optional.of(_ -> swung)));
    Supports.Question asked = ask.question();
    var resting = new HashSet<Position>();
    for (int x = 0; x <= 40; x++) {
      resting.add(new Position(x, 0, 5));
    }

    var placed =
        assertInstanceOf(
            Supports.Answer.Placed.class,
            new SupportPlacement(
                    new Supports.Question(
                        asked.walk(),
                        asked.first(),
                        asked.last(),
                        asked.rows(),
                        asked.deck(),
                        asked.maxSpan(),
                        asked.span(),
                        asked.startAbutment(),
                        asked.endAbutment(),
                        asked.lowest(),
                        asked.highest(),
                        asked.clearOverRoad(),
                        asked.clearOverWater(),
                        asked.inWater(),
                        asked.below(),
                        asked.keepOut(),
                        asked.world(),
                        asked.grounded(),
                        resting))
                .answer());

    assertTrue(placed.rested().contains(20), placed.rested().toString());
  }

  @Test
  void asksOnceWhereNoMoveIsFelt() {
    var asked = new ArrayList<Map<Integer, Integer>>();

    SupportRounds.Outcome outcome =
        SupportRounds.place(piers(asked, (row, _) -> row == 0), _ -> Map.of());

    assertEquals(List.of(Map.of()), asked);
    assertEquals(List.of(), outcome.stops());
    assertInstanceOf(Supports.Answer.Placed.class, outcome.answer());
  }

  @Test
  void asksAgainWithTheMovesOfTheAnswerUntilTheyHold() {
    var asked = new ArrayList<Map<Integer, Integer>>();

    // The first pier is barred only once the second has moved.
    SupportRounds.Outcome outcome =
        SupportRounds.place(
            piers(asked, (row, moves) -> row == 1 || moves.getOrDefault(1, 0) != 0),
            SupportRoundsTest::every);

    assertEquals(3, asked.size());
    assertEquals(List.of(), outcome.stops());
    var placed = (Supports.Answer.Placed) outcome.answer();
    assertEquals(List.of(1, -1), placed.places().stream().map(Supports.Place::move).toList());
  }

  @Test
  void stopsAtASupportThatNeverStaysPut() {
    var asked = new ArrayList<Map<Integer, Integer>>();

    // Each pier is barred by what the other did: the second by the first standing still, and the
    // first by the second having moved.
    SupportRounds.Outcome outcome =
        SupportRounds.place(
            piers(
                asked,
                (row, moves) ->
                    row == 1 ? moves.getOrDefault(0, 0) == 0 : moves.getOrDefault(1, 0) != 0),
            SupportRoundsTest::every);

    assertEquals(SupportRounds.MOST, asked.size());
    assertEquals(1, outcome.stops().size());
    Supports.Rejection rejection = outcome.stops().getFirst().rejection();
    assertEquals("unsettled", rejection.reason());
    assertEquals(10, rejection.station());
    assertTrue(rejection.box().min().x() <= 10 && rejection.box().max().x() >= 10);
  }
}
