package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.StructureType.Kind.TUNNEL;
import static urban_infrastructure.authoring.StructureType.Kind.WALL;
import static urban_infrastructure.authoring.TypeCells.BED;
import static urban_infrastructure.authoring.TypeCells.LINE;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The cells that each rule of a wall type and a tunnel type in `docs/types.md` gives.
final class WallAndTunnelRuleTest {
  /// A wall whose top is 4 above the line. Its top covers offsets -1 and 0, the front to the right.
  private static TypeCells wall(String members) {
    return TypeCells.of(WALL, "part = stone top_height = 4 " + members, 16);
  }

  private static TypeCells wall(String members, Ground ground) {
    return TypeCells.of(
        WALL, "part = stone " + members, 16, TypeDeck.none(), ground, TypeRequest.Choices.none());
  }

  @Test
  void aWallIsThickToTheLeftAndGoesDownToBearing() {
    TypeCells cells = wall("");

    assertEquals("", cells.column(8, -2));
    assertEquals("-9..4 stone", cells.column(8, -1));
    assertEquals("-9..4 stone", cells.column(8, 0));
    assertEquals("", cells.column(8, 1));
  }

  @Test
  void aBatterStepsAFaceOutForEachBlockDown() {
    TypeCells cells = wall("batter = 1/4 batter_back = 1/8");

    assertEquals("-9..0 stone", cells.column(8, 1));
    assertEquals("-9..-4 stone", cells.column(8, 2));
    assertEquals("-9..-8 stone", cells.column(8, 3));
    assertEquals("", cells.column(8, 4));
    assertEquals("-9..-4 stone", cells.column(8, -2));
    assertEquals("", cells.column(8, -3));
  }

  @Test
  void aBatterIsRoundedDownToAWholeBlock() {
    TypeCells cells = wall("batter = 2/5");

    // Two blocks in five: one block out from 3 blocks down, two from 5 and three from 8.
    assertEquals("-9..1 stone", cells.column(8, 1));
    assertEquals("-9..-1 stone", cells.column(8, 2));
    assertEquals("-9..-4 stone", cells.column(8, 3));
  }

  @Test
  void coursesAreCountedFromTheTopOrTheFootAndTheLaterWins() {
    TypeCells cells =
        wall(
            "courses = [ { part = band from = top every = 5 },"
                + " { part = plinth deep = 2 from = foot },"
                + " { part = sill from = top offset = 2 },"
                + " { part = last from = foot offset = 3 } ]");

    assertEquals(
        "-9..-8 plinth, -7 stone, -6 last, -5..-2 stone, -1 band, 0..1 stone, 2 sill, 3 stone,"
            + " 4 band",
        cells.column(8, 0));
  }

  @Test
  void aCopingLiesOnTheTopAndReachesPastIt() {
    TypeCells cells = wall("coping = coping coping_out = 1");

    assertEquals("-9..4 stone, 5 coping", cells.column(8, 0));
    assertEquals("5 coping", cells.column(8, 1));
    assertEquals("5 coping", cells.column(8, -2));
  }

  @Test
  void aFootingIsTheLowestCoursesAndReachesPastTheFoot() {
    TypeCells cells = wall("footing = footing footing_deep = 2");

    assertEquals("-9..-8 footing, -7..4 stone", cells.column(8, 0));
    assertEquals("-9..-8 footing", cells.column(8, 1));
    assertEquals("-9..-8 footing", cells.column(8, -2));
    assertEquals("", cells.column(8, 2));
  }

  @Test
  void aWallTurnsBackWhereTheGroundBehindFallsAway() {
    var falls = new TypeCells.Uneven((_, _) -> LINE - 10, LINE - 10, 0, true);

    TypeCells cells = wall("top_height = 4 returns = 3", falls);

    for (long end : new long[] {0, 1, 15, 16}) {
      assertEquals("-9..4 stone", cells.column(end, -4), "station " + end);
    }
    assertEquals("", cells.column(0, -5));
    assertEquals("", cells.column(2, -2));
    assertEquals("", wall("returns = 3").column(0, -2));
  }

  @Test
  void theTopFollowsTheCrestTheLineOrAHeight() {
    // The ground beside a wall 2 thick is higher than the ground it stands in.
    var crest =
        new TypeCells.Uneven(
            (_, _) -> LINE - 10, (_, z) -> z == 1 || z == -2 ? LINE + 2 : LINE - 5, 0, false);
    // The highest ground is in the column behind a wall 2 thick.
    var behind =
        new TypeCells.Uneven(
            (_, _) -> LINE - 10, (_, z) -> z == -2 ? LINE + 3 : LINE + 1, 0, false);

    assertEquals("-9..3 stone", wall("top_up = 1", crest).column(8, 0));
    assertEquals("-9..3 stone", wall("", behind).column(8, 0));
    assertEquals("-9..0 stone", wall("top = line", crest).column(8, 0));
    assertEquals("-9..4 stone", wall("top = line top_height = 4", crest).column(8, 0));
  }

  @Test
  void aButtressStandsAtEveryPlaceLevelWithTheTop() {
    TypeCells cells = wall("supports = [ { part = pier every = 8 long = 1 wide = 1 across = 1 } ]");

    assertEquals(List.of(0L, 8L, 16L), cells.stations(16, 4, 1, "pier"));
  }

  @Test
  void aGuideOnAWallCountsFromItsTopOrItsFoot() {
    TypeCells cells =
        wall(
            "guides = [ { name = g across = 3 base = top up = 1 part = g },"
                + " { name = h across = 4 base = foot up = 1 part = h } ]");

    assertEquals("5 g", cells.column(8, 3));
    assertEquals("-8 h", cells.column(8, 4));
  }

  // Tunnels, with a clear space 3 wide and 3 high: offsets -1 to 1 and heights 1 to 3

  private static final String BORE = "clear_width = 3 clear_height = 3 ";

  private static TypeCells tunnel(String members) {
    return TypeCells.of(TUNNEL, BORE + "portal_form = flush " + members, 16);
  }

  @Test
  void eachLayerGoesRoundTheBoxBeforeIt() {
    TypeCells cells =
        tunnel(
            "lining = [ { part = one }, { part = two where = roof },"
                + " { part = three where = floor } ]");

    assertEquals("0 one, 4 one, 5 two", cells.column(8, 0).replace("-1 three, ", ""));
    assertEquals("-1 three", cells.column(8, 0).split(", ")[0]);
    assertEquals("-1 three, 0..4 one, 5 two", cells.column(8, 2));
    assertEquals("-1 three, 0..4 one, 5 two", cells.column(8, -2));
    assertEquals("", cells.column(8, 3));
    assertEquals(9 * 17, cells.layout.clear().size());
  }

  /// A light in the roof, every 8 stations.
  private static final String ROOF_LIGHT =
      " guides = [ { name = roof base = crown up = 1 } ]"
          + " sections = [ { part = lamp follows = roof every = 8 } ]";

  @Test
  void aRibTakesThePlaceOfTheFirstLayerAndALightThatOfTheRib() {
    TypeCells cells = tunnel("lining = [ { part = one } ] rib = rib rib_every = 8" + ROOF_LIGHT);

    assertEquals(List.of(0L, 8L, 16L), cells.stations(16, 2, 2, "rib"));
    assertEquals("0 rib, 4 lamp", cells.column(8, 0));
    assertEquals("0 one, 4 one", cells.column(7, 0));
    assertEquals("FIXTURE test:lamp", cells.cell(8, 4, 0));
  }

  @Test
  void aBlockOfSectionsTakesACellBeforeABrace() {
    TypeCells cells =
        tunnel(
            "lining = [ { part = one } ]"
                + " guides = [ { name = g across = 3 base = crown up = 1 part = g },"
                + " { name = roof base = crown up = 1 } ]"
                + " sections = [ { part = lamp follows = roof every = 8 } ]"
                + " braces = [ { brace = tie from = g to = g to_across = -6 every = 8 } ]");

    var light = new Position(8, LINE + 4, 0);
    assertTrue(
        cells.layout.braceLines().stream().anyMatch(line -> line.blocks().contains(light)),
        "the brace runs through the light");
    assertEquals("0 one, 4 lamp", cells.column(8, 0));
  }

  private static TypeCells portals(String form) {
    return TypeCells.of(
        TUNNEL,
        BORE + "lining = [ { part = one } ] portal = portal portal_out = 1 portal_form = " + form,
        16);
  }

  @Test
  void aHeadwallIsFoundedAndACollarStopsUnderTheLining() {
    TypeCells headwall = portals("headwall");
    TypeCells collar = portals("collar");
    TypeCells flush = tunnel("lining = [ { part = one } ]");

    assertEquals("-9..6 portal", headwall.column(0, 3));
    assertEquals("-9..-1 portal, 0 one, 4 one, 5..6 portal", headwall.column(16, 0));
    assertEquals("", headwall.column(1, 3));
    assertEquals("0..6 portal", collar.column(0, 3));
    assertEquals("0 one, 4 one, 5..6 portal", collar.column(0, 0));
    assertEquals("", flush.column(0, 3));
  }

  @Test
  void aSectionOfTheKitDrawsTheLining() {
    TypeCells cells =
        TypeCells.of(
            TUNNEL,
            BORE + "portal_form = flush lining = [ { part = one } ]",
            16,
            TypeDeck.none(),
            BED,
            new TypeRequest.Choices(
                OptionalLong.empty(),
                Optional.empty(),
                OptionalLong.empty(),
                OptionalLong.empty(),
                OptionalLong.empty(),
                Optional.of(new Name("ring"))));

    assertEquals("0 ring, 4 ring", cells.column(8, 0));
    assertEquals("0..4 ring", cells.column(8, 2));
  }

  @Test
  void aCarriedDeckStaysAndTheFloorGoesUnderIt() {
    TypeCells cells =
        TypeCells.of(
            TUNNEL,
            "clear_height = 3 portal_form = flush lining = [ { part = one } ]",
            16,
            TypeDeck.carried(3, 1),
            BED,
            TypeRequest.Choices.none());

    assertEquals("-1 one, 4 one", cells.column(8, 0));
  }

  @Test
  void aGuideInATunnelCountsFromItsFloorOrItsCrown() {
    TypeCells cells =
        tunnel(
            "lining = [ { part = one } ] guides = [ { name = g across = 4 base = floor part = g },"
                + " { name = h across = 5 base = crown part = h } ]");

    assertEquals("1 g", cells.column(8, 4));
    assertEquals("3 h", cells.column(8, 5));
  }
}
