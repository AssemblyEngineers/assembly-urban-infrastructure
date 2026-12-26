package urban_infrastructure.authoring.copy;

import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// One built block as the readers see it.
///
/// @param at where it lies along and about the line
/// @param state the block with the states a kit writes of it, turned as for a line running east
/// @param where the block of the world
/// @param grounded whether it stands on natural ground, through the built blocks under it
record Cell(At at, BlockState state, Position where, boolean grounded) {
  String block() {
    return state.block();
  }
}
