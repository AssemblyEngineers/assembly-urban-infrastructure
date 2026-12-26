package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.StructureType.Kind.WALL;
import static urban_infrastructure.authoring.TypeCells.BED;
import static urban_infrastructure.authoring.TypeCells.LINE;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.LongBinaryOperator;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;

/// The rules of a wall that only show when the ground differs from column to column, or when the
/// structure says something in place of its type.
final class WallRuleTest {
  private static TypeCells wall(String members, Ground ground) {
    return wall(members, ground, TypeRequest.Choices.none());
  }

  private static TypeCells wall(String members, Ground ground, TypeRequest.Choices choices) {
    return TypeCells.of(WALL, "part = stone " + members, 16, TypeDeck.none(), ground, choices);
  }

  /// Ground 10 blocks under the line whose highest natural block differs by column.
  private static Ground crest(LongBinaryOperator crest) {
    return new TypeCells.Uneven((_, _) -> LINE - 10, crest, 0, false);
  }

  private static Ground bed(LongBinaryOperator bed) {
    return new TypeCells.Uneven(bed, LINE, 0, false);
  }

  @Test
  void theCrestIsAlsoLookedForInFrontOfTheWall() {
    Ground front = crest((_, z) -> z == 1 ? LINE + 3 : LINE + 1);

    assertEquals("-9..3 stone", wall("", front).column(8, 0));
  }

  @Test
  void whatAWallSaysAboutItsTopWinsOverItsType() {
    Ground crest = crest((_, z) -> z == 1 || z == -2 ? LINE + 2 : LINE - 5);
    var height = choices(Optional.empty(), OptionalLong.empty(), OptionalLong.of(6));
    var line = choices(Optional.of("line"), OptionalLong.empty(), OptionalLong.empty());
    var up = choices(Optional.empty(), OptionalLong.of(2), OptionalLong.empty());

    assertEquals("-9..6 stone", wall("top_height = 4", crest, height).column(8, 0));
    assertEquals("-9..0 stone", wall("", crest, line).column(8, 0));
    assertEquals("-9..4 stone", wall("top_up = 1", crest, up).column(8, 0));
  }

  @Test
  void theReturnsAWallSaysWinOverItsType() {
    var falls = new TypeCells.Uneven((_, _) -> LINE - 10, LINE - 10, 0, true);
    var returns =
        new TypeRequest.Choices(
            OptionalLong.empty(),
            Optional.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            OptionalLong.of(3),
            Optional.empty());

    TypeCells cells = wall("top_height = 4 returns = 6", falls, returns);

    assertEquals("-9..4 stone", cells.column(0, -4));
    assertEquals("", cells.column(0, -5));
  }

  @Test
  void eachColumnGoesDownToItsOwnBearing() {
    TypeCells cells = wall("top_height = 4", bed((_, z) -> z < 0 ? LINE - 6 : LINE - 10));

    assertEquals("-9..4 stone", cells.column(8, 0));
    assertEquals("-5..4 stone", cells.column(8, -1));
  }

  /// The stretch of a station outside a corner is several cells, and each goes down to its own
  /// bearing: one that the sweep of the stretch does not reach is set by itself.
  @Test
  void eachBlockColumnOfAStretchGoesDownToItsOwnBearing() {
    StructureLine corner =
        TypeSite.line(
            List.of(new Position(0, 64, 0), new Position(8, 64, 0), new Position(8, 64, 8)),
            List.of(0L, 0L, 0L));
    Ground step = bed((x, z) -> x == 9 && z == -1 ? LINE - 12 : LINE - 10);

    TypeCells cells =
        TypeCells.on(
            corner,
            WALL,
            "part = stone top_height = 4",
            TypeDeck.none(),
            step,
            TypeRequest.Choices.none());

    assertEquals("-9..4 stone", cells.column(9, -1));
    assertEquals(
        List.of(new Position(9, LINE - 11, -1), new Position(9, LINE - 10, -1)),
        cells.layout.cells().stream().map(SolvedCell::at).toList());
  }

  @Test
  void coursesCountedFromTheFootCountFromTheFootOfTheFront() {
    TypeCells cells =
        wall(
            "top_height = 4 batter = 1/4 courses = [ { part = plinth from = foot } ]",
            bed((_, z) -> z >= 3 ? LINE - 12 : LINE - 10));

    assertEquals("-9..4 stone", cells.column(8, 0));
    assertEquals("-11 plinth, -10..-8 stone", cells.column(8, 3));
  }

  @Test
  void coursesCountedFromTheFootStartAboveTheFooting() {
    TypeCells cells =
        wall(
            "top_height = 4 footing = footing footing_deep = 2"
                + " courses = [ { part = plinth from = foot } ]",
            BED);

    assertEquals("-9..-8 footing, -7 plinth, -6..4 stone", cells.column(8, 0));
  }

  @Test
  void aFootingReachesPastTheFootOfABatteredFace() {
    TypeCells cells =
        wall("top_height = 4 batter = 1/4 footing = footing footing_deep = 2 footing_out = 1", BED);

    assertEquals("-9..-8 footing", cells.column(8, 4));
  }

  /// A wall with a batter both ways and a footing 3 deep that reaches 2 past its foot, as a std_dam
  /// has.
  private static final String WIDE_FOOT =
      "thick = 4 batter = 1/2 batter_back = 1/8 top = line footing = footing footing_out = 2"
          + " footing_deep = 3";

  /// Ground whose surface is 8 under the line, with 2 blocks of soil on what bears.
  private static final Ground SOIL = new TypeCells.Uneven((_, _) -> LINE - 11, LINE - 8, 0, false);

  /// The batter comes down to one course in the soil five out, between the foot and the footing.
  @Test
  void aStepShallowerThanTheFootingGetsItsCourses() {
    TypeCells cells = wall(WIDE_FOOT, SOIL);

    assertEquals("-10..-8 footing, -7..-6 stone", cells.whole(8, 3));
    for (long across = 4; across <= 7; across++) {
      assertEquals("-10..-8 footing", cells.whole(8, across), "offset " + across);
    }
  }

  /// A footing deeper than the soil stands out of the ground, and the steps inside it come up with
  /// it, at the front and at the back.
  @Test
  void theStepsOfBothSidesComeUpToADeeperFooting() {
    TypeCells cells = wall(WIDE_FOOT.replace("footing_deep = 3", "footing_deep = 4"), SOIL);

    assertEquals("-10..-7 footing, -6 stone", cells.whole(8, 3));
    assertEquals("-10..-7 footing", cells.whole(8, 4));
    assertEquals("-10..-7 footing", cells.whole(8, 5));
    assertEquals("-10..-7 footing", cells.whole(8, -4));
    assertEquals("-10..-7 footing", cells.whole(8, -5));
  }

  @Test
  void aStepOnShallowBearingComesUpToTheFootingBesideIt() {
    Ground rock = new TypeCells.Uneven((_, _) -> LINE - 8, LINE - 8, 0, false);

    TypeCells cells = wall(WIDE_FOOT, rock);

    assertEquals("-7..-5 footing, -4 stone", cells.whole(8, 2));
    assertEquals("-7..-5 footing", cells.whole(8, 3));
    assertEquals("-7..-5 footing", cells.whole(8, 4));
  }

  /// Ground at the top of the wall leaves the steps of the batter out. They get the footing's
  /// courses, and the wall stands in their columns, which the earthwork's formation reads.
  @Test
  void aStepThatTheGroundBuriesGetsTheFootingsCourses() {
    Ground buried =
        new TypeCells.Uneven(
            (_, _) -> LINE - 11, (_, z) -> z >= 1 && z <= 5 ? LINE : LINE - 8, 0, false);

    TypeCells cells = wall(WIDE_FOOT, buried);

    for (long across = 1; across <= 7; across++) {
      assertEquals("-10..-8 footing", cells.whole(8, across), "offset " + across);
      assertTrue(cells.layout.wallColumns().contains(new Position(8, 0, across)));
    }
  }

  @Test
  void aBuriedStepWithBearingOverTheFootingsCoursesStaysOut() {
    Ground ledge =
        new TypeCells.Uneven(
            (_, z) -> z == 2 ? LINE - 6 : LINE - 11, (_, z) -> z == 2 ? LINE : LINE - 8, 0, false);

    TypeCells cells = wall(WIDE_FOOT, ledge);

    assertEquals("", cells.whole(8, 2));
    assertFalse(cells.layout.wallColumns().contains(new Position(8, 0, 2)));
    assertEquals("-10..-8 footing, -7..-6 stone", cells.whole(8, 3));
  }

  /// Where the ground drops under one station, the footing there ends lower than beside it. The
  /// steps of the stations beside it come up, and the column between them does too.
  @Test
  void aColumnBetweenTwoThatCameUpComesUpToo() {
    Ground pit = new TypeCells.Uneven((x, _) -> x == 8 ? LINE - 13 : LINE - 11, LINE - 8, 0, false);

    TypeCells cells = wall(WIDE_FOOT, pit);

    assertEquals("-10..-8 footing", cells.whole(7, 5));
    assertEquals("-12..-10 footing, -9..-8 stone", cells.whole(8, 5));
  }

  /// Under a deck that climbs on a slant, a step that comes up to the footing is still no higher
  /// than the deck over it allows, which is two blocks under its nearest station.
  @Test
  void aStepThatComesUpStaysUnderTheDeck() {
    StructureLine climbing =
        TypeSite.line(List.of(new Position(0, 64, 0), new Position(16, 72, 12)), List.of(0L, 0L));
    var under = choices(Optional.empty(), OptionalLong.empty(), OptionalLong.of(-2));

    TypeLayout layout =
        TypeCells.on(
                climbing,
                WALL,
                "part = stone thick = 2 batter = 1/2 footing = footing footing_out = 2"
                    + " footing_deep = 64",
                TypeDeck.carried(5, 1),
                SOIL,
                under)
            .layout;

    var built = new ArrayList<Position>();
    Lowered swept = (Lowered) TypeSite.engine().apply(List.of(layout.forms().getFirst()));
    built.addAll(swept.cells().keySet());
    layout.cells().forEach(cell -> built.add(cell.at()));
    List<Position> stations = climbing.stations();
    Map<Position, Integer> first = HostLine.firstStations(stations, 0, stations.size() - 1);
    Map<Position, Long> deck = new HashMap<>();
    climbing
        .line()
        .path()
        .band(-2, 2)
        .forEach(cell -> {
          Position at = cell.at();
          long height = stations.get(HostLine.nearest(at, first)).y();
          deck.put(new Position(at.x(), 0, at.z()), height);
        });
    for (Position at : built) {
      Long over = deck.get(new Position(at.x(), 0, at.z()));
      assertTrue(over == null || at.y() <= over - 2, at + " under a deck at " + over);
    }
  }

  @Test
  void aReturnHasTheCopingOfTheWall() {
    var falls = new TypeCells.Uneven((_, _) -> LINE - 10, LINE - 10, 0, true);

    TypeCells cells = wall("top_height = 4 returns = 3 coping = coping", falls);

    assertEquals("-9..4 stone, 5 coping", cells.column(0, -4));
  }

  @Test
  void aReturnClimbsWithTheTopOfTheStationsItStandsOn() {
    var falls =
        new TypeCells.Uneven(
            (_, _) -> LINE - 10,
            (x, z) -> z == 1 || z == -2 ? (x == 0 ? LINE + 2 : LINE) : LINE - 5,
            0,
            true);

    TypeCells cells = wall("returns = 3", falls);

    assertEquals("-9..2 stone", cells.column(0, -3));
    assertEquals("-9..0 stone", cells.column(1, -3));
  }

  @Test
  void aWallShorterThanTheLeastOfASupportHasOneInItsMiddle() {
    TypeCells cells =
        TypeCells.of(
            WALL,
            "part = stone top_height = 4 supports = [ { part = pier every = 8 long = 1 wide = 1"
                + " across = 1 } ]",
            2);

    assertEquals(List.of(1L), cells.stations(2, 4, 1, "pier"));
  }

  @Test
  void aBlockKeepsTheStateTheKitGivesIt() {
    TypeLayout layout = TypeCells.of(WALL, "part = sill top_height = 4", 2).layout;

    var part = layout.line().sweep().keys().getFirst().sections().getFirst().part();

    assertEquals(Map.of("half", "top"), part.content().properties());
  }

  private static TypeRequest.Choices choices(
      Optional<String> top, OptionalLong topUp, OptionalLong topHeight) {
    return new TypeRequest.Choices(
        OptionalLong.empty(), top, topUp, topHeight, OptionalLong.empty(), Optional.empty());
  }
}
