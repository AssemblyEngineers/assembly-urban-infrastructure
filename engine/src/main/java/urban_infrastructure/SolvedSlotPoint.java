package urban_infrastructure;

import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// One place of a slot, where a lamp or another part may stand.
///
/// @see SolvedLine#points(int)
public final class SolvedSlotPoint {
  private final int station;
  private final Position at;
  private final Side facing;

  /// Makes a point of a slot.
  ///
  /// @param station the station of the line it is at
  /// @param at the cell
  /// @param facing the way the line runs there, one of the four level sides
  public SolvedSlotPoint(int station, Position at, Side facing) {
    this.station = station;
    this.at = at;
    this.facing = facing;
  }

  /// @return the station of the line it is at
  public int station() {
    return station;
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
