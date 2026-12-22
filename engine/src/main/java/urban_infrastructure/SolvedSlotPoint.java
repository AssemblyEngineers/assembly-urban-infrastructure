package urban_infrastructure;

import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// One place of a slot, where a lamp or another part may stand.
///
/// @see SolvedLine#points(int)
public final class SolvedSlotPoint {
  private final Position at;
  private final Side facing;

  /// Makes a point of a slot.
  ///
  /// @param at the cell
  /// @param facing the way the line runs there, one of the four level sides
  public SolvedSlotPoint(Position at, Side facing) {
    this.at = at;
    this.facing = facing;
  }

  /// @return the cell
  public Position at() {
    return at;
  }

  /// @return the way the line runs there
  public Side facing() {
    return facing;
  }
}
