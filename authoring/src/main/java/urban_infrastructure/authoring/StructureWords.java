package urban_infrastructure.authoring;

import java.util.List;
import java.util.stream.Collectors;
import org.assemblyengine.extension.api.space.Position;

/// What every kind of structure tells a builder of its solve in the same words.
final class StructureWords {
  /// How many felled trees a summary names.
  private static final int TREES_TOLD = 8;

  private StructureWords() {}

  /// Says which trees the structure fells, so that somebody can see them before accepting.
  static void tellFelled(StringBuilder text, List<Position> trees) {
    if (trees.isEmpty()) {
      return;
    }
    int told = Math.min(trees.size(), TREES_TOLD);
    text.append(" Fells ")
        .append(trees.size())
        .append(trees.size() == 1 ? " tree, at " : " trees, at ")
        .append(
            trees.subList(0, told).stream()
                .map(StructureBlocks::told)
                .collect(Collectors.joining(", ")));
    if (trees.size() > told) {
      text.append(" and ").append(trees.size() - told).append(" more");
    }
    text.append('.');
  }
}
