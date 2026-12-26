package urban_infrastructure.authoring.copy;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableSet;
import org.assemblyengine.extension.api.space.Position;

/// The layers of built blocks that can be walked: blocks with nothing built on them, joined where
/// they lie beside each other at most a block apart in height.
final class Walkable {
  private Walkable() {}

  /// The deck's layer: of the layers at least half as large as the largest, the lowest. Empty when
  /// nothing built can be walked.
  static NavigableSet<Position> deck(Scene scene) {
    var left = Scene.positions();
    for (Position at : scene.built().keySet()) {
      if (!scene.built().containsKey(new Position(at.x(), at.y() + 1, at.z()))) {
        left.add(at);
      }
    }
    var layers = new ArrayList<NavigableSet<Position>>();
    while (!left.isEmpty()) {
      layers.add(layer(left, left.pollFirst()));
    }
    int most = layers.stream().mapToInt(NavigableSet::size).max().orElse(0);
    NavigableSet<Position> deck = Scene.positions();
    double lowest = Double.MAX_VALUE;
    for (var layer : layers) {
      if (layer.size() * 2 < most) {
        continue;
      }
      double height = layer.stream().mapToLong(Position::y).average().orElse(0);
      if (height < lowest) {
        lowest = height;
        deck = layer;
      }
    }
    return deck;
  }

  private static NavigableSet<Position> layer(NavigableSet<Position> left, Position start) {
    var layer = Scene.positions();
    var next = new ArrayDeque<Position>(List.of(start));
    while (!next.isEmpty()) {
      Position at = next.remove();
      layer.add(at);
      for (int dx = -1; dx <= 1; dx++) {
        for (int dz = -1; dz <= 1; dz++) {
          for (int dy = -1; dy <= 1; dy++) {
            Position beside = new Position(at.x() + dx, at.y() + dy, at.z() + dz);
            if (left.remove(beside)) {
              next.add(beside);
            }
          }
        }
      }
    }
    return layer;
  }
}
