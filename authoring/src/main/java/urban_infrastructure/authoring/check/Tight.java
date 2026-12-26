package urban_infrastructure.authoring.check;

import static urban_infrastructure.authoring.check.CheckCells.up;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// Whether water gets no further at a cell past or under a wall that holds it, once the wall is
/// built. The solver and the check ask the same question here.
///
/// @param stands whether a block holds water back for as long as it stands
/// @param loose whether a block is ground that falls
/// @param bears whether ground that falls rests on a block
public record Tight(
    Predicate<BlockState> stands, Predicate<BlockState> loose, Predicate<BlockState> bears) {
  /// Checks that all three are there.
  public Tight {
    Objects.requireNonNull(stands, "a seal needs the blocks that stand");
    Objects.requireNonNull(loose, "a seal needs the ground that falls");
    Objects.requireNonNull(bears, "a seal needs the blocks that bear");
  }

  /// Whether a cell holds a block that stands, or ground that falls and rests on something.
  ///
  /// @param finished the block at a cell once the wall is built, empty where it is not known
  public boolean at(Function<Position, Optional<BlockState>> finished, Position at) {
    Optional<BlockState> held = finished.apply(at);
    if (held.isEmpty()) {
      return false;
    }
    if (stands.test(held.get())) {
      return true;
    }
    Position under = at;
    while (finished.apply(under).filter(loose).isPresent()) {
      under = up(under, -1);
    }
    return !under.equals(at) && finished.apply(under).filter(bears).isPresent();
  }
}
