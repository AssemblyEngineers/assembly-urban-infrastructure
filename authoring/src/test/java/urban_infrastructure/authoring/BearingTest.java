package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;
import static urban_infrastructure.authoring.StructureType.Kind.TUNNEL;
import static urban_infrastructure.authoring.StructureType.Kind.WALL;
import static urban_infrastructure.authoring.TypeCells.LINE;

import earthworks.authoring.Refusal;
import java.util.List;
import java.util.OptionalLong;
import java.util.function.LongBinaryOperator;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// What each part of a structure does where a column of ground bears nothing.
final class BearingTest {
  /// Ground whose bearing is at `height`, but for the columns where that is the lowest long, which
  /// bear nothing. Its surface is at `top`.
  private record Holed(LongBinaryOperator height, LongBinaryOperator top) implements Ground {
    @Override
    public OptionalLong bearing(long x, long z) {
      long found = height.applyAsLong(x, z);
      return found == Long.MIN_VALUE ? OptionalLong.empty() : OptionalLong.of(found);
    }

    @Override
    public long surface(long x, long z) {
      return top.applyAsLong(x, z);
    }

    @Override
    public Stand stand(SupportPlace place) {
      return Stand.here();
    }

    @Override
    public int abutment(boolean atStart) {
      return 1;
    }

    @Override
    public boolean fallsAway(long x, long z, long top) {
      return false;
    }
  }

  private static Ground holes(LongBinaryOperator height) {
    return new Holed(height, (_, _) -> LINE - 10);
  }

  private static Ground hole(long station) {
    return holes((x, _) -> x == station ? Long.MIN_VALUE : LINE - 10);
  }

  private static TypeCells bridge(Ground ground) {
    return TypeCells.of(
        BRIDGE,
        "abutment = abutment supports = [ { part = pier at = 1/2 } ]",
        16,
        TypeDeck.section(new Name("deck_5")),
        ground,
        TypeRequest.Choices.none());
  }

  private static TypeCells wall(String members, Ground ground) {
    return TypeCells.of(
        WALL,
        "part = stone top_height = 4 " + members,
        16,
        TypeDeck.none(),
        ground,
        TypeRequest.Choices.none());
  }

  private static String stop(Runnable lay) {
    return assertThrows(Refusal.class, lay::run).getMessage();
  }

  @Test
  void aSupportOverAHoleIsLeftOutWhole() {
    TypeCells cells = bridge(hole(8));

    assertEquals("0 deck", cells.column(8, 0));
    assertEquals("no_bearing", cells.layout.line().supports().getFirst().reason());
  }

  private static String left(TypeCells cells) {
    return cells.layout.line().supports().getFirst().reason();
  }

  private static Ground holeAt(long station, long across) {
    return holes((x, z) -> x == station && z == across ? Long.MIN_VALUE : LINE - 10);
  }

  private static TypeCells pier(String members, Ground ground) {
    return TypeCells.of(
        BRIDGE,
        "abutment = abutment supports = [ { part = pier at = 1/2 " + members + " } ]",
        16,
        TypeDeck.section(new Name("deck_5")),
        ground,
        TypeRequest.Choices.none());
  }

  @Test
  void aSupportWithOneLegOverAHoleIsLeftOut() {
    for (long across : new long[] {-3, 3}) {
      TypeCells cells = pier("side = both across = 2", holeAt(8, across));

      assertEquals("no_bearing", left(cells), "hole at " + across);
      assertEquals("", cells.column(8, -across), "the other leg");
    }
  }

  @Test
  void aSupportWithOnlyItsFootingOverAHoleIsLeftOut() {
    String footed = "footing = footing footing_out = 2";

    assertEquals("no_bearing", left(pier(footed, holeAt(10, 0))));
    assertEquals("no_bearing", left(pier(footed, holeAt(8, 2))));
  }

  /// On a slant a stretch can be two blocks. This pier stands on stations 15 and 16, and the
  /// stretch of station 15 on its outer column is at x 8 and 9, z 6.
  @Test
  void aSupportOverOneBlockOfAStretchThatDoesNotBearIsLeftOut() {
    TypeCells cells =
        TypeCells.on(
            TypeSite.line(
                List.of(new Position(0, 64, 0), new Position(16, 64, 16)), List.of(0L, 0L)),
            BRIDGE,
            "abutment = abutment"
                + " supports = [ { part = pier at = 1/2 side = left across = 1 } ]",
            TypeDeck.section(new Name("deck_5")),
            holeAt(9, 6),
            TypeRequest.Choices.none());

    assertEquals("no_bearing", left(cells));
  }

  /// Ground with a hole at one station that moves every support 3 stations on and asks for
  /// abutments 3 stations long.
  private static Ground moving(long station) {
    Ground holed = hole(station);
    return new Ground() {
      @Override
      public OptionalLong bearing(long x, long z) {
        return holed.bearing(x, z);
      }

      @Override
      public long surface(long x, long z) {
        return holed.surface(x, z);
      }

      @Override
      public Stand stand(SupportPlace place) {
        return Stand.moved(3, "moved");
      }

      @Override
      public int abutment(boolean atStart) {
        return 3;
      }

      @Override
      public boolean fallsAway(long x, long z, long top) {
        return false;
      }
    };
  }

  @Test
  void aSupportIsTriedWhereTheGroundMovesIt() {
    assertEquals("moved", left(pier("", moving(8))));
    assertEquals("no_bearing", left(pier("", moving(11))));
  }

  @Test
  void anAbutmentStandsWhileOneColumnOfItBears() {
    assertEquals("0 deck", bridge(moving(2)).column(2, 0));
  }

  @Test
  void anAbutmentWithNoBearingStops() {
    assertEquals(
        "The ground bears nothing under the abutment at station 0.", stop(() -> bridge(hole(0))));
  }

  @Test
  void aColumnOfAWallOverAHoleStops() {
    assertEquals(
        "The ground bears nothing under a column of the wall at station 8.",
        stop(() -> wall("", hole(8))));
  }

  @Test
  void aBatteredFaceThatWouldStandOverAHoleStops() {
    Ground front = holes((_, z) -> z == 1 ? Long.MIN_VALUE : LINE - 10);

    assertEquals(
        "The ground bears nothing under a column of the wall at station 0.",
        stop(() -> wall("batter = 1/4", front)));
  }

  /// A hill as real ground is: rock 10 blocks under the line, and a surface of its own over it.
  private static Ground hill(LongBinaryOperator surface) {
    return new TypeCells.Uneven((_, _) -> LINE - 10, surface, 0, false);
  }

  @Test
  void thereIsNoWallAndNoCopingWhereTheGroundStandsAtOrAboveItsTop() {
    Ground hill =
        hill((x, _) -> x == 8 ? LINE + 10 : x == 10 ? LINE + 4 : x == 12 ? LINE + 3 : LINE - 10);

    TypeCells cells = wall("coping = coping", hill);

    assertEquals("", cells.column(8, 0));
    assertEquals("", cells.column(10, 0));
    assertEquals("-9..4 stone, 5 coping", cells.column(12, 0));
    assertEquals("-9..4 stone, 5 coping", cells.column(7, 0));
  }

  @Test
  void aReturnHasNoCopingOverAColumnThatIsNotThere() {
    Ground ground =
        new TypeCells.Uneven(
            (_, _) -> LINE - 10, (x, z) -> x == 0 && z == -4 ? LINE + 10 : LINE - 10, 0, true);

    TypeCells cells = wall("coping = coping returns = 3", ground);

    assertEquals("", cells.column(0, -4));
    assertEquals("-9..4 stone, 5 coping", cells.column(0, -3));
  }

  @Test
  void aBatteredFaceThatDoesNotReachTheTopHasNoCoping() {
    TypeCells cells = wall("coping = coping batter = 1/2", hill((_, _) -> LINE - 10));

    assertEquals("-9..4 stone, 5 coping", cells.column(8, 0));
    assertEquals("-9..2 stone", cells.column(8, 1));
  }

  @Test
  void aBatteredFaceThatStopsInAHillOverNothingThatBearsDoesNotStop() {
    Ground holed =
        new Holed(
            (_, z) -> z == 1 ? Long.MIN_VALUE : LINE - 10,
            (_, z) -> z == 1 ? LINE + 10 : LINE - 10);

    assertEquals("-9..4 stone", wall("batter = 1/4", holed).column(8, 0));
  }

  @Test
  void aBatteredFaceThatNeedNotStandOverAHoleDoesNotStop() {
    // Rock stands higher than the face's first step would reach, so the face ends there.
    Ground holed =
        new Holed(
            (_, z) -> z == 1 ? Long.MIN_VALUE : LINE + 2, (_, z) -> z == 1 ? LINE + 10 : LINE + 3);
    Ground bank = new Holed((_, z) -> z == 1 ? Long.MIN_VALUE : LINE + 2, (_, _) -> LINE + 3);

    assertEquals("3..4 stone", wall("batter = 1/4", holed).column(8, 0));
    assertEquals("3..4 stone", wall("batter = 1/4", bank).column(8, 0));
  }

  @Test
  void aStepOfABatterInFrontOfABuriedWallHasNoCoping() {
    Ground bank = hill((_, z) -> z < 1 ? LINE + 10 : LINE - 10);

    TypeCells cells = wall("coping = coping coping_out = 1 batter = 1/4", bank);

    assertEquals("", cells.column(8, 0));
    assertEquals("-9..0 stone", cells.column(8, 1));
  }

  @Test
  void aWallThatIsNotThereHasNoFootingBesideIt() {
    TypeCells cells = wall("footing = footing", hill((x, _) -> x == 8 ? LINE + 10 : LINE - 10));

    assertEquals("", cells.column(8, 1));
    assertEquals("", cells.column(8, -3));
    assertEquals("-9 footing", cells.column(7, 1));
  }

  /// The braces are not what is wrong with the wall that has them, so the stop does not name them.
  @Test
  void aWallBuriedAlongItsWholeLineStops() {
    String buried =
        "The wall would set no block: the ground stands at or above its top along the whole line."
            + " Raise its top or move the line.";
    Ground hill = hill((_, _) -> LINE + 4);
    assertEquals(buried, stop(() -> wall("coping = coping footing = footing", hill)));
    assertEquals(buried, stop(() -> wall("guides = [ { name = a up = 2 } ]", hill)));
    assertEquals(
        buried,
        stop(() ->
            wall(
                "guides = [ { name = a }, { name = b side = right across = 2 } ]"
                    + " braces = [ { brace = web from = a to = b every = 3 } ]",
                hill)));
    // One station of wall is enough.
    assertEquals("", wall("", hill((x, _) -> x == 8 ? LINE - 10 : LINE + 4)).column(0, 0));
  }

  private static TypeCells slanted(Ground ground) {
    return TypeCells.on(
        TypeSite.line(List.of(new Position(0, 64, 0), new Position(16, 64, 16)), List.of(0L, 0L)),
        WALL,
        "part = stone top_height = 4",
        TypeDeck.none(),
        ground,
        TypeRequest.Choices.none());
  }

  /// On a slant a station's stretch on an offset can be two blocks. That of station 6 behind this
  /// wall is at x 3 and 4, z 2, and the block at x 3 is also the whole stretch of station 5.
  @Test
  void aSlantedWallStopsOverOneBlockOfAStretchThatDoesNotBear() {
    Ground holed = holes((x, z) -> x == 4 && z == 2 ? Long.MIN_VALUE : LINE - 10);

    assertEquals(
        "The ground bears nothing under a column of the wall at station 6.",
        stop(() -> slanted(holed)));
  }

  private static TypeCells headwall(Ground ground) {
    return TypeCells.of(
        TUNNEL,
        "clear_width = 3 clear_height = 3 portal_form = headwall lining = [ { part = stone } ]",
        16,
        TypeDeck.none(),
        ground,
        TypeRequest.Choices.none());
  }

  @Test
  void aHeadwallOverNothingThatBearsStops() {
    Ground holed = holes((x, z) -> x == 0 && z == 3 ? Long.MIN_VALUE : LINE - 10);

    assertEquals(
        "The ground bears nothing under the headwall at station 0.", stop(() -> headwall(holed)));
  }
}
