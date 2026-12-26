package urban_infrastructure.authoring.copy;

import java.util.NavigableSet;
import java.util.stream.IntStream;
import org.assemblyengine.extension.api.space.Position;

/// Guesses what kind of structure a scene holds. A bridge has a layer that can be walked with open
/// air under it, a wall stands on the ground along nearly all of its length, and a tunnel has walls
/// under its roof down to a floor that lies on the ground.
final class KindFinder {
  /// The fewest stations with open air under the deck that make a bridge, and the share of them.
  private static final int LEAST_OPEN = 4;

  private static final int OPEN_SHARE = 10;

  /// The blocks of a column that stands on the ground, and the share of them in a wall.
  private static final int STANDING_PERCENT = 80;

  private static final int LOWEST_WALL = 3;

  /// The least and the most that a tunnel's roof stands over its floor.
  private static final int LOWEST_BORE = 3;

  private static final int DEEPEST_BORE = 16;

  enum Kind {
    BRIDGE,
    WALL,
    TUNNEL
  }

  private KindFinder() {}

  static Kind find(Scene scene) {
    if (scene.built().isEmpty()) {
      throw new IllegalArgumentException("a scene with nothing built has no kind");
    }
    NavigableSet<Position> layer = Walkable.deck(scene);
    if (tunnel(scene, layer)) {
      return Kind.TUNNEL;
    }
    return wall(scene, layer) ? Kind.WALL : Kind.BRIDGE;
  }

  /// Whether much of the walkable layer is in a bore: a floor on the ground with something built
  /// over it, or a roof with open air under it down to a floor that was built on the ground.
  private static boolean tunnel(Scene scene, NavigableSet<Position> layer) {
    var grounded = scene.grounded();
    long bored = layer.stream().filter(at -> floor(scene, at) || roof(scene, grounded, at)).count();
    return bored * 3 > layer.size();
  }

  private static boolean floor(Scene scene, Position at) {
    Ground under = scene.world().apply(higher(at, -1));
    return (under == Ground.ROCK || under == Ground.SOIL)
        && IntStream.rangeClosed(LOWEST_BORE, DEEPEST_BORE)
            .anyMatch(up -> scene.built().containsKey(higher(at, up)));
  }

  private static boolean roof(Scene scene, NavigableSet<Position> grounded, Position at) {
    return !scene.built().containsKey(higher(at, -1))
        && IntStream.rangeClosed(LOWEST_BORE, DEEPEST_BORE)
            .mapToObj(down -> higher(at, -down))
            .filter(scene.built()::containsKey)
            .findFirst()
            .map(grounded::contains)
            .orElse(false);
  }

  private static Position higher(Position at, int by) {
    return new Position(at.x(), at.y() + by, at.z());
  }

  /// Whether nearly every column of the built blocks stands on the ground, up to a height a person
  /// cannot step over, so that nothing is spanned.
  private static boolean wall(Scene scene, NavigableSet<Position> layer) {
    var grounded = scene.grounded();
    int standing = 0;
    for (Position at : layer) {
      int height = 0;
      var down = at;
      while (grounded.contains(down)) {
        height++;
        down = new Position(down.x(), down.y() - 1, down.z());
      }
      standing += height >= LOWEST_WALL && !scene.built().containsKey(down) ? 1 : 0;
    }
    int open = 0;
    for (Position at : layer) {
      Position under = new Position(at.x(), at.y() - 1, at.z());
      open +=
          !scene.built().containsKey(under) && scene.world().apply(under) == Ground.OPEN ? 1 : 0;
    }
    boolean spans = open >= Math.max(LEAST_OPEN, layer.size() / OPEN_SHARE);
    return !spans && standing * 100 >= layer.size() * STANDING_PERCENT;
  }
}
