package urban_infrastructure.authoring.copy;

import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// One built block as the readers see it.
///
/// @param at where it lies along and about the line
/// @param state the block with the states a kit writes of it, turned as for a line running east, as
///   a section of the kit and a brace take it
/// @param kept the same states not turned, as a guide, a support, a cap or an abutment takes them,
///   which are laid as the kit writes them
/// @param where the block of the world
/// @param grounded whether it stands on natural ground, through the built blocks under it
record Cell(At at, BlockState state, BlockState kept, Position where, boolean grounded) {
  String block() {
    return state.block();
  }
}
