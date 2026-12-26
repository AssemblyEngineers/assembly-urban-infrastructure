package urban_infrastructure.authoring;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// The rules of `faces = road`: which sides a part reaches to, which sides of a place have roadway,
/// and which part of a chain of `else` parts stands there and which way it faces.
///
/// A part that reaches to neither side has no facing and stands anywhere. One that reaches to one
/// side is turned toward the roadway, and keeps the way it faces where both sides have one. One
/// that reaches to both stands only between two. A part that its place does not allow gives way to
/// its `else`.
final class FixtureFacing {
  private FixtureFacing() {}

  /// The sides a part reaches to, seen along its forward.
  enum Reach {
    NEITHER,
    LEFT,
    RIGHT,
    BOTH
  }

  /// Whether there is roadway on each side of a place, seen along the way its part would face.
  record Sides(boolean left, boolean right) {}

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
      Reach reach = chain.get(part);
      boolean own =
          switch (reach) {
            case NEITHER -> true;
            case LEFT -> sides.left();
            case RIGHT -> sides.right();
            case BOTH -> sides.left() && sides.right();
          };
      if (own) {
        return Optional.of(new Choice(part, forward));
      }
      // Turned around, a part that reaches to one side reaches to the other.
      boolean turned = reach == Reach.LEFT && sides.right() || reach == Reach.RIGHT && sides.left();
      if (turned) {
        return Optional.of(new Choice(part, turnedAround(forward)));
      }
    }
    return Optional.empty();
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

  /// A roadway by how far it reaches along each row and column of the site, at whatever height.
  static final class Roadway {
    /// The least and the greatest z of the roadway at each x, and x at each z.
    private final Map<Long, long[]> alongZ = new HashMap<>();

    private final Map<Long, long[]> alongX = new HashMap<>();

    Roadway(Collection<Position> cells) {
      for (Position at : cells) {
        widen(alongZ, at.x(), at.z());
        widen(alongX, at.z(), at.x());
      }
    }

    private static void widen(Map<Long, long[]> extents, long key, long value) {
      long[] extent = extents.computeIfAbsent(key, _ -> new long[] {value, value});
      extent[0] = Math.min(extent[0], value);
      extent[1] = Math.max(extent[1], value);
    }

    /// The sides of a place that have roadway, looking straight across the line from it, however
    /// far. Where the line itself is roadway, the side it is on has it: straight across from a
    /// place outside a corner or past the end of a slant there may be none, with the road right
    /// beside it.
    ///
    /// @param forward the way the line runs at the place's station
    /// @param across how many blocks to the right of the line the place is
    /// @param onRoad whether the line at the place's station is a road
    Sides beside(Position at, Side forward, int across, boolean onRoad) {
      Position ahead = Walk.step(forward);
      boolean left = beyond(at, ahead.z(), -ahead.x()) || onRoad && across > 0;
      boolean right = beyond(at, -ahead.z(), ahead.x()) || onRoad && across < 0;
      return new Sides(left, right);
    }

    /// Whether the roadway has a cell from a place on, going one way along x or z.
    private boolean beyond(Position at, long east, long south) {
      if (east == 0) {
        long[] extent = alongZ.get(at.x());
        return extent != null && (south > 0 ? extent[1] > at.z() : extent[0] < at.z());
      }
      long[] extent = alongX.get(at.z());
      return extent != null && (east > 0 ? extent[1] > at.x() : extent[0] < at.x());
    }
  }
}
