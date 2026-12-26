package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.stream.IntStream;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Supports under lines that bend, slant and climb, where a station covers more than one block.
class SupportLineTest {
  /// A deck 9 wide whose line bends back. Its station 41 covers four columns at one offset, all on
  /// rock at 40 but one at 30,-6, which is on rock at 50. The legs hold up a guide on their inner
  /// offset, which a rectangle there would miss, so they follow the line and take the whole
  /// stretch.
  private static SupportAsk bend(String inTheHighRock) {
    return bend(inTheHighRock, 44, 45);
  }

  private static SupportAsk bend(String inTheHighRock, long from, long to) {
    var line =
        TypeSite.line(
            List.of(new Position(0, 100, 0), new Position(34, 100, 0), new Position(32, 102, -16)),
            List.of(0L, 0L, 0L));
    var ground = new SupportTerrain((x, z) -> x == 30 && z == -6 ? 50 : 40);
    ground.soil = 0;
    ground.fill(30, 30, from, to, -6, -6, inTheHighRock);
    var ask = new SupportAsk(line, 100, 9, ground);
    ask.rows.add(ask.bent(9, new Supports.Every(12, 6)).holding(List.of(-3L, 3L)));
    return ask;
  }

  /// A leg 2 wide at each side of the line, 10 stations long, at a fraction of it.
  private static Supports.Row beside(long across, Supports.At at) {
    return new Supports.Row(
        List.of(new Supports.Across(-across - 1, -across), new Supports.Across(across, across + 1)),
        0,
        0,
        10,
        at,
        _ -> 56,
        Optional.empty());
  }

  @Test
  void readsTheGroundOfBothShapesOfAFixedSupportThatMayFollowTheLineForAnother() {
    var line =
        TypeSite.line(List.of(new Position(0, 64, 0), new Position(40, 64, 40)), List.of(0L, 0L));
    var ask = new SupportAsk(line, 64, 5, SupportTerrain.flat(40));
    ask.rows.add(beside(5, SupportAsk.at(1, 2)));
    ask.rows.add(beside(8, SupportAsk.at(9, 20)));
    Supports.Question question = ask.question();
    int length = question.last() - question.first();

    var placed = ask.placed();

    var shapes = new LegShapes(question.walk(), question.first(), question.last(), question.deck());
    for (int row = 0; row < question.rows().size(); row++) {
      Supports.Row asked = question.rows().get(row);
      Supports.Place place = placed.places().get(row);
      assertEquals(0, place.move());
      int wanted = place.station() - question.first();
      int from =
          IntStream.rangeClosed(0, length)
              .filter(first -> Places.middle(first, asked.thick(), length) == wanted)
              .findFirst()
              .orElseThrow();
      var along = shapes.along(asked.legs(), new LegShapes.Placed(from, asked.thick(), 0));
      for (Position column : LegShapes.columns(along)) {
        assertTrue(placed.bearings().containsKey(column), "row " + row + " read " + column);
      }
    }
  }

  @Test
  void readsBothShapesWhereTheOtherFixedSupportCouldMoveWithinReach() {
    // Far from the first where it is wanted, and able to stand where the first one is.
    assertReadsTheGroundAlongTheFirst(
        beside(5, SupportAsk.at(1, 2)), beside(8, new Supports.At(new Rational(4, 5), 16)));
  }

  @Test
  void readsBothShapesWhereOnlyTheLegsAlongTheLineOfTheOtherReachIt() {
    // No rectangle of the second reaches a rectangle of the first, but its legs do once they
    // follow the line.
    assertReadsTheGroundAlongTheFirst(
        beside(4, SupportAsk.at(1, 2)), beside(6, SupportAsk.at(13, 20)));
  }

  /// Lays two fixed supports on a line at 45 degrees, and holds the search to having read the
  /// ground under the columns that the first one takes once it follows the line.
  private static void assertReadsTheGroundAlongTheFirst(Supports.Row one, Supports.Row two) {
    var line =
        TypeSite.line(List.of(new Position(0, 64, 0), new Position(40, 64, 40)), List.of(0L, 0L));
    var ask = new SupportAsk(line, 64, 5, SupportTerrain.flat(40));
    ask.rows.add(one);
    ask.rows.add(two);
    Supports.Question question = ask.question();
    Supports.Row first = question.rows().getFirst();

    var placed = ask.placed();

    var shapes = new LegShapes(question.walk(), question.first(), question.last(), question.deck());
    int wanted = placed.places().getFirst().station() - question.first();
    int length = question.last() - question.first();
    int from =
        IntStream.rangeClosed(0, length)
            .filter(start -> Places.middle(start, first.thick(), length) == wanted)
            .findFirst()
            .orElseThrow();
    var along = shapes.along(first.legs(), new LegShapes.Placed(from, first.thick(), 0));
    for (Position column : LegShapes.columns(along)) {
      assertTrue(placed.bearings().containsKey(column), "read " + column);
    }
  }

  /// A bent halfway along a line at 45 degrees, whose turned legs stick out of the stretches of its
  /// cap.
  private static SupportAsk capped(SupportTerrain ground) {
    var line =
        TypeSite.line(List.of(new Position(0, 64, 0), new Position(40, 64, 40)), List.of(0L, 0L));
    var ask = new SupportAsk(line, 64, 5, ground);
    ask.rows.add(ask.bent(5, SupportAsk.at(1, 2)));
    return ask;
  }

  @Test
  void findsWhatIsWhereTheCapWouldCoverATurnedLeg() {
    SupportAsk ask = capped(SupportTerrain.flat(40));
    Supports.Question question = ask.question();
    Supports.Row row = question.rows().getFirst();
    Supports.Place place = ask.placed().places().getFirst();
    assertEquals(0, place.move());
    int from =
        place.station()
            - question.first()
            - Places.middle(0, row.thick(), question.last() - question.first());
    var stretches = new HashSet<Position>();
    for (int k = from; k < from + row.thick(); k++) {
      for (long across = -2; across <= 2; across++) {
        for (Position at : question.walk().stretch(across, question.first() + k)) {
          stretches.add(new Position(at.x(), 0, at.z()));
        }
      }
    }
    var shapes = new LegShapes(question.walk(), question.first(), question.last(), question.deck());
    var legs =
        shapes.of(
            row.legs(),
            row.holds(),
            new LegShapes.Placed(from, row.thick(), row.footingOut()),
            () -> 61);
    var outside =
        LegShapes.capped(legs, new Supports.Across(-2, 2)).stream()
            .flatMap(piece -> piece.columns().stream())
            .map(at -> new Position(at.x(), 0, at.z()))
            .filter(column -> !stretches.contains(column))
            .toList();
    assertFalse(outside.isEmpty());

    SupportAsk blocked = capped(SupportTerrain.flat(40));
    // In the upper layer of the cap, over the top of the leg.
    for (Position at : outside) {
      var cell = new Position(at.x(), 63, at.z());
      blocked.protections.add(new Box(cell, cell));
    }

    assertEquals("protected", blocked.placed().places().getFirst().reason());
  }

  @Test
  void findsWhatALegWouldReplaceUnderHigherRock() {
    var placed = bend("bricks").placed();

    Supports.Place last = placed.places().getLast();
    assertEquals(41, last.wanted());
    assertEquals("unnamed", last.reason());
  }

  @Test
  void findsWhatIsInTheLowestBlockThatALegWouldReplaceUnderHigherRock() {
    // The legs of the other columns of the station end at 41.
    var placed = bend("bricks", 41, 41).placed();

    assertEquals("unnamed", placed.places().getLast().reason());
  }

  @Test
  void findsWaterThatALegWouldStandInUnderHigherRock() {
    var placed = bend("water").placed();

    Supports.Place last = placed.places().getLast();
    assertEquals(41, last.wanted());
    assertEquals("in_water", last.reason());
  }

  @Test
  void takesAStationsHighestBearingFromEveryBlockOfIt() {
    var placed = bend("stone").placed();

    // The block on the high rock is the last of the four.
    assertEquals(
        List.of(OptionalLong.of(51), OptionalLong.of(41)), placed.places().getLast().footings());
  }
}
