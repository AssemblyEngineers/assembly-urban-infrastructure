package urban_infrastructure.authoring.check;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.KeepOut;

/// Everything the rows need to know, which the caller of [StructureCheck#run] builds after it has
/// lowered its forms.
///
/// ```java
/// var request =
///     new CheckRequest(
///         CheckKind.BRIDGE,
///         KeepOut.read(problem),
///         lowered.cells(),
///         removed,
///         box,
///         new CheckWorld(problem.world(), natural, bears, problem.bounds().min().y()),
///         roads,
///         water,
///         hostDeck,
///         recorded);
/// ```
///
/// @param kind the kind of structure, which picks the rows
/// @param keepOut the structure's name, its keep boxes and the site's protections
/// @param cells what `Problem.lower` gives for the forms of the solved file, with the part of each
///   cell. A cell without a part is one that is cleared
/// @param removed the cells the solved file clears, which no form sets
/// @param declared the box the solver says it stays inside
/// @param world the snapshot and what its blocks are
/// @param roads each roadway under the structure
/// @param water each water under the structure
/// @param carried the blocks of the deck of the element the structure carries, which stay that
///   element's, or none
/// @param own the cells the structure has recorded as its own, which it may replace and remove
public record CheckRequest(
    CheckKind kind,
    KeepOut keepOut,
    Map<Position, LoweredCell> cells,
    Set<Position> removed,
    Box declared,
    CheckWorld world,
    List<CheckClearance> roads,
    List<CheckClearance> water,
    Set<Position> carried,
    Set<Position> own) {
  /// Copies the collections.
  public CheckRequest {
    Objects.requireNonNull(kind, "a check needs the kind of structure");
    Objects.requireNonNull(keepOut, "a check needs the boxes to keep out of");
    Objects.requireNonNull(declared, "a check needs the box the solver declared");
    Objects.requireNonNull(world, "a check needs the world");
    cells = Map.copyOf(cells);
    removed = Set.copyOf(removed);
    roads = List.copyOf(roads);
    water = List.copyOf(water);
    carried = Set.copyOf(carried);
    own = Set.copyOf(own);
  }
}
