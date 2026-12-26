package urban_infrastructure.authoring;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// The rules of `faces = road`: which sides a part reaches to, which sides of a place have roadway,
/// and which part of a chain of `else` parts stands there and which way it faces.
///
/// A part that reaches to neither side has no facing and stands anywhere. One that reaches to one
/// side is turned toward the roadway, and where both sides have one, toward the nearer, the line's
/// own road being the nearest of all. One that reaches to both stands only between two. A part that
/// its place does not allow gives way to its `else`.
final class FixtureFacing {
  private FixtureFacing() {}

  /// The sides a part reaches to, seen along its forward.
  enum Reach {
    NEITHER,
    LEFT,
    RIGHT,
    BOTH
  }

  /// How far the roadway is on each side of a place, seen along the way its part would face: the
  /// blocks straight across to the nearest that counts, [#OWN] for the road of the line itself, or
  /// [#NONE].
  record Sides(int left, int right) {
    static final int OWN = 0;
    static final int NONE = Integer.MAX_VALUE;
  }

  /// The part of a chain that stands, by its number in the chain, and its forward.
  record Choice(int part, Side forward) {}

  /// The sides that have a cell beyond the foot of a part, which is its lowest cells.
  ///
  /// @param cells the part's cells as a kit gives them: forward is x, up is y and right is z
  static Reach reach(Set<Position> cells) {
    long foot = cells.stream().mapToLong(Position::y).min().orElseThrow();
    var feet =
        cells.stream().filter(at -> at.y() == foot).mapToLong(Position::z).summaryStatistics();
    boolean left = cells.stream().anyMatch(at -> at.z() < feet.getMin());
    boolean right = cells.stream().anyMatch(at -> at.z() > feet.getMax());

    if (left && right) {
      return Reach.BOTH;
    }
    if (left) {
      return Reach.LEFT;
    }
    return right ? Reach.RIGHT : Reach.NEITHER;
  }

  /// A part and the parts that stand in for it, each the `else` of the one before. A chain that
  /// leads in a circle ends before the part it would come back to.
  static List<Name> chain(Name first, Function<Name, Optional<Name>> otherwise) {
    var chain = new LinkedHashSet<Name>();
    Optional<Name> next = Optional.of(first);
    while (next.isPresent() && chain.add(next.get())) {
      next = otherwise.apply(next.get());
    }
    return List.copyOf(chain);
  }

  /// The first part of a chain that a place allows, or none.
  ///
  /// @param forward the way a part faces there without this rule
  static Optional<Choice> choose(List<Reach> chain, Sides sides, Side forward) {
    for (int part = 0; part < chain.size(); part++) {
      Optional<Side> faced = faced(chain.get(part), sides, forward);
      if (faced.isPresent()) {
        return Optional.of(new Choice(part, faced.get()));
      }
    }
    return Optional.empty();
  }

  /// The forward a part has where a place allows it.
  private static Optional<Side> faced(Reach reach, Sides sides, Side forward) {
    return switch (reach) {
      case NEITHER -> Optional.of(forward);
      case LEFT -> toward(sides.left(), sides.right(), forward);
      case RIGHT -> toward(sides.right(), sides.left(), forward);
      case BOTH ->
          Optional.of(forward)
              .filter(_ -> sides.left() != Sides.NONE && sides.right() != Sides.NONE);
    };
  }

  /// The forward of a part that reaches to one side. Turned around, it reaches to the other.
  ///
  /// @param own how far the roadway is on the side the part reaches to
  /// @param other how far it is on the other side
  private static Optional<Side> toward(int own, int other, Side forward) {
    if (own == Sides.NONE && other == Sides.NONE) {
      return Optional.empty();
    }
    return Optional.of(own <= other ? forward : turnedAround(forward));
  }

  private static Side turnedAround(Side forward) {
    return switch (forward) {
      case NORTH -> Side.SOUTH;
      case SOUTH -> Side.NORTH;
      case EAST -> Side.WEST;
      case WEST -> Side.EAST;
      case UP, DOWN -> throw new IllegalArgumentException("a line runs level, not up or down");
    };
  }

  /// A roadway by the heights it has in each column of the site.
  static final class Roadway {
    private final Map<Position, NavigableSet<Long>> heights = new HashMap<>();
    private final int within;

    /// @param cells the surface of the roadway
    /// @param within how far from a place a roadway may be to count, across the line, and as much
    ///   higher or lower
    Roadway(Collection<Position> cells, int within) {
      this.within = within;
      for (Position at : cells) {
        heights.computeIfAbsent(new Position(at.x(), 0, at.z()), _ -> new TreeSet<>()).add(at.y());
      }
    }

    /// How far the roadway is on each side of a place, looking straight across the line from it.
    /// Where the line itself is roadway, the side it is on has it at any distance and height:
    /// straight across from a place outside a corner or past the end of a slant there may be none,
    /// with the road right beside it.
    ///
    /// @param forward the way the line runs at the place's station
    /// @param across how many blocks to the right of the line the place is
    /// @param onRoad whether the line at the place's station is a road
    Sides beside(Position at, Side forward, int across, boolean onRoad) {
      Position ahead = Walk.step(forward);
      int left = onRoad && across > 0 ? Sides.OWN : nearest(at, ahead.z(), -ahead.x());
      int right = onRoad && across < 0 ? Sides.OWN : nearest(at, -ahead.z(), ahead.x());
      return new Sides(left, right);
    }

    /// How many blocks from a place the first cell of the roadway is that counts, going one way
    /// along x or z.
    private int nearest(Position at, long east, long south) {
      for (int step = 1; step <= within; step++) {
        var column = new Position(at.x() + step * east, 0, at.z() + step * south);
        NavigableSet<Long> found = heights.get(column);
        Long height = found == null ? null : found.ceiling(at.y() - within);
        if (height != null && height <= at.y() + within) {
          return step;
        }
      }
      return Sides.NONE;
    }
  }
}
