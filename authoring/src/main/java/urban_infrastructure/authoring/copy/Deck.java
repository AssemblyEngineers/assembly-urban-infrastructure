package urban_infrastructure.authoring.copy;

import java.util.NavigableMap;
import org.assemblyengine.extension.api.space.BlockState;

/// The deck of a bridge as one cross-section: what stands at the same place at most stations.
///
/// @param left the outermost column on the left of the line, as an offset to the right of it
/// @param right the outermost column on the right
/// @param section the block at each place of the cross-section
/// @param bay the number of stations after which the cross-sections repeat, 1 where they are alike
record Deck(int left, int right, NavigableMap<Spot, BlockState> section, int bay) {
  int width() {
    return right - left + 1;
  }

  /// The height of the lowest cell of the deck.
  int soffit() {
    return section.keySet().stream().mapToInt(Spot::dy).min().orElse(0);
  }

  /// The height of the highest cell that stands on an edge column, 0 where neither has one.
  int parapet() {
    return section.keySet().stream()
        .filter(spot -> spot.o() == left || spot.o() == right)
        .mapToInt(Spot::dy)
        .max()
        .orElse(0);
  }
}
