package urban_infrastructure.authoring;

import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The world of [SupportWorld#of].
record SnapshotSupportWorld(
    SnapshotWorld snapshot,
    Predicate<String> bearingBlocks,
    Predicate<String> firmBlocks,
    Predicate<String> naturalBlocks,
    Predicate<Position> ownedCells,
    long bottom)
    implements SupportWorld {
  /// What stands for the cells below the world.
  private static final BlockState BELOW = new BlockState(SupportBlocks.BEDROCK, Map.of());

  @Override
  public Optional<BlockState> block(Position at) {
    if (at.y() < bottom) {
      return Optional.of(BELOW);
    }
    try {
      return Optional.of(
          snapshot.blockState(
              Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z())));
    } catch (IllegalStateException uncaptured) {
      return Optional.empty();
    }
  }

  @Override
  public boolean bears(Position at) {
    return at.y() < bottom
        || block(at).filter(state -> bearingBlocks.test(state.block())).isPresent();
  }

  @Override
  public boolean firm(Position at) {
    return at.y() < bottom || block(at).filter(state -> firmBlocks.test(state.block())).isPresent();
  }

  @Override
  public boolean natural(Position at) {
    return block(at).filter(state -> naturalBlocks.test(state.block())).isPresent();
  }

  /// The caller's predicate reads the capture, which has no cell below the world.
  @Override
  public boolean owned(Position at) {
    return at.y() >= bottom && ownedCells.test(at);
  }
}
