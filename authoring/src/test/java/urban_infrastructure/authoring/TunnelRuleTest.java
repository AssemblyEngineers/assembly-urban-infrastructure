package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.StructureType.Kind.TUNNEL;
import static urban_infrastructure.authoring.TypeCells.BED;
import static urban_infrastructure.authoring.TypeCells.LINE;

import earthworks.authoring.Refusal;
import java.util.List;
import org.junit.jupiter.api.Test;

/// The rules of a tunnel that only show beside a host's deck, with an even clear width, on ground
/// above the floor or with a rib longer than a block.
final class TunnelRuleTest {
  private static TypeCells tunnel(String members, TypeDeck deck, Ground ground) {
    return TypeCells.of(
        TUNNEL, "clear_height = 3 " + members, 16, deck, ground, TypeRequest.Choices.none());
  }

  private static TypeCells tunnel(String members) {
    return tunnel("portal_form = flush " + members, TypeDeck.none(), BED);
  }

  @Test
  void theFloorTakesTheDeeperRowsOfTheDeckBesideANarrowDeck() {
    TypeCells cells =
        tunnel(
            "portal_form = flush clear_width = 9 lining = [ { part = one } ]",
            TypeDeck.carried(5, 2),
            BED);

    assertEquals("-2..0 one", cells.column(8, 4).replace(", 4 one", ""));
  }

  @Test
  void theRowsBesideANarrowDeckTakeTheInnermostFloorLayer() {
    TypeCells cells =
        tunnel(
            "portal_form = flush clear_width = 9 lining = [ { part = one where = walls },"
                + " { part = two where = roof }, { part = three where = floor } ]",
            TypeDeck.carried(5, 2),
            BED);

    assertEquals("-2..0 three", cells.column(8, 3).replaceAll(", 4 two", ""));
  }

  @Test
  void anEvenClearWidthReachesOneBlockFartherRight() {
    TypeCells cells = tunnel("clear_width = 4 lining = [ { part = one } ]");

    assertEquals("", cells.column(8, -3));
    assertEquals("0..4 one", cells.column(8, -2));
    assertEquals("0 one, 4 one", cells.column(8, -1));
    assertEquals("0 one, 4 one", cells.column(8, 2));
    assertEquals("0..4 one", cells.column(8, 3));
  }

  @Test
  void aTunnelsOwnClearWidthWinsOverItsHosts() {
    TypeCells cells =
        tunnel(
            "clear_width = 7 portal_form = flush lining = [ { part = one } ]",
            TypeDeck.carried(3, 1),
            BED);

    assertEquals("-1..4 one", cells.column(8, 4));
  }

  @Test
  void aHeadwallOnGroundAboveTheFloorStillReachesTheUndersideOfTheLining() {
    TypeCells cells =
        tunnel(
            "clear_width = 3 portal = portal portal_out = 1 portal_form = headwall"
                + " lining = [ { part = one } ]",
            TypeDeck.none(),
            Ground.level(LINE + 2));

    assertEquals("0..6 portal", cells.column(0, 3));
  }

  /// Both ends of this brace are clear of any deck, as those of a line that a host's deck may cut
  /// are. The clear space is not a deck, and nothing is left out of a line for it.
  @Test
  void aBraceThatWouldCrossTheClearSpaceStops() {
    Refusal refused =
        assertThrows(
            Refusal.class,
            () ->
                tunnel(
                    "clear_width = 3 lining = [ { part = one } ]"
                        + " guides = [ { name = g across = 3 base = crown up = -2 part = g } ]"
                        + " braces = [ { brace = tie from = g to = g to_across = -6 every = 8 } ]"));

    assertTrue(
        refused.getMessage().contains("which is the deck of the host or the clear space"),
        refused.getMessage());
  }

  @Test
  void aDrawnSectionThatTakesACellOfTheClearSpaceStops() {
    Refusal refused =
        assertThrows(
            Refusal.class,
            () ->
                tunnel(
                    "clear_width = 3 lining = [ { part = one } ]"
                        + " guides = [ { name = g base = crown } ]"
                        + " sections = [ { section = hand follows = g } ]"));

    assertEquals(
        "The type t cannot be laid out: record 1 of sections: it would take a cell of the"
            + " clear space at station 0.",
        refused.getMessage());
  }

  @Test
  void aRibCoversItsOwnNumberOfStations() {
    TypeCells cells =
        tunnel("clear_width = 3 lining = [ { part = one } ] rib = rib rib_every = 8 rib_long = 2");

    assertEquals(List.of(0L, 1L, 15L, 16L), cells.stations(16, 2, 2, "rib"));
  }
}
