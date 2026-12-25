package urban_infrastructure.authoring.check;

import java.util.List;
import org.assemblyengine.extension.api.space.Position;

/// A row that failed.
///
/// @param row the row's stable name
/// @param sentence what the row holds a structure to, and what it found where the row says it
/// @param cells every cell that breaks it, at least one, by y, then z, then x
public record CheckFailure(String row, String sentence, List<Position> cells) {
  /// Copies the cells.
  public CheckFailure {
    cells = List.copyOf(cells);
  }
}
