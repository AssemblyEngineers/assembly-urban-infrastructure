package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.junit.jupiter.api.Test;

/// The columns of legs on made walks of 41 stations. A walk that goes east steps one block south
/// every `run` stations, so that the line of an offset at station `k` is the block at x `k` and z
/// `k / run` plus the offset. A deck 5 wide lies on it, with its surface at 100.
final class LegShapesTest {
  private static final Supports.Deck DECK = deck(-2, 2);

  /// The height of a leg that stays under the road, and of one that rises past it.
  private static final long UNDER = 95;

  private static final long OVER = 105;

  private static Supports.Deck deck(long from, long to) {
    return new Supports.Deck(new Supports.Across(from, to), _ -> 100);
  }

  private static Supports.Walked east(int run) {
    return new Supports.Walked() {
      @Override
      public List<Position> stretch(long across, int station) {
        return List.of(new Position(station, 64, Math.floorDiv(station, run) + across));
      }

      @Override
      public Side facing(int station) {
        return Side.EAST;
      }
    };
  }

  /// A walk that goes south and steps one block east every two stations. Its right is the west.
  private static Supports.Walked south() {
    return new Supports.Walked() {
      @Override
      public List<Position> stretch(long across, int station) {
        return List.of(new Position(Math.floorDiv(station, 2) - across, 64, station));
      }

      @Override
      public Side facing(int station) {
        return Side.SOUTH;
      }
    };
  }

  /// A walk that goes east on a slant for 20 stations and comes back a block to the south, so that
  /// the way out and the way back share the columns of their offsets.
  private static Supports.Walked hairpin() {
    return new Supports.Walked() {
      @Override
      public List<Position> stretch(long across, int station) {
        int x = station <= 20 ? station : 40 - station;
        return List.of(new Position(x, 64, x / 2 + (station <= 20 ? across : 1 - across)));
      }

      @Override
      public Side facing(int station) {
        return station <= 20 ? Side.EAST : Side.WEST;
      }
    };
  }

  private static Supports.Across across(long from, long to) {
    return new Supports.Across(from, to);
  }

  private static List<LegShapes.Shape> shapes(
      Supports.Walked walk,
      Supports.Deck deck,
      List<Supports.Across> legs,
      List<Long> holds,
      LegShapes.Placed place,
      long top) {
    return new LegShapes(walk, 0, 40, deck).of(legs, holds, place, () -> top);
  }

  private static LegShapes.Shape shape(
      Supports.Walked walk, Supports.Across leg, LegShapes.Placed place) {
    return shapes(walk, DECK, List.of(leg), List.of(), place, UNDER).getFirst();
  }

  /// The columns from one x to another and from one z to another.
  private static Set<Position> block(long x0, long x1, long z0, long z1) {
    return LongStream.rangeClosed(x0, x1)
        .boxed()
        .flatMap(x -> LongStream.rangeClosed(z0, z1).mapToObj(z -> new Position(x, 0, z)))
        .collect(Collectors.toSet());
  }

  private static Set<Position> footing(LegShapes.Shape shape) {
    return shape.pieces().stream()
        .flatMap(piece -> piece.columns().stream())
        .map(at -> new Position(at.x(), 0, at.z()))
        .collect(Collectors.toSet());
  }

  @Test
  void leavesALegOfAStraightLineToTheWalksStretches() {
    var leg = shape(east(1000), across(-1, 0), new LegShapes.Placed(4, 4, 1));

    assertFalse(leg.oneByOne());
    assertEquals(block(4, 7, -1, 0), leg.stems());
    assertEquals(block(3, 8, -2, 1), footing(leg));
  }

  @Test
  void standsAsARectangleAlongXAndZOnASlant() {
    var leg = shape(east(2), across(-1, 0), new LegShapes.Placed(4, 4, 0));

    // The middle station is 6, the later of the two, where the leftmost offset is at z 2.
    assertTrue(leg.oneByOne());
    assertEquals(block(4, 7, 2, 3), leg.stems());
  }

  @Test
  void liesToTheSameSideAsAStraightLegWhenItsSizesAreEven() {
    var leg = shape(east(2), across(-2, 1), new LegShapes.Placed(4, 2, 0));

    // Four offsets have the second from the left in the middle: at station 5 it is at z 1.
    assertEquals(block(4, 5, 0, 3), leg.stems());
  }

  @Test
  void turnsWithTheWayTheLineFaces() {
    var leg = shape(south(), across(0, 1), new LegShapes.Placed(4, 4, 0));

    assertEquals(block(2, 3, 4, 7), leg.stems());
  }

  @Test
  void growsItsFootingByWhatTheFootingReachesOutAndCutsItAtTheEnds() {
    var leg = shape(east(2), across(-1, 0), new LegShapes.Placed(0, 2, 1));

    assertEquals(block(0, 2, -2, 1), footing(leg));
  }

  @Test
  void movesALegUnderTheDeckTowardTheLineByTheFewestBlocks() {
    var leg = shape(east(1), across(1, 2), new LegShapes.Placed(4, 2, 1));

    assertEquals(-1, leg.move());
    assertEquals(across(0, 1), leg.offsets());
    assertEquals(block(4, 5, 5, 6), leg.stems());
    assertEquals(block(3, 6, 4, 7), footing(leg));
  }

  @Test
  void movesNoLegThatIsUnderTheDeckAsItIs() {
    var leg = shape(east(1), across(-2, -1), new LegShapes.Placed(4, 2, 0));

    assertEquals(0, leg.move());
    assertEquals(block(4, 5, 3, 4), leg.stems());
  }

  @Test
  void followsTheLineWhereNoMoveBringsALegUnderTheDeck() {
    var leg = shape(east(1), across(-2, 2), new LegShapes.Placed(4, 2, 0));

    assertFalse(leg.oneByOne());
    assertEquals(across(-2, 2), leg.offsets());
    assertEquals(10, leg.stems().size());
    assertTrue(leg.stems().contains(new Position(4, 0, 2)));
  }

  @Test
  void followsTheLineWhereALegWouldMissTheGuideItHolds() {
    var held =
        shapes(
                east(1),
                DECK,
                List.of(across(1, 2)),
                List.of(2L),
                new LegShapes.Placed(4, 2, 0),
                UNDER)
            .getFirst();

    assertFalse(held.oneByOne());
    assertEquals(0, held.move());
  }

  @Test
  void keepsItsRectangleWhereItHasTheGuideItHolds() {
    var held =
        shapes(
                east(2),
                DECK,
                List.of(across(-1, 0)),
                List.of(-1L),
                new LegShapes.Placed(4, 4, 0),
                UNDER)
            .getFirst();

    assertTrue(held.oneByOne());
  }

  @Test
  void followsTheLineWhereALegBesideTheDeckWouldStandOverTheRoad() {
    var leg =
        shapes(east(1), DECK, List.of(across(3, 4)), List.of(), new LegShapes.Placed(4, 4, 0), OVER)
            .getFirst();

    assertFalse(leg.oneByOne());
    assertEquals(8, leg.stems().size());
  }

  @Test
  void standsAsARectangleWhereOnlyWhatIsUnderTheRoadWouldReachTheDeck() {
    var leg =
        shapes(
                east(1),
                DECK,
                List.of(across(3, 4)),
                List.of(),
                new LegShapes.Placed(4, 4, 0),
                UNDER)
            .getFirst();

    assertTrue(leg.oneByOne());
    assertEquals(0, leg.move());
    assertEquals(block(4, 7, 9, 10), leg.stems());
  }

  @Test
  void lowersNoLegWhoseTopIsAtTheSurfaceOfTheRoadOutOfIt() {
    var leg =
        shapes(east(1), DECK, List.of(across(3, 4)), List.of(), new LegShapes.Placed(4, 4, 0), 100)
            .getFirst();

    assertTrue(leg.oneByOne());
  }

  @Test
  void followsTheLineWithEveryLegOfAPlaceWhereOneCannotHaveItsRectangle() {
    var legs =
        shapes(
            east(1),
            DECK,
            List.of(across(-2, -1), across(1, 2)),
            List.of(-2L, 2L),
            new LegShapes.Placed(4, 2, 0),
            UNDER);

    assertFalse(legs.getFirst().oneByOne());
    assertFalse(legs.getLast().oneByOne());
  }

  @Test
  void followsTheLineWhereBringingTwoLegsUnderTheDeckWouldGiveThemAColumnOfBoth() {
    var legs =
        shapes(
            east(1),
            deck(-2, 1),
            List.of(across(-2, -1), across(0, 1)),
            List.of(),
            new LegShapes.Placed(4, 2, 0),
            UNDER);

    assertFalse(legs.getFirst().oneByOne());
    assertFalse(legs.getLast().oneByOne());
  }

  @Test
  void letsTwoFootingsOfAPlaceMeet() {
    var legs =
        shapes(
            east(2),
            DECK,
            List.of(across(-2, -1), across(1, 2)),
            List.of(),
            new LegShapes.Placed(4, 2, 1),
            UNDER);

    assertTrue(legs.getFirst().oneByOne());
    assertTrue(legs.getLast().oneByOne());
    assertFalse(footing(legs.getFirst()).stream().noneMatch(footing(legs.getLast())::contains));
  }

  @Test
  void movesACenterLegUnderTheDeckToWhicheverSideBringsItThere() {
    var legs =
        shapes(
            east(1),
            deck(-1, 0),
            List.of(across(0, 0)),
            List.of(),
            new LegShapes.Placed(4, 2, 0),
            UNDER);

    assertTrue(legs.getFirst().oneByOne());
    assertEquals(-1, legs.getFirst().move());
  }

  @Test
  void letsTwoLegsWhoseOffsetsOverlapShareTheirColumns() {
    var legs =
        shapes(
            east(1),
            deck(-1, 1),
            List.of(across(-2, -1), across(-1, 0)),
            List.of(),
            new LegShapes.Placed(2, 2, 0),
            UNDER);

    assertTrue(legs.getFirst().oneByOne());
    assertTrue(legs.getLast().oneByOne());
  }

  @Test
  void keepsALegOffTheLowerOfTwoRoadsThatPassOneColumn() {
    // The road climbs one block a station, so the way back passes these columns far higher up.
    var climbing = new Supports.Deck(new Supports.Across(-1, 1), station -> 100 + station);

    var legs =
        shapes(
            hairpin(),
            climbing,
            List.of(across(-4, -1)),
            List.of(),
            new LegShapes.Placed(3, 2, 0),
            104);

    assertFalse(legs.getFirst().oneByOne());
  }
}
