package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import java.util.Optional;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// One solve of a structure, as the classes that every kind shares ask of it.
///
/// @param problem the solve
/// @param before the world as it was before the structure, which every read of the ground goes to
/// @param ground which blocks are natural ground
/// @param design what the structure's kind gives
record StructureContext(
    Problem problem, SnapshotWorld before, NaturalGround ground, StructureDesign design) {
  /// The block that was at a cell before the structure, empty when the snapshot does not hold it.
  Optional<BlockState> block(Position at) {
    return StructureBlocks.block(before, at);
  }

  /// The block that is at a cell now, empty when the snapshot does not hold it.
  Optional<BlockState> captured(Position at) {
    return StructureBlocks.block(problem.world(), at);
  }

  /// The structure as a reason names it first, such as "The wall dyke".
  String subject() {
    return "The " + design.word() + " " + problem.element().name().text();
  }
}
