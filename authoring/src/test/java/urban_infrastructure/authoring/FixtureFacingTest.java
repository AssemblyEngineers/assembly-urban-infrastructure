package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.junit.jupiter.api.Test;
import urban_infrastructure.authoring.FixtureFacing.Choice;
import urban_infrastructure.authoring.FixtureFacing.Reach;
import urban_infrastructure.authoring.FixtureFacing.Roadway;
import urban_infrastructure.authoring.FixtureFacing.Sides;

/// The rules of `faces = road` on parts and roadways drawn for them.
final class FixtureFacingTest {
  private static final Sides BOTH = new Sides(3, 3);
  private static final Sides LEFT = new Sides(3, Sides.NONE);
  private static final Sides RIGHT = new Sides(Sides.NONE, 3);
  private static final Sides NONE = new Sides(Sides.NONE, Sides.NONE);

  /// Two roadways along x, at z -4 to -2 and 2 to 4, with a median between them.
  private static final Roadway STREET = new Roadway(rows(-4, -2, 2, 4), 8);

  @Test
  void aPartReachesToTheSidesOfItsFootWhereItHasCells() {
    assertEquals(Reach.NEITHER, reach(at(0, 0, 0), at(0, 1, 0), at(1, 1, 0)));
    assertEquals(Reach.RIGHT, reach(at(0, 0, 0), at(0, 1, 0), at(0, 1, 1)));
    assertEquals(Reach.LEFT, reach(at(0, 0, 0), at(0, 1, 0), at(0, 1, -1)));
    assertEquals(Reach.BOTH, reach(at(0, 0, 0), at(0, 1, -1), at(0, 1, 1)));
  }

  @Test
  void theFootOfAPartIsItsLowestCellsWhereverItsOriginIs() {
    // A bench three across on the ground reaches to neither side of itself.
    assertEquals(Reach.NEITHER, reach(at(0, 0, -1), at(0, 0, 0), at(0, 0, 1), at(0, 1, 1)));
    // A post beside the origin with its arm over it reaches to the left of the post.
    assertEquals(Reach.LEFT, reach(at(0, 0, 1), at(0, 1, 1), at(0, 1, 0)));
  }

  @Test
  void aPlaceInAMedianHasRoadwayOnBothSides() {
    assertEquals(new Sides(2, 2), beside(STREET, at(5, 40, 0), Side.EAST));
  }

  @Test
  void aPlaceAtAnOuterEdgeHasRoadwayOnOneSide() {
    // The right of a line that runs east is +z, and of one that runs west -z.
    assertEquals(new Sides(Sides.NONE, 2), beside(STREET, at(5, 40, -6), Side.EAST));
    assertEquals(new Sides(2, Sides.NONE), beside(STREET, at(5, 40, -6), Side.WEST));
    assertEquals(new Sides(2, Sides.NONE), beside(STREET, at(5, 40, 6), Side.EAST));
  }

  @Test
  void aPlacePastTheEndOfTheRoadwayHasNone() {
    assertEquals(NONE, beside(STREET, at(80, 40, 0), Side.EAST));
  }

  @Test
  void aRoadwayAlongZIsFoundFromALineThatRunsSouthOrNorth() {
    var cells = new ArrayList<Position>();
    for (long z = 0; z <= 20; z++) {
      cells.add(at(3, 7, z));
    }
    var road = new Roadway(cells, 8);

    // The right of a line that runs south is -x.
    assertEquals(LEFT, beside(road, at(0, 7, 5), Side.SOUTH));
    assertEquals(RIGHT, beside(road, at(0, 7, 5), Side.NORTH));
  }

  @Test
  void aRoadwayCountsAsFarAcrossAsRoadWithinSays() {
    // The nearest cell is 2 blocks to the right.
    Position at = at(5, 40, -6);

    var near = new Roadway(rows(-4, -2, 2, 4), 2);
    var short1 = new Roadway(rows(-4, -2, 2, 4), 1);

    assertEquals(new Sides(Sides.NONE, 2), beside(near, at, Side.EAST));
    assertEquals(NONE, beside(short1, at, Side.EAST));
  }

  @Test
  void aRoadwayCountsAsMuchHigherOrLowerAsRoadWithinSays() {
    var road = new Roadway(rows(-4, -2, 2, 4), 4);

    for (long y : new long[] {36, 40, 44}) {
      assertEquals(new Sides(Sides.NONE, 2), beside(road, at(5, y, -6), Side.EAST), "at " + y);
    }
    for (long y : new long[] {35, 45}) {
      assertEquals(NONE, beside(road, at(5, y, -6), Side.EAST), "at " + y);
    }
  }

  @Test
  void theNearestCellInReachCountsInWhateverOrderTheCellsCome() {
    // One 2 across is 20 higher, so the one 3 across is the nearest in reach.
    var cells = List.of(at(0, 40, 7), at(0, 60, 2), at(0, 40, 3), at(0, 80, 3));

    var road = new Roadway(cells, 8);

    assertEquals(new Sides(Sides.NONE, 3), beside(road, at(0, 41, 0), Side.EAST));
  }

  @Test
  void theLineBesideAPlaceHasTheRoadWhereNoneIsStraightAcross() {
    // Outside the end of the roadway, 2 blocks to the right of its line.
    Position past = at(80, 40, 2);

    assertEquals(new Sides(Sides.OWN, Sides.NONE), STREET.beside(past, Side.EAST, 2, true));
    assertEquals(new Sides(Sides.NONE, Sides.OWN), STREET.beside(past, Side.EAST, -2, true));
    assertEquals(NONE, STREET.beside(past, Side.EAST, 2, false));
    assertEquals(NONE, STREET.beside(past, Side.EAST, 0, true));
  }

  @Test
  void aPartWithNoFacingStandsWhereThereIsNoRoadway() {
    assertEquals(Optional.of(new Choice(0, Side.EAST)), choose(NONE, Reach.NEITHER));
  }

  @Test
  void aOneSidedPartIsTurnedToTheRoadway() {
    assertEquals(Optional.of(new Choice(0, Side.EAST)), choose(RIGHT, Reach.RIGHT));
    assertEquals(Optional.of(new Choice(0, Side.WEST)), choose(LEFT, Reach.RIGHT));
    assertEquals(Optional.of(new Choice(0, Side.EAST)), choose(LEFT, Reach.LEFT));
    assertEquals(Optional.of(new Choice(0, Side.WEST)), choose(RIGHT, Reach.LEFT));
  }

  @Test
  void aOneSidedPartKeepsItsSideBetweenTwoRoadwaysEquallyNear() {
    assertEquals(Optional.of(new Choice(0, Side.EAST)), choose(BOTH, Reach.RIGHT));
    assertEquals(Optional.of(new Choice(0, Side.EAST)), choose(BOTH, Reach.LEFT));
  }

  @Test
  void aOneSidedPartTurnsToTheNearerOfTwoRoadways() {
    var left = new Sides(2, 3);
    var right = new Sides(3, 2);

    assertEquals(Optional.of(new Choice(0, Side.WEST)), choose(left, Reach.RIGHT));
    assertEquals(Optional.of(new Choice(0, Side.EAST)), choose(left, Reach.LEFT));
    assertEquals(Optional.of(new Choice(0, Side.EAST)), choose(right, Reach.RIGHT));
    assertEquals(Optional.of(new Choice(0, Side.WEST)), choose(right, Reach.LEFT));
  }

  @Test
  void theRoadOfTheLineIsNearerThanAnyOther() {
    assertEquals(
        Optional.of(new Choice(0, Side.WEST)), choose(new Sides(Sides.OWN, 1), Reach.RIGHT));
    assertEquals(
        Optional.of(new Choice(0, Side.WEST)), choose(new Sides(1, Sides.OWN), Reach.LEFT));
  }

  @Test
  void aTwoSidedPartStandsOnlyBetweenTwoRoadways() {
    assertEquals(Optional.of(new Choice(0, Side.EAST)), choose(BOTH, Reach.BOTH));
    assertEquals(Optional.empty(), choose(LEFT, Reach.BOTH));
    assertEquals(Optional.empty(), choose(NONE, Reach.BOTH));
  }

  @Test
  void aPartThatIsNotAllowedGivesWayToItsElseByThatPartsOwnRule() {
    assertEquals(Optional.of(new Choice(1, Side.WEST)), choose(LEFT, Reach.BOTH, Reach.RIGHT));
    assertEquals(Optional.of(new Choice(1, Side.EAST)), choose(NONE, Reach.BOTH, Reach.NEITHER));
    assertEquals(Optional.empty(), choose(NONE, Reach.BOTH, Reach.RIGHT));
    assertEquals(
        Optional.of(new Choice(2, Side.EAST)),
        choose(NONE, Reach.BOTH, Reach.RIGHT, Reach.NEITHER));
  }

  @Test
  void aChainOfElseThatLeadsInACircleEndsBeforeItComesBack() {
    var circle = Map.of("a", "b", "b", "c", "c", "a");

    List<Name> chain =
        FixtureFacing.chain(
            new Name("a"), part -> Optional.ofNullable(circle.get(part.text())).map(Name::new));

    assertEquals(List.of("a", "b", "c"), chain.stream().map(Name::text).toList());
  }

  @Test
  void aPartWithoutBlocksReachesToNeitherSide() {
    assertEquals(Reach.NEITHER, reach());
  }

  private static Reach reach(Position... cells) {
    return FixtureFacing.reach(Set.of(cells));
  }

  private static Sides beside(Roadway road, Position at, Side forward) {
    return road.beside(at, forward, 0, false);
  }

  private static Optional<Choice> choose(Sides sides, Reach... chain) {
    return FixtureFacing.choose(List.of(chain), sides, Side.EAST);
  }

  /// Roadway from x 0 to 40 in two bands of z.
  private static List<Position> rows(long first, long second, long third, long fourth) {
    var cells = new ArrayList<Position>();
    for (long x = 0; x <= 40; x++) {
      for (long z = first; z <= fourth; z++) {
        if (z <= second || z >= third) {
          cells.add(at(x, 40, z));
        }
      }
    }
    return cells;
  }

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }
}
