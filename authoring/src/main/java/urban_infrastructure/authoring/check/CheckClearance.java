package urban_infrastructure.authoring.check;

import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.extension.api.space.Position;

/// A road or a water under a structure, and how much stays clear above it.
///
/// @param cells the blocks of the roadway, or the water's surface blocks, in any order
/// @param clear how many blocks above each of them nothing of the structure may stand
public record CheckClearance(Set<Position> cells, long clear) {
  /// Copies the cells and checks the height.
  ///
  /// @throws IllegalArgumentException when `clear` is below 0, which is a fault of the caller
  public CheckClearance {
    cells = Collections.unmodifiableSet(new TreeSet<>(cells));
    if (clear < 0) {
      throw new IllegalArgumentException("a clear height is 0 or more, not " + clear);
    }
  }
}
