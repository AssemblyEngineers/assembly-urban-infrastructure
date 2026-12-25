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
/// @param found what a failed row found, as a sentence that follows the row's own, or empty
record CheckRow(
    String name,
    String sentence,
    Set<CheckKind> kinds,
    Function<CheckCells, Collection<Position>> failing,
    Function<CheckCells, String> found) {
  /// A row whose sentence and cells say it all.
  CheckRow(
      String name,
      String sentence,
      Set<CheckKind> kinds,
      Function<CheckCells, Collection<Position>> failing) {
    this(name, sentence, kinds, failing, _ -> "");
  }
}
