package urban_infrastructure.authoring.check;

import java.util.Collection;
import java.util.Set;
import java.util.function.Function;
import org.assemblyengine.extension.api.space.Position;

/// One row of the table that [StructureCheck] runs.
///
/// @param name the row's stable name
/// @param sentence what the row holds a structure to, for people
/// @param kinds the kinds of structure it applies to
/// @param failing the cells that break the row, in any order and each possibly more than once, none
///   when it holds
record CheckRow(
    String name,
    String sentence,
    Set<CheckKind> kinds,
    Function<CheckCells, Collection<Position>> failing) {}
