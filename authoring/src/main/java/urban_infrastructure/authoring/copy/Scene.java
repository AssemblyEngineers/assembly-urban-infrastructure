package urban_infrastructure.authoring.copy;

import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The built blocks of the boxes of a survey, told apart from the ground. It reads the world only
/// where asked, and everything it holds is in the order of x, then z, then y.
///
/// @param built the blocks somebody built, by position
/// @param world what a cell of the world is, also outside the boxes
/// @param usual the default state of each block of `built`, by its id
record Scene(
    NavigableMap<Position, BlockState> built,
    Function<Position, Ground> world,
    Function<String, BlockState> usual) {
  /// The order of every collection of positions of a survey.
  static int compare(Position a, Position b) {
    int x = Long.compare(a.x(), b.x());
    if (x != 0) {
      return x;
    }
    int z = Long.compare(a.z(), b.z());
    return z != 0 ? z : Long.compare(a.y(), b.y());
  }

  static <V> TreeMap<Position, V> byPosition() {
    return new TreeMap<>(Scene::compare);
  }

  static TreeSet<Position> positions() {
    return new TreeSet<>(Scene::compare);
  }

  /// The built blocks that stand on natural ground: in each run of built blocks, one on another,
  /// whose lowest has rock or soil directly under it, those of its first two blocks, as a footing
  /// and the column on it are. What is of a third lies on the support and is not part of it.
  NavigableSet<Position> grounded() {
    var changes = Scene.<Integer>byPosition();
    for (var entry : built.entrySet()) {
      Position at = entry.getKey();
      Position under = new Position(at.x(), at.y() - 1, at.z());
      Integer below = changes.get(under);
      if (below != null) {
        boolean same = built.get(under).block().equals(entry.getValue().block());
        if (same || below == 0) {
          changes.put(at, same ? below : 1);
        }
      } else if (!built.containsKey(under) && bears(world.apply(under))) {
        changes.put(at, 0);
      }
    }
    var grounded = positions();
    grounded.addAll(changes.keySet());
    return grounded;
  }

  private static boolean bears(Ground ground) {
    return ground == Ground.ROCK || ground == Ground.SOIL;
  }
}
