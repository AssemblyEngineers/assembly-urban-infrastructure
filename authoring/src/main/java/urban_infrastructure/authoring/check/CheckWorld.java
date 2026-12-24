package urban_infrastructure.authoring.check;

import java.util.Objects;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.SnapshotWorld;

/// The world a structure is built into, as the snapshot holds it, and what the caller knows of its
/// blocks. The two tables are Earthworks' and are not published yet, so the caller gives them.
///
/// The check reads each block with `blockState`, so a saved solution is stale once one of them
/// changes. A block that the snapshot does not hold passes no row that asks about it.
///
/// @param snapshot the solve's view of the world, `problem.world()`
/// @param natural whether a block, by its id, is natural ground or what grows on it, which a
///   structure may replace and remove
/// @param bears whether a block, by its id, is rock that bears a structure
/// @param bottom the lowest height of the world, which is -64 in an overworld. A site's bounds can
///   end above it. What lies below it is taken to bear
public record CheckWorld(
    SnapshotWorld snapshot, Predicate<String> natural, Predicate<String> bears, long bottom) {
  /// Checks the parts.
  public CheckWorld {
    Objects.requireNonNull(snapshot, "a check needs the snapshot");
    Objects.requireNonNull(natural, "a check needs to know which blocks are natural");
    Objects.requireNonNull(bears, "a check needs to know which blocks bear");
  }
}
