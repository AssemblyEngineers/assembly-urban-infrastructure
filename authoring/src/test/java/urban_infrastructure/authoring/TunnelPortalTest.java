package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;
import static urban_infrastructure.authoring.StructureType.Kind.TUNNEL;
import static urban_infrastructure.authoring.StructureType.Kind.WALL;
import static urban_infrastructure.authoring.TypeCells.BED;
import static urban_infrastructure.authoring.TypeCells.LINE;

import earthworks.authoring.Refusal;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.stream.LongStream;
import org.assemblyengine.extension.api.Name;
import org.junit.jupiter.api.Test;

/// The cells that a portal drawn from a section of the kit gives, and those of the single blocks
/// that a record of `sections` draws by their role. The tunnel has a clear space 3 wide and 3 high,
/// offsets -1 to 1 and heights 1 to 3, in one layer of lining, and is 17 stations long.
final class TunnelPortalTest {
  private static final String BORE =
      "clear_width = 3 clear_height = 3 lining = [ { part = one } ] ";

  private static final String WALL_LIGHTS =
      "portal_form = flush guides = [ { name = light side = both across = 1 up = 2 } ]"
          + " sections = [ { part = lamp follows = light every = 8 } ]";

  private static TypeCells tunnel(String members) {
    return TypeCells.of(TUNNEL, BORE + members, 16);
  }

  private static TypeCells tunnel(String members, Ground ground) {
    return TypeCells.of(
        TUNNEL, BORE + members, 16, TypeDeck.none(), ground, TypeRequest.Choices.none());
  }

  @Test
  void aDrawnPortalStandsAtBothMouthsOverItsStations() {
    TypeCells cells = tunnel("portal_section = gable portal_long = 2");

    assertEquals(List.of(0L, 1L, 15L, 16L), cells.stations(16, 6, 0, "gable"));
    for (long across = -3; across <= 3; across++) {
      assertEquals(cells.column(0, across), cells.column(16, across), "offset " + across);
    }
  }

  @Test
  void theMouthsOfAStretchOfALineAreItsOwnEnds() {
    TypeCells cells =
        TypeCells.on(
            TypeSite.stretch(32, 8, 24),
            TUNNEL,
            BORE + "portal_section = gable portal_long = 2",
            TypeDeck.none(),
            BED,
            TypeRequest.Choices.none());

    assertEquals(List.of(8L, 9L, 23L, 24L), cells.stations(32, 6, 0, "gable"));
  }

  @Test
  void eachFootIsFoundedInItsOwnRole() {
    TypeCells cells = tunnel("portal_section = pair");

    assertEquals("-9..2 pair", cells.column(0, -4));
    assertEquals("-9..2 pair", cells.column(0, -3));
    assertEquals("-9..2 head", cells.column(0, 3));
    assertEquals("-9..2 head", cells.column(0, 4));
  }

  @Test
  void aCorniceOverTheRoofIsCarriedByTheLining() {
    TypeCells cells = tunnel("portal_section = cornice", bearingLeftOfColumn(-100));

    assertEquals("5 cornice", cells.column(0, 4));
    assertEquals("5 cornice", cells.column(0, -3));
    assertEquals("0 one, 4 one, 5 cornice", cells.column(0, 0));
  }

  @Test
  void aCorniceLevelWithTheRoofIsCarriedByTheLining() {
    TypeCells cells =
        TypeCells.of(
            TUNNEL,
            BORE + "portal_section = fascia",
            16,
            TypeDeck.none(),
            bearingLeftOfColumn(-100),
            new TypeRequest.Choices(
                OptionalLong.empty(),
                Optional.empty(),
                OptionalLong.empty(),
                OptionalLong.empty(),
                OptionalLong.empty(),
                Optional.of(new Name("eaves"))));

    assertEquals("4 eaves", cells.column(0, 3));
    assertEquals("4 fascia", cells.column(0, 4));
    assertEquals("4 fascia", cells.column(0, 5));
  }

  @Test
  void aRowThatStandsInTheFloorIsFoundedBesideTheLining() {
    TypeCells cells = tunnel("portal_section = apron");

    assertEquals("-9..0 apron", cells.column(0, 3));
    assertEquals("-9..0 apron", cells.column(0, -4));
    assertEquals("0 one, 4 one", cells.column(0, 0));
  }

  @Test
  void aPieceOfAPortalThatNothingCarriesIsFounded() {
    TypeCells cells = tunnel("portal_section = split");

    assertEquals("5 split", cells.column(0, -3));
    assertEquals("-9..5 split", cells.column(0, 4));
    assertEquals("-9..5 split", cells.column(0, 5));
  }

  @Test
  void aCorniceOverTheLiningIsCarriedByIt() {
    TypeCells cells = tunnel("portal_section = cornice rib = two rib_every = 16");

    assertEquals("5 cornice", cells.column(0, 4));
  }

  @Test
  void airUnderAFootIsFilledByItsFounding() {
    TypeCells cells = tunnel("portal_section = sunk");

    assertEquals("-9..2 sunk", cells.column(0, -3));
    assertEquals("-9..2 sunk", cells.column(0, 3));
  }

  @Test
  void airUnderAFootIsFilledOnGroundAboveTheFootToo() {
    TypeCells cells = tunnel("portal_section = sunk", Ground.level(LINE + 2));

    assertEquals("-1..2 sunk", cells.column(0, -3));
    assertEquals("-2..2 sunk", cells.column(0, 3));
  }

  @Test
  void aDrawnPortalCoversOneStationUnlessItSaysMore() {
    TypeCells cells = tunnel("portal_section = gable");

    assertEquals(List.of(0L, 16L), cells.stations(16, 6, 0, "gable"));
  }

  @Test
  void aColumnOfADrawnPortalWithABlockInItsLowestRowGoesDownToBearing() {
    TypeCells cells = tunnel("portal_section = gable");

    assertEquals("-9..3 gable", cells.column(0, 3));
    assertEquals("-9..3 gable", cells.column(0, -3));
    // Under the floor, then through the lining and the clear space to the row over the roof.
    assertEquals("-9..-1 gable, 0 one, 4 one, 5..6 gable", cells.column(0, 0));
    assertEquals("0 one, 4 one, 5 gable", cells.column(0, 1));
    assertEquals("0..4 one, 5 gable", cells.column(0, 2));
    assertEquals("0 one, 4 one", cells.column(8, 0));
  }

  @Test
  void aHoodOverhangsTheFeetOfADrawnPortal() {
    TypeCells cells = tunnel("portal_section = hood");

    assertEquals("-9..5 hood", cells.column(0, 3));
    assertEquals("5 hood", cells.column(0, 4));
    assertEquals("5 hood", cells.column(0, -5));
  }

  @Test
  void aSideOpeningOfADrawnPortalStaysOpenDownToTheGround() {
    TypeCells cells = tunnel("portal_section = side_arch");

    assertEquals("-9..4 side_arch", cells.column(0, 6));
    assertEquals("4 side_arch", cells.column(0, 5));
    assertEquals("4 side_arch", cells.column(0, 4));
    assertEquals("-9..4 side_arch", cells.column(0, 3));
  }

  @Test
  void theFeetOfADrawnPortalOnSlopingGroundEachGoDownToTheirOwnBearing() {
    var slope = new TypeCells.Uneven((_, z) -> LINE - 8 - z, LINE - 6, 0, false);

    TypeCells cells = tunnel("portal_section = side_arch", slope);

    assertEquals("-4..3 side_arch", cells.column(0, -3));
    assertEquals("-10..4 side_arch", cells.column(0, 3));
    assertEquals("4 side_arch", cells.column(0, 4));
    assertEquals("-13..4 side_arch", cells.column(0, 6));
  }

  @Test
  void aDrawnPortalWithNoBlockOutsideTheLiningInItsLowestRowIsNotFounded() {
    TypeCells cells = tunnel("portal_section = inlay", bearingLeftOfColumn(-100));

    assertEquals("0..4 one", cells.column(0, -2));
    assertEquals("0 one, 4 one, 6 inlay", cells.column(0, 0));
    assertEquals("3 inlay", cells.column(0, 4));
  }

  @Test
  void aFootOnTheLiningLeavesTheRibInsideThePortal() {
    TypeCells cells = tunnel("portal_section = inlay rib = two rib_every = 16");

    assertEquals("0..4 one", cells.column(0, -2));
    assertEquals(List.of(1L, 15L), cells.stations(16, 2, -2, "two"));
  }

  @Test
  void airInADrawnPortalFillsNoRowAndIsNotFounded() {
    TypeCells cells = tunnel("portal_section = vent");

    assertEquals("-2 air, 1 air", cells.column(0, 3));
    assertEquals("-9..1 vent", cells.column(0, 4));
  }

  @Test
  void aFootThatABuiltGuideTakesIsStillFounded() {
    TypeCells cells =
        tunnel("portal_section = gable guides = [ { name = g across = 3 up = -2 part = lamp } ]");

    assertEquals("-9..-2 gable, -1 lamp, 0..3 gable", cells.column(0, 3));
  }

  @Test
  void aDrawnPortalKeepsItsOwnLowestBlockOnGroundAboveIt() {
    TypeCells cells = tunnel("portal_section = gable", Ground.level(LINE + 2));

    assertEquals("-1..3 gable", cells.column(0, 3));
    assertEquals("-1 gable, 0 one, 4 one, 5..6 gable", cells.column(0, 0));
  }

  @Test
  void aDrawnPortalStopsWhereNothingBearsUnderIt() {
    Refusal refused =
        assertThrows(Refusal.class, () -> tunnel("portal_section = gable", bearingLeftOfColumn(3)));

    assertEquals("The ground bears nothing under the portal at station 0.", refused.getMessage());
  }

  @Test
  void aDrawnPortalKeepsItsBlockAtTheMouth() {
    TypeCells cells =
        tunnel(
            "portal_section = gable guides = [ { name = roof base = crown up = 2 } ]"
                + " sections = [ { part = lamp follows = roof every = 16 } ]");

    assertEquals("-9..-1 gable, 0 one, 4 one, 5..6 gable", cells.column(0, 0));
  }

  @Test
  void aDrawnPortalTakesAllItsStationsOutOfTheRibsAndLights() {
    TypeCells cells =
        tunnel(
            "portal_section = gable portal_long = 2 rib = two rib_every = 6 "
                + "guides = [ { name = roof base = crown up = 1 } ] "
                + "sections = [ { part = lamp follows = roof every = 8 long = 3 } ]");

    assertEquals(List.of(2L, 8L, 14L), cells.stations(16, 2, -2, "two"));
    assertEquals(List.of(2L, 7L, 8L, 9L, 14L), cells.stations(16, 4, 0, "lamp"));
  }

  @Test
  void aRibThatWouldReachIntoThePortalsIsLeftOut() {
    TypeCells cells =
        tunnel("portal_section = gable portal_long = 8 rib = two rib_every = 6 rib_long = 2");

    assertEquals(List.of(), cells.stations(16, 2, -2, "two"));
  }

  @Test
  void aHeadwallKeepsTheRibsInsideItAndTheLightsAtTheirInteriorPlaces() {
    TypeCells cells =
        tunnel(
            "rib = two rib_every = 6 "
                + "guides = [ { name = roof base = crown up = 1 } ] "
                + "sections = [ { part = lamp follows = roof every = 8 } ]");

    assertEquals(List.of(1L, 8L, 15L), cells.stations(16, 2, -2, "two"));
    assertEquals(List.of(8L), cells.stations(16, 4, 0, "lamp"));
  }

  @Test
  void lightsAlongBothWallsStandFlushAtTheirSpacing() {
    TypeCells cells = tunnel(WALL_LIGHTS);

    assertEquals(List.of(0L, 8L, 16L), cells.stations(16, 3, 2, "lamp"));
    assertEquals(List.of(0L, 8L, 16L), cells.stations(16, 3, -2, "lamp"));
    assertEquals("BODY test:lamp", cells.cell(8, 3, 2));
    assertEquals("0..2 one, 3 lamp, 4 one", cells.column(8, -2));
    assertEquals("0..4 one", cells.column(7, 2));
  }

  @Test
  void aSingleBlockIsMovedAcrossAndUpAndCoversItsLength() {
    TypeCells cells =
        tunnel(
            "portal_form = flush guides = [ { name = g across = 5 } ]"
                + " sections = [ { part = lamp follows = g across = 1 up = 2 every = 8 long = 3 } ]");

    assertEquals(List.of(0L, 1L, 2L, 7L, 8L, 9L, 14L, 15L, 16L), cells.stations(16, 3, 6, "lamp"));
  }

  @Test
  void aSingleBlockIsNotJoinedOnAClimbAsADrawnSectionIs() {
    String guide =
        "abutment = stone guides = [ { name = g side = right across = 3 up = 1 up_end = 9 } ] ";

    TypeCells blocks =
        TypeCells.of(BRIDGE, guide + "sections = [ { part = lamp follows = g } ]", 16);
    TypeCells drawn =
        TypeCells.of(BRIDGE, guide + "sections = [ { section = deck_1 follows = g } ]", 16);

    assertEquals("2 lamp", blocks.column(1, 5));
    assertEquals("1..2 deck", drawn.column(1, 5));
    LongStream.rangeClosed(0, 16)
        .forEach(station ->
            assertEquals(-1, blocks.column(station, 5).indexOf(".."), "station " + station));
  }

  @Test
  void aWallDrawsASingleBlock() {
    TypeCells cells =
        TypeCells.of(
            WALL,
            "part = stone top_height = 4 guides = [ { name = g side = right } ]"
                + " sections = [ { part = lamp follows = g across = 1 every = 8 } ]",
            16);

    assertEquals("BODY test:lamp", cells.cell(8, 4, 1));
    assertEquals(List.of(0L, 8L, 16L), cells.stations(16, 4, 1, "lamp"));
  }

  /// The Engine gives a block that two parts of one class reach to the later tag, so a single block
  /// carries the tag of its record's place, as a drawn section does.
  @Test
  void aSingleBlockIsTaggedByThePlaceOfItsRecord() {
    TypeCells cells =
        tunnel(
            "portal_form = flush guides = [ { name = a side = left up = 2 across = 1 },"
                + " { name = b side = right up = 2 across = 1 } ]"
                + " sections = [ { part = lamp follows = a }, { part = lamp follows = b } ]");

    List<String> tags =
        LaidCells.sections(cells.layout.line().sweep().keys(), 0).stream()
            .filter(section -> section.part().content().block().equals("test:lamp"))
            .map(section -> section.part().tag())
            .toList();

    assertEquals(List.of("t700", "t699"), tags);
  }

  /// Ground that bears at [TypeCells#BED] left of a column of blocks and nowhere from it on.
  private static Ground bearingLeftOfColumn(long column) {
    return (Ground)
        Proxy.newProxyInstance(
            Ground.class.getClassLoader(),
            new Class<?>[] {Ground.class},
            (_, _, arguments) ->
                (long) arguments[1] < column
                    ? BED.bearing((long) arguments[0], (long) arguments[1])
                    : OptionalLong.empty());
  }
}
