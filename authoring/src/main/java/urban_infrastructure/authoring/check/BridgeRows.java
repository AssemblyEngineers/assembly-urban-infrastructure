package urban_infrastructure.authoring.check;

import java.util.List;

/// The rows that only a bridge has: its supports, what hangs from them and its deck.
final class BridgeRows {

  static final List<CheckRow> ROWS =
      List.of(
          new CheckRow(
              "supports_reach_bearing",
              "Every column of a support that stands on the ground and every abutment reaches its"
                  + " bearing with no gap under it, every cap is held, and a leg that ends in the"
                  + " air reaches as far down as its support says.",
              CheckSupports::unsupported),
          new CheckRow(
              "fixed_supports_on_bearing",
              "Every support at a fixed place that stands on the ground is on its bearing.",
              CheckJoined::unfounded),
          CheckSupports.KEPT_SIZE,
          new CheckRow(
              "nothing_floats",
              "Unless the type lets its cells float, every cell and every block of the carried deck"
                  + " along the stretch connects through the structure and the deck it carries to a"
                  + " support that stands on the ground, an abutment, or a piece of a deck that"
                  + " lies on natural ground.",
              CheckSupports::floating),
          new CheckRow(
              "guides_are_continuous",
              "Every built guide is in one piece and reaches what holds it and what it joins.",
              CheckJoined::brokenGuides),
          new CheckRow(
              "braces_reach_both_ends",
              "Every brace line is whole and reaches both the things it joins.",
              CheckJoined::brokenBraces),
          new CheckRow(
              "roadway_is_clear",
              "No guide or support beside the deck stands over it within the clear height of the"
                  + " type, its outermost blocks apart, and no brace from them within that of its"
                  + " record or of the type. A gentler bend, guides further out (across) or a lower"
                  + " clear_over_deck keeps them off it.",
              CheckJoined::overDeck),
          new CheckRow(
              "fixed_supports_are_apart",
              "Two fixed supports of different parts with a station between them share no block. A"
                  + " longer bridge, a gentler bend or one part for both keeps them apart.",
              CheckJoined::overlapping),
          new CheckRow(
              "deck_is_continuous",
              "The deck covers every column of a station that is not in a gap and none of one that"
                  + " is, is in one piece where it has no gap, and has no hole and no step larger"
                  + " than max_step.",
              CheckDeck::broken));

  private BridgeRows() {}
}
