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

  /// The deck's layer: of the layers at least half as large as the largest, the lowest of those
  /// that stand over open air, so that a street under a bridge is not taken for its deck, and the
  /// lowest of all where none does. Empty when nothing built can be walked.
  static NavigableSet<Position> deck(Scene scene) {
    var left = Scene.positions();
    for (Position at : scene.built().keySet()) {
      if (scene.drawn().test(at)
          && !scene.built().containsKey(new Position(at.x(), at.y() + 1, at.z()))) {
        left.add(at);
      }
    }
    var layers = new ArrayList<NavigableSet<Position>>();
    while (!left.isEmpty()) {
      layers.add(layer(left, left.pollFirst()));
    }
    int most = layers.stream().mapToInt(NavigableSet::size).max().orElse(0);
    layers.removeIf(layer -> layer.size() * 2 < most);
    var spanning = layers.stream().filter(layer -> spans(scene, layer)).toList();
    NavigableSet<Position> deck = Scene.positions();
    double lowest = Double.MAX_VALUE;
    for (var layer : spanning.isEmpty() ? layers : spanning) {
      double height = layer.stream().mapToLong(Position::y).average().orElse(0);
      if (height < lowest) {
        lowest = height;
        deck = layer;
      }
    }
    return deck;
  }

  /// Whether most of a layer has open air under what is built below it.
  private static boolean spans(Scene scene, NavigableSet<Position> layer) {
    long over =
        layer.stream()
            .filter(at -> {
              Position under = at;
              while (scene.built().containsKey(under)) {
                under = new Position(under.x(), under.y() - 1, under.z());
              }
              return scene.world().apply(under) == Ground.OPEN;
            })
            .count();
    return over * 2 > layer.size();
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
