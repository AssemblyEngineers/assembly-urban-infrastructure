package urban_infrastructure;

import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// One cell that a structure sets or clears by itself, apart from its sweep.
///
/// @see Solved#cells()
public final class SolvedCell {
  private final Position at;
  private final BlockState expected;
  private final Part part;

  /// Makes a cell that has a block to expect, a part to set, or both.
  ///
  /// @param at the cell
  /// @param expected the block the solver found there, or null when the cell may hold anything
  /// @param part what the cell is given, or null to clear it
  public SolvedCell(Position at, BlockState expected, Part part) {
    this.at = at;
    this.expected = expected;
    this.part = part;
  }

  /// @return the cell
  public Position at() {
    return at;
  }

  /// @return the block the solver found there, or null when the cell may hold anything
  public BlockState expected() {
    return expected;
  }

  /// @return what the cell is given, or null when it is cleared
  public Part part() {
    return part;
  }
}
