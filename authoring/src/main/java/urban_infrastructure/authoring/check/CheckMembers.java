package urban_infrastructure.authoring.check;

import java.util.List;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;

/// What a layout says it built and joined, which the rows hold against the finished cells. Every
/// position is a block of the world. `TypeLayout.members` gives them for a structure type.
///
/// @param guides each unbroken run of a guide that is built
/// @param braces each straight line of a brace
/// @param supports each leg of each support
public record CheckMembers(List<Guide> guides, List<Brace> braces, List<Support> supports) {
  /// Copies the lists.
  public CheckMembers {
    guides = List.copyOf(guides);
    braces = List.copyOf(braces);
    supports = List.copyOf(supports);
  }

  /// Nothing to hold the cells to.
  public static CheckMembers none() {
    return new CheckMembers(List.of(), List.of(), List.of());
  }

  /// One run of a built guide, such as a rib, a cable or a chord.
  ///
  /// @param cells its blocks
  /// @param meets the blocks of each thing it has to share a block or a face with
  /// @param partners the blocks of each guide that it carries on into, or that carries on into it
  /// @param beside whether it stands beside the deck, so that none of it may stand over it
  public record Guide(
      Set<Position> cells,
      List<Set<Position>> meets,
      List<Set<Position>> partners,
      boolean beside) {
    /// Copies the collections.
    public Guide {
      cells = Set.copyOf(cells);
      meets = meets.stream().map(Set::copyOf).toList();
      partners = partners.stream().map(Set::copyOf).toList();
    }
  }

  /// One line of a brace, such as a hanger, a post or a diagonal.
  ///
  /// @param blocks its blocks from one end to the other, at least one
  /// @param first the blocks of what the first block has to be of or share a face with. None for an
  ///   end on a line that is not built, where any other block of the structure or of the carried
  ///   deck will do, and where both ends are such, one for any block of the line
  /// @param last the same for the last block
  /// @param joints the blocks of its joints, none for a line without them
  /// @param beside whether both the things it is on stand beside the deck, on one side, so that
  ///   none of it may stand over the deck. A beam across and a rafter are not beside it
  public record Brace(
      List<Position> blocks,
      Set<Position> first,
      Set<Position> last,
      Set<Position> joints,
      boolean beside) {
    /// Checks the line and copies the collections.
    public Brace {
      blocks = List.copyOf(blocks);
      if (blocks.isEmpty()) {
        throw new IllegalArgumentException("a brace line has a block");
      }
      first = Set.copyOf(first);
      last = Set.copyOf(last);
      joints = Set.copyOf(joints);
    }
  }

  /// One leg of a support.
  ///
  /// @param cells the blocks of its column and footing, none for a leg that sets no block
  /// @param column those of its column alone, without the footing
  /// @param heads where the top of a column would be that sets nothing for the rock there. Each of
  ///   these of a leg with no block has to be bearing rock, and a guide may lie on one that is
  ///   instead of on the support. None for a leg that was left out
  /// @param at a block to name the leg by when it has neither
  /// @param firstStation the first station of the line that it covers
  /// @param lastStation the last one
  /// @param fixed whether it stands at a fixed place, `at`, so that it has to be on bearing
  /// @param beside whether it stands beside the deck, so that none of it may stand over it
  public record Support(
      Set<Position> cells,
      Set<Position> column,
      List<Position> heads,
      Position at,
      int firstStation,
      int lastStation,
      boolean fixed,
      boolean beside) {
    /// Copies the collections.
    public Support {
      cells = Set.copyOf(cells);
      column = Set.copyOf(column);
      heads = List.copyOf(heads);
    }
  }
}
