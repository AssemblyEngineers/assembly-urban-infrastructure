package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.StructureType.Kind.WALL;
import static urban_infrastructure.authoring.TypeCells.BED;
import static urban_infrastructure.authoring.TypeCells.LINE;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.LongBinaryOperator;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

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

  /// The stretch of a station outside a corner is several cells, and the column goes down to the
  /// lowest bearing under any of them.
  @Test
  void aColumnGoesDownToTheLowestBearingUnderItsStretch() {
    StructureLine corner =
        TypeSite.line(
            List.of(new Position(0, 64, 0), new Position(8, 64, 0), new Position(8, 64, 8)),
            List.of(0L, 0L, 0L));
    Ground step = bed((x, z) -> x == 9 && z == -1 ? LINE - 12 : LINE - 10);

    TypeLayout layout =
        TypeCells.on(
                corner,
                WALL,
                "part = stone top_height = 4",
                TypeDeck.none(),
                step,
                TypeRequest.Choices.none())
            .layout;

    assertTrue(
        layout.line().sweep().keys().stream()
            .flatMap(key -> key.sections().stream())
            .anyMatch(section -> section.across() == -1 && section.up() == -11));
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
