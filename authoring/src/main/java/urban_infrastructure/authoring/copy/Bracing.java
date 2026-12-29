package urban_infrastructure.authoring.copy;

import java.util.List;
import org.assemblyengine.extension.api.space.BlockState;
import org.jspecify.annotations.Nullable;

/// The braces of one kind that one record of a type says: what both ends are on, where on them, and
/// at what places along the line.
///
/// @param role the name of the kit's entry: crossbeam, hanger, post or web
/// @param ends what its two ends are on, and the column each is in
/// @param places where it is laid
/// @param lines the slopes of the lines seen, with the block seen in each
/// @param joint the block of the joints beside its lines, or null
/// @param crosshead its lines as a crosshead, where they are one, or null
record Bracing(
    String role,
    Ends ends,
    Places places,
    List<Seen> lines,
    @Nullable BlockState joint,
    @Nullable Crosshead crosshead) {
  /// @param fromColumn the column of the first end, as an offset to the right of the line
  /// @param fromUp how far the first end is above what it is on
  /// @param where `any`, or `above` or `below` where the line is only laid with the first end over
  ///   or under the other
  record Ends(
      Anchor from, int fromColumn, int fromUp, Anchor to, int toColumn, int toUp, String where) {}

  /// The places of a brace along the line: a spacing, one place at a fraction, or every station of
  /// the support that both ends are on.
  sealed interface Places {
    /// @param every the spacing
    /// @param fixed whether it is counted from the start and not shared over the stretch
    /// @param start the places left out at the ends
    /// @param step how many places further along the line ends
    record Spaced(int every, boolean fixed, int start, Fraction step) implements Places {}

    /// @param at the share of the length at which it starts
    /// @param reach the share of the length along which it ends
    record Once(Fraction at, Fraction reach) implements Places {}

    /// At each station of the support it is on.
    record Along() implements Places {}
  }

  /// The block of a line of one slope.
  record Seen(Band band, BlockState block) {}

  /// Lines across the deck that no support holds and that lie at every station of a support and at
  /// no other.
  ///
  /// @param support the support
  /// @param from the leftmost column of each line, as an offset to the right of the line
  /// @param to the rightmost one
  /// @param height their height over the deck's surface
  record Crosshead(int support, int from, int to, int height, BlockState block) {}
}
