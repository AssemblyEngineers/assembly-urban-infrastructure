package urban_infrastructure.authoring.copy;

import org.assemblyengine.extension.api.space.BlockState;
import org.jspecify.annotations.Nullable;

/// One column of a support, from what it holds down to the ground.
///
/// @param o its leftmost column, as an offset to the right of the line
/// @param wide the number of columns
/// @param first its first station
/// @param last its last station
/// @param top the height of its highest cell over the deck's surface
/// @param block what it is built of
/// @param lower the other block that its lower part is built of, or null
/// @param cap the beam across the deck that it holds, or null
/// @param footing the wider base under it, or null
/// @param rock whether it stands on rock, and not on soil
record Leg(
    int o,
    int wide,
    int first,
    int last,
    int top,
    BlockState block,
    Leg.@Nullable Lower lower,
    Leg.@Nullable Cap cap,
    Leg.@Nullable Footing footing,
    boolean rock) {
  /// The leg as it stands from another station.
  Leg at(int station) {
    return new Leg(o, wide, station, station + last - first, top, block, lower, cap, footing, rock);
  }

  /// The part of a leg below a height, of another block than what stands on it.
  ///
  /// @param top the height of its highest cell over the deck's surface
  record Lower(BlockState block, int top) {}

  /// @param deep how many blocks deep it is, under the deck
  /// @param out how far it reaches past the deck on each side
  record Cap(BlockState block, int deep, int out) {}

  /// @param out how far it reaches past the column all round
  /// @param deep how many blocks deep it is
  record Footing(BlockState block, int out, int deep) {}

  int to() {
    return o + wide - 1;
  }

  int thick() {
    return last - first + 1;
  }
}
