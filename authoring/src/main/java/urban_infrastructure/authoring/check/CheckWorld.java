package urban_infrastructure.authoring.check;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.space.Position;

/// The world a structure is built into, as the snapshot holds it, and what the caller knows of its
/// blocks. The caller gives the two tables. A solver that gives `SupportWorld.naturalBlocks` and
/// `SupportWorld.bearingBlocks`, which are Earthworks' tables with bedrock added, agrees with
/// `Supports`.
///
/// The check reads each block with `blockState`, so a saved solution is stale once one of them
/// changes. Every cell that is set or cleared is read, so building the structure makes its own
/// solution stale: it has to be solved again, with the cells the structure recorded given as its
/// own. A cell that the snapshot does not hold passes nothing.
///
/// @param snapshot the solve's view of the world, `problem.world()`
/// @param natural whether a block, by its id, is natural ground or what grows on it, which a
///   structure may replace and remove
/// @param bears whether a block, by its id, is rock that bears a structure
/// @param firm whether a block, by its id, is rock or soil that does not fall, which bears a
///   support written with `bearing = ground`
/// @param bottom the lowest height of the world. The API gives a solver no way to ask for it:
///   `problem.bounds()` is the site's box, which can end above it. The caller has to know which
///   dimension it builds in, -64 in the overworld of 1.20 and 0 in the nether and the end. What
///   lies below it is taken to bear. `minecraft:bedrock` in the world is judged by the two tables
///   like any block: Earthworks' do not list it, `SupportWorld`'s add it
/// @param built the cells that another element built. Whatever the tables say of their blocks, they
///   are no ground, and nothing stands on them
public record CheckWorld(
    SnapshotWorld snapshot,
    Predicate<String> natural,
    Predicate<String> bears,
    long bottom,
    Predicate<String> firm,
    Set<Position> built) {
  /// Checks the parts.
  public CheckWorld {
    Objects.requireNonNull(snapshot, "a check needs the snapshot");
    Objects.requireNonNull(natural, "a check needs to know which blocks are natural");
    Objects.requireNonNull(bears, "a check needs to know which blocks bear");
    Objects.requireNonNull(firm, "a check needs to know which blocks are firm ground");
    built = Collections.unmodifiableSet(new LinkedHashSet<>(built));
  }

  /// A world where no other element has built anything.
  public CheckWorld(
      SnapshotWorld snapshot,
      Predicate<String> natural,
      Predicate<String> bears,
      long bottom,
      Predicate<String> firm) {
    this(snapshot, natural, bears, bottom, firm, Set.of());
  }

  /// A world whose only firm ground is what bears.
  public CheckWorld(
      SnapshotWorld snapshot, Predicate<String> natural, Predicate<String> bears, long bottom) {
    this(snapshot, natural, bears, bottom, bears);
  }
}
