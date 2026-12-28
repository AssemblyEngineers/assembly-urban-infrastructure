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
import java.util.function.BiPredicate;
import java.util.function.LongBinaryOperator;
import java.util.stream.LongStream;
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
    TypeCells cells = wall(WIDE_FOOT + " coping = coping", SOIL);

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

    // With a back battered as the front is, more than one step of it has to come up.
    TypeCells both =
        wall(
            WIDE_FOOT
                .replace("footing_deep = 3", "footing_deep = 4")
                .replace("batter_back = 1/8", "batter_back = 1/2"),
            SOIL);
    assertEquals("-10..-7 footing", both.whole(8, -7));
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
            (_, _) -> LINE - 11, (_, z) -> z == -4 || z >= 1 && z <= 5 ? LINE : LINE - 8, 0, false);

    TypeCells cells = wall(WIDE_FOOT, buried);

    assertEquals("-10..-8 footing", cells.whole(8, -4));
    for (long across = 1; across <= 7; across++) {
      assertEquals("-10..-8 footing", cells.whole(8, across), "offset " + across);
      assertTrue(cells.layout.wallColumns().contains(new Position(8, 0, across)));
    }
    assertEquals(List.of(1L, 2L, 3L, 4L, 5L), offsets(cells.layout.wallSteps()));
  }

  /// The steps that the ground buries are listed apart from the footing past them, whose ground the
  /// formation of a quay holds.
  @Test
  void theBuriedStepsOfAQuayAreNotItsToes() {
    assertBuriedSteps("1/2", 3);
    assertBuriedSteps("1", 7);
  }

  private static void assertBuriedSteps(String batter, long reach) {
    Ground level = new TypeCells.Uneven((_, _) -> LINE - 8, LINE, 0, false);

    TypeCells cells =
        wall(
            "top = line thick = 3 batter = "
                + batter
                + " footing = footing footing_deep = 2 faces = back holds = water",
            level);

    assertEquals(
        LongStream.rangeClosed(1, reach).boxed().toList(), offsets(cells.layout.wallSteps()));
    assertEquals(List.of(reach + 1), offsets(cells.layout.wallToes()));
  }

  private static List<Long> offsets(List<Position> columns) {
    return columns.stream().filter(at -> at.x() == 8).map(Position::z).sorted().toList();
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

    TypeCells cells = wall(WIDE_FOOT + " coping = coping", pit);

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

  private static final Ground FALLING = new TypeCells.Uneven((_, _) -> LINE - 8, LINE - 4, 0, true);

  /// The returns of a wall of 5 stations stand one column apart. That column is the ground they
  /// hold, not a slot, so it has its footing and nothing over it.
  @Test
  void theSpaceBetweenTheReturnsOfAShortWallStaysOpen() {
    TypeCells cells =
        TypeCells.of(
            WALL,
            "part = stone top = line coping = coping footing = footing",
            4,
            TypeDeck.none(),
            FALLING,
            TypeRequest.Choices.none());

    assertEquals("-7 footing", cells.whole(2, -2));
    assertEquals("", cells.whole(2, -3));
    assertEquals("", cells.whole(2, -4));
    assertEquals("-7 footing, -6..0 stone, 1 coping", cells.whole(1, -3));
    assertEquals("-7 footing, -6..0 stone, 1 coping", cells.whole(3, -3));
  }

  /// On this slant a slot of the end return is closed beside the space between the two returns. It
  /// is part of that return from then on, so the closing does not go on from it across that space.
  @Test
  void aClosedSlotOfAReturnDoesNotCarryItOverToTheOtherReturn() {
    StructureLine line =
        TypeSite.line(List.of(new Position(0, 64, 0), new Position(4, 64, 3)), List.of(0L, 0L));

    TypeLayout layout =
        TypeCells.on(
                line,
                WALL,
                "part = stone top = line thick = 3 coping = coping footing = footing returns = 4",
                TypeDeck.none(),
                FALLING,
                TypeRequest.Choices.none())
            .layout;

    assertEquals("-7 footing", TypeCells.lowered(layout, 4, -1));
    assertEquals("-7 footing", TypeCells.lowered(layout, 4, -2));
  }

  /// A buttress of a slanted wall stands where the closing of a slot would lay the wall's block,
  /// and keeps the cell.
  @Test
  void aClosedSlotTakesNoCellFromASupport() {
    StructureLine line =
        TypeSite.line(List.of(new Position(0, 64, 0), new Position(8, 64, 7)), List.of(0L, 0L));

    TypeLayout layout =
        TypeCells.on(
                line,
                WALL,
                "part = stone top = line thick = 1 batter = 1/2 coping = coping footing = footing"
                    + " footing_deep = 2 returns = 3"
                    + " supports = [{ part = pier every = 4 side = right across = 1 }]",
                TypeDeck.none(),
                FALLING,
                TypeRequest.Choices.none())
            .layout;

    assertEquals("-7..-6 footing, -5..0 pier, 1 coping", TypeCells.lowered(layout, 7, 5));
  }

  /// In the corner between a wall and its return on a slant, the coping of both hangs over columns
  /// of footing. The column between two of those gets none, though both are under some.
  @Test
  void noCopingLandsOnTheFootingBesideAReturn() {
    StructureLine diagonal =
        TypeSite.line(List.of(new Position(12, 64, 12), new Position(24, 64, 24)), List.of(0L, 0L));

    TypeLayout layout =
        TypeCells.on(
                diagonal,
                WALL,
                // The `battered_retaining` of docs/types.md.
                """
                part = wall top = line thick = 2 batter = 1/8
                courses = [
                  { part = band deep = 1 from = top every = 5 },
                  { part = plinth deep = 2 from = foot }
                ]
                coping = coping coping_out = 1 footing = footing footing_deep = 2 returns = 4
                faces = back
                guides = [{ name = crown side = right base = top }]
                slots = [{ name = coping follows = crown up = 2 every = 1 }]
                """,
                TypeDeck.none(),
                FALLING,
                TypeRequest.Choices.none())
            .layout;

    var coping = new ArrayList<String>();
    for (long x = 4; x <= 32; x++) {
      for (long z = 4; z <= 32; z++) {
        String column = TypeCells.lowered(layout, x, z);
        if (column.contains("coping") && !column.endsWith("1 coping")) {
          coping.add(x + " " + z + ": " + column);
        }
      }
    }
    assertEquals(List.of(), coping);
  }

  private static final String COPED = "part = stone coping = coping footing = footing top_up = 1";

  private static TypeCells slanted(String members, Ground ground) {
    StructureLine line =
        TypeSite.line(List.of(new Position(0, 64, 0), new Position(16, 64, 7)), List.of(0L, 0L));
    return TypeCells.on(line, WALL, members, TypeDeck.none(), ground, TypeRequest.Choices.none());
  }

  /// On a slant the stairs of the wall's back and of its return meet with a column between them
  /// that neither has, where the footing would be all there is.
  @Test
  void aSlantedReturnMeetsItsWallWithNoSlot() {
    Ground falling = new TypeCells.Uneven((_, _) -> LINE - 11, LINE - 8, 0, true);

    TypeLayout layout = slanted(COPED, falling).layout;

    String corner = TypeCells.lowered(layout, 14, 4);
    assertEquals(TypeCells.lowered(layout, 13, 4), corner);
    assertEquals(TypeCells.lowered(layout, 15, 4), corner);
    assertTrue(layout.wallColumns().contains(new Position(14, 0, 4)));
  }

  /// What an earthwork brings up or digs out beside a wall changes nothing in such a column, since
  /// the wall is solved again over it and has to come out the same.
  @Test
  void theGroundOverACornerChangesNothingInIt() {
    Ground falling = new TypeCells.Uneven((_, _) -> LINE - 11, LINE - 8, 0, true);
    String corner =
        TypeCells.lowered(
            slanted(COPED.replace("top_up = 1", "top = line"), falling).layout, 14, 4);

    for (long surface : new long[] {LINE - 10, LINE - 7, LINE + 3}) {
      Ground made =
          new TypeCells.Uneven(
              (_, _) -> LINE - 11, (x, z) -> x == 14 && z == 4 ? surface : LINE - 8, 0, true);

      assertEquals(
          corner,
          TypeCells.lowered(
              slanted(COPED.replace("top_up = 1", "top = line"), made).layout, 14, 4));
    }
  }

  /// A column lower than both beside it because the ground it follows dips there is no notch.
  @Test
  void aTopThatFollowsADipIsNotFilled() {
    Ground dip =
        new TypeCells.Uneven(
            (_, _) -> LINE - 13, (x, _) -> x == 8 ? LINE - 10 : LINE - 8, 0, false);

    TypeCells cells = wall("part = stone thick = 1 footing = footing top_up = 1", dip);

    assertEquals("-12 footing, -11..-9 stone", cells.whole(8, 0));
    assertEquals("-12 footing, -11..-7 stone", cells.whole(7, 0));
  }

  /// A footing deep enough to reach the top fills the corner of itself, and the coping goes on over
  /// it.
  @Test
  void aCornerThatTheFootingFillsIsCoped() {
    Ground falling = new TypeCells.Uneven((_, _) -> LINE - 11, LINE - 8, 0, true);

    TypeLayout layout = slanted(COPED + " footing_deep = 4", falling).layout;

    assertEquals("-10..-7 footing, -6 coping", TypeCells.lowered(layout, 14, 4));
  }

  @Test
  void aCornerOverNothingStaysOpen() {
    Ground shaft =
        new Falling((x, z) -> x == 14 && z == 4, (_, _) -> LINE - 11, (_, _) -> LINE - 8);

    TypeLayout layout = slanted(COPED, shaft).layout;

    assertEquals("", TypeCells.lowered(layout, 14, 4));
  }

  /// A valley along the line, that falls one block for each station toward its middle.
  private static Ground valley() {
    LongBinaryOperator crest = (x, _) -> LINE - 12 + Math.min(10, Math.abs(x - 8));
    return new Falling((_, _) -> false, (x, z) -> crest.applyAsLong(x, z) - 2, crest);
  }

  /// A dam bent in the middle of a valley that climbs one block at a time.
  private static TypeLayout bentDam(String more) {
    return bentDam(more, false);
  }

  private static TypeLayout bentDam(String more, boolean hillside) {
    StructureLine line =
        TypeSite.line(
            List.of(new Position(0, 64, 7), new Position(14, 64, 0), new Position(28, 64, 7)),
            List.of(0L, 0L, 0L));
    LongBinaryOperator ground = (x, _) -> LINE - 8 + Math.max(0, Math.abs(x - 14) - 6);
    LongBinaryOperator surface =
        (x, z) -> ground.applyAsLong(x, z) + (hillside && x == 5 && z == 9 ? 1 : 0);
    Ground valley = new Falling((_, _) -> false, (x, z) -> ground.applyAsLong(x, z) - 3, surface);
    return TypeCells.on(
            line,
            WALL,
            "part = stone " + WIDE_FOOT + " returns = 0 " + more,
            TypeDeck.none(),
            valley,
            TypeRequest.Choices.none())
        .layout;
  }

  @Test
  void theFootingComesUpThroughTwoColumnsOfGroundInsideItsEdge() {
    TypeLayout layout = bentDam("");

    assertEquals("-7..-5 footing", TypeCells.lowered(layout, 5, 8));
    assertEquals("-7..-5 footing", TypeCells.lowered(layout, 5, 9));
    assertEquals("-7..-5 footing", TypeCells.lowered(layout, 5, 10));
    assertEquals("-5..-3 footing", TypeCells.lowered(layout, 3, 8));
    assertEquals("-5..-3 footing", TypeCells.lowered(layout, 3, 9));
  }

  @Test
  void aBentDamKeepsItsFootingBuriedUnderLongHumpsAndPastTheLastExposedColumn() {
    StructureLine line =
        TypeSite.line(
            List.of(new Position(0, 64, 4), new Position(8, 64, 0), new Position(36, 64, 0)),
            List.of(0L, 0L, 0L));
    for (int width : List.of(3, 6, 12)) {
      Ground hump =
          new TypeCells.Uneven(
              (_, _) -> LINE - 11,
              (x, z) ->
                  z == 6 && x >= 14 && x < 14 + width || z >= 6 && x >= 35 ? LINE - 7 : LINE - 8,
              0,
              false);
      TypeLayout layout =
          TypeCells.on(
                  line,
                  WALL,
                  "part = stone " + WIDE_FOOT + " returns = 0",
                  TypeDeck.none(),
                  hump,
                  TypeRequest.Choices.none())
              .layout;

      for (int x = 13; x <= 14 + width; x++) {
        assertEquals("-10..-8 footing", TypeCells.lowered(layout, x, 6), "width " + width);
        assertEquals("-10..-8 footing", TypeCells.lowered(layout, x, 7), "width " + width);
      }
      assertEquals("-10..-8 footing", TypeCells.lowered(layout, 35, 7));
      assertEquals("-10..-8 footing", TypeCells.lowered(layout, 36, 7));
    }
  }

  @Test
  void aFilledPocketClosesTheNotchBesideItsHigherEnd() {
    TypeLayout layout = bentDam("", true);

    assertTrue(TypeCells.lowered(layout, 5, 7).endsWith("-4 stone"));
    assertEquals("-7..-5 footing, -4 stone", TypeCells.lowered(layout, 5, 8));
    assertEquals("-7..-5 footing, -4 stone", TypeCells.lowered(layout, 5, 9));
  }

  @Test
  void aPierKeepsItsCellsInsideThePocket() {
    TypeLayout layout =
        bentDam("supports = [{ part = pier every = 2 long = 2 wide = 2 side = right across = 5 }]");

    assertEquals("-7..-6 footing, -5..0 pier", TypeCells.lowered(layout, 5, 8));
    assertEquals("-7..0 pier", TypeCells.lowered(layout, 5, 9));
  }

  @Test
  void theGroundOverAStraightFootingKeepsItsShape() {
    Ground rise =
        new TypeCells.Uneven(
            (_, _) -> LINE - 11, (x, z) -> x == 8 && z == 6 ? LINE - 7 : LINE - 8, 0, false);

    TypeCells cells = wall(WIDE_FOOT, rise);

    assertEquals("-10..-8 footing", cells.whole(8, 6));
  }

  /// Closing the slot in one column can leave another beside it, which is closed as well.
  @Test
  void aColumnThatIsClosedCanCloseTheNext() {
    TypeLayout layout =
        slanted(
                "part = stone thick = 4 batter = 1/2 batter_back = 1/8 top = line coping = coping"
                    + " footing = footing footing_out = 2 footing_deep = 3 returns = 0",
                valley())
            .layout;

    String column = TypeCells.lowered(layout, 12, 1);
    assertTrue(column.endsWith("-6 stone"), column);
  }

  private static TypeCells angled(long x, long z, String members, Ground ground) {
    StructureLine line =
        TypeSite.line(List.of(new Position(0, 64, 0), new Position(x, 64, z)), List.of(0L, 0L));
    return TypeCells.on(line, WALL, members, TypeDeck.none(), ground, TypeRequest.Choices.none());
  }

  /// A slot can have nothing in it, where no step and no footing of either side reaches it. It
  /// comes up all the same.
  @Test
  void aSlotWithNothingInItIsClosed() {
    Ground falling = new TypeCells.Uneven((_, _) -> LINE - 10, LINE - 8, 0, true);

    TypeLayout layout = angled(12, 12, COPED, falling).layout;

    assertEquals("-9 footing", TypeCells.lowered(layout, 3, -1));
  }

  /// The closing starts from the columns of the footing as it does from the wall's, so a column
  /// that lies between two of the footing comes up with them.
  @Test
  void aSlotBetweenTwoColumnsOfTheFootingIsClosed() {
    TypeLayout layout = wall("coping = coping footing = footing top_up = 1", valley()).layout;

    assertEquals("-12 footing", TypeCells.lowered(layout, 7, -2));
    assertEquals("-12 footing", TypeCells.lowered(layout, 9, -2));
    assertEquals("-13 footing, -12 stone", TypeCells.lowered(layout, 8, -2));
  }

  /// The floor of a column that is closed is that of the station beside it, not of one farther back
  /// where the ground is lower.
  @Test
  void aClosedColumnGoesNoDeeperThanItsOwnStation() {
    Ground climbing =
        new TypeCells.Uneven(
            (x, _) -> LINE - 10 + Math.floorDiv(2 * x, 3),
            (x, _) -> LINE - 8 + Math.floorDiv(2 * x, 3),
            0,
            true);

    TypeLayout layout = angled(12, 12, COPED, climbing).layout;

    assertEquals("-8 footing", TypeCells.lowered(layout, 3, -1));
  }

  /// Where the footing's courses beside a foot are not level, as on a slant on sloping ground, a
  /// step of the batter comes up to the highest of them.
  @Test
  void aStepComesUpToTheHigherOfTheFootingsCoursesBesideIt() {
    Ground slope = new TypeCells.Uneven((_, z) -> LINE - 10 + z, (_, z) -> LINE - 8 + z, 0, true);

    TypeLayout layout =
        angled(
                16,
                11,
                "part = stone thick = 4 batter = 1/2 batter_back = 1/8 top = line coping = coping"
                    + " footing = footing footing_out = 2 footing_deep = 3 returns = 0",
                slope)
            .layout;

    assertEquals("-5..-3 footing, -2 stone", TypeCells.lowered(layout, 4, 6));
    assertEquals("-3..-2 footing", TypeCells.lowered(layout, 5, 6));
  }

  /// A column of the coping's overhang can have its coping over a gap already, where its footing
  /// ends far under it. It gets no second one.
  @Test
  void aColumnThatHasCopingGetsNoneUnderIt() {
    TypeCells cells =
        wall("part = stone thick = 3 coping = coping coping_out = 1 footing = footing", valley());

    String column = cells.whole(8, -3);
    assertEquals(column.indexOf("coping"), column.lastIndexOf("coping"), column);
  }

  /// Ground that falls away where it is under a wall's top, with nothing that bears in some
  /// columns.
  private record Falling(
      BiPredicate<Long, Long> nothing, LongBinaryOperator bed, LongBinaryOperator crest)
      implements Ground {
    @Override
    public OptionalLong bearing(long x, long z) {
      return nothing.test(x, z) ? OptionalLong.empty() : OptionalLong.of(bed.applyAsLong(x, z));
    }

    @Override
    public long surface(long x, long z) {
      return crest.applyAsLong(x, z);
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
    public boolean fallsAway(long x, long z, long height) {
      return surface(x, z) < height;
    }
  }

  /// A step that the ground buries need not have bearing, and then gets no footing course either.
  @Test
  void aBuriedStepOverNothingStaysOut() {
    Ground buried =
        new Falling((_, z) -> z == 2, (_, _) -> LINE - 11, (_, z) -> z == 2 ? LINE : LINE - 8);

    TypeCells cells = wall(WIDE_FOOT, buried);

    assertEquals("", cells.whole(8, 2));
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
