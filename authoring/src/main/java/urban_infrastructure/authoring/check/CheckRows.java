package urban_infrastructure.authoring.check;

import java.util.List;
import java.util.Set;

/// The table of rows, in the order a report lists them. A later slice adds its rows here, and the
/// runner stays as it is.
final class CheckRows {
  private static final Set<CheckKind> BRIDGES = Set.of(CheckKind.BRIDGE);

  static final List<CheckRow> TABLE =
      List.of(
          new CheckRow(
              "supports_reach_bearing",
              "Every column of a support and every abutment reaches natural bearing with no gap under"
                  + " it, and every cap is held.",
              BRIDGES,
              CheckSupports::unsupported),
          new CheckRow(
              "nothing_floats",
              "Through the structure and the deck it carries, every cell connects to a support, an"
                  + " abutment, or a piece of a deck that lies on natural bearing.",
              BRIDGES,
              CheckSupports::floating),
          new CheckRow(
              "deck_is_continuous",
              "The deck covers every station in one piece, with no hole and no step of two blocks.",
              BRIDGES,
              CheckDeck::broken),
          new CheckRow(
              "clearance_below",
              "Nothing stands in the clear height over a road or water below.",
              BRIDGES,
              CheckBlocks::inClearance),
          new CheckRow(
              "cells_allowed",
              "No cell is in a keep box, a protection, a roadway or the carried deck, takes a block"
                  + " the structure may not replace or is one the snapshot lacks.",
              BRIDGES,
              CheckBlocks::forbidden),
          new CheckRow(
              "inside_declared_box",
              "Every cell is inside the box the solver declared.",
              BRIDGES,
              CheckBlocks::outsideBox),
          new CheckRow(
              "removals_allowed",
              "Only natural blocks and the structure's own cells are removed.",
              BRIDGES,
              CheckBlocks::removedOthers),
          new CheckRow(
              "water_unchanged",
              "No water changes but where a cell of the structure displaces it.",
              BRIDGES,
              CheckBlocks::changedWater));

  private CheckRows() {}
}
