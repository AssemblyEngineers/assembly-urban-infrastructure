package urban_infrastructure.authoring.copy;

import java.util.NavigableSet;
import java.util.stream.IntStream;
import org.assemblyengine.extension.api.space.Position;

/// Guesses what kind of structure a scene holds. A bridge has a layer that can be walked with open
/// air under it, a wall stands on the ground along nearly all of its length, and a tunnel has walls
/// on both sides under its roof down to a floor that lies on the ground.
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

  /// The farthest to a side that the wall of a bore is looked for.
  private static final int WIDEST_BORE = 33;

  enum Kind {
    BRIDGE,
    WALL,
    TUNNEL
  }

  private KindFinder() {}

  /// What the blocks in the boxes as they were drawn hold. Whether one of those stands on the
  /// ground is known from all that was read, so that a box whose floor is above the ground holds
  /// the same kind of thing as one that reaches it.
  static Kind find(Scene read) {
    Scene scene = read.above();
    if (scene.built().isEmpty()) {
      throw new IllegalArgumentException("a scene with nothing built has no kind");
    }
    NavigableSet<Position> layer = Walkable.deck(scene);
    NavigableSet<Position> grounded = read.grounded();
    grounded.removeIf(read.drawn().negate());
    if (tunnel(scene, grounded, layer)) {
      return Kind.TUNNEL;
    }
    if (wall(read, layer)) {
      return Kind.WALL;
    }
    // A wide footing can be the lowest walkable layer of a wall. In that case the crown,
    // rather than the footing, gives the line to test.
    var upper = Scene.positions();
    read.built().keySet().stream()
        .filter(read.drawn())
        .filter(at -> !read.built().containsKey(higher(at, 1)))
        .forEach(upper::add);
    return wall(read, upper) ? Kind.WALL : Kind.BRIDGE;
  }

  /// Whether much of the walkable layer is in a bore: a floor on the ground with something built
  /// over it, or a roof with open air under it down to a floor that was built on the ground.
  private static boolean tunnel(
      Scene scene, NavigableSet<Position> grounded, NavigableSet<Position> layer) {
    var along = layer.stream().mapToLong(Position::x).summaryStatistics();
    var across = layer.stream().mapToLong(Position::z).summaryStatistics();
    boolean eastward = along.getMax() - along.getMin() >= across.getMax() - across.getMin();
    long bored =
        layer.stream()
            .filter(at ->
                floor(scene, at) && walled(scene, higher(at, 2), eastward)
                    || roof(scene, grounded, at) && walled(scene, higher(at, -2), eastward))
            .count();
    return bored * 3 > layer.size();
  }

  /// Whether something is built to both sides of a place, across a line that runs east or south.
  /// The piers under a bridge stand so at a few of its stations only.
  private static boolean walled(Scene scene, Position at, boolean eastward) {
    return beside(scene, at, eastward, -1) && beside(scene, at, eastward, 1);
  }

  private static boolean beside(Scene scene, Position at, boolean eastward, int side) {
    return IntStream.rangeClosed(1, WIDEST_BORE)
        .mapToObj(away ->
            eastward
                ? new Position(at.x(), at.y(), at.z() + side * away)
                : new Position(at.x() + side * away, at.y(), at.z()))
        .anyMatch(scene.built()::containsKey);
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
    int standing = 0;
    for (Position at : layer) {
      int height = 0;
      var down = at;
      while (scene.built().containsKey(down)) {
        height++;
        down = new Position(down.x(), down.y() - 1, down.z());
      }
      Ground below = scene.world().apply(down);
      standing += height >= LOWEST_WALL && (below == Ground.ROCK || below == Ground.SOIL) ? 1 : 0;
    }
    int open = 0;
    for (Position at : layer) {
      Position under = new Position(at.x(), at.y() - 1, at.z());
      open +=
          !scene.built().containsKey(under) && scene.world().apply(under) == Ground.OPEN ? 1 : 0;
    }
    boolean spans = open >= Math.max(LEAST_OPEN, layer.size() / OPEN_SHARE);
    return !spans && standing * 100 >= layer.size() * STANDING_PERCENT
        || standing * 2 >= layer.size() && !spansAlongLine(scene, layer);
  }

  /// A coping can project beyond the body, leaving open air at both edges of every station. A
  /// bridge instead has whole stations with no column reaching the ground.
  private static boolean spansAlongLine(Scene scene, NavigableSet<Position> layer) {
    var xs = layer.stream().mapToLong(Position::x).summaryStatistics();
    var zs = layer.stream().mapToLong(Position::z).summaryStatistics();
    boolean x = xs.getMax() - xs.getMin() >= zs.getMax() - zs.getMin();
    var stations = new java.util.TreeSet<Long>();
    var solid = new java.util.TreeSet<Long>();
    for (var at : layer) {
      long station = x ? at.x() : at.z();
      stations.add(station);
      Position below = at;
      while (scene.built().containsKey(below)) {
        below = higher(below, -1);
      }
      Ground ground = scene.world().apply(below);
      if (ground == Ground.ROCK || ground == Ground.SOIL) {
        solid.add(station);
      }
    }
    return !solid.containsAll(stations);
  }
}
