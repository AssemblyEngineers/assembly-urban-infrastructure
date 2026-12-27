package urban_infrastructure.authoring;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.check.CheckBore;

/// The blocks of the ways in that a tunnel empties itself. The approach outside a portal belongs to
/// the earthwork that fits the tunnel, so the tunnel takes only the blocks under ground that it
/// asks to keep, as at the stair of a slanted mouth or in a bend. Where it asks for the floor
/// level, or for nothing, the earthwork has the column. A column stays as it is where one of the
/// blocks to take is sand or gravel, or where taking them would leave sand or gravel on nothing.
final class TunnelWayIn {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  private TunnelWayIn() {}

  /// @param mouths the portals, with the way in at each
  /// @param own the cells that the tunnel sets
  /// @param bore the clear space, which is emptied whatever this finds
  static List<Position> emptied(
      StructureContext context,
      List<TunnelMouth> mouths,
      Set<Position> own,
      Set<Position> bore,
      TunnelApproach approach,
      TunnelCover cover) {
    var covered = new HashMap<Position, Long>();
    cover.columns().stream()
        .filter(TunnelCover.Column::asks)
        .forEach(column -> covered.put(column.at(), column.top()));
    var found = new TreeSet<Position>(ORDER);
    mouths.stream()
        .flatMap(mouth -> mouth.way().stream())
        .filter(at -> !context.carried().contains(at))
        .filter(at -> at.y() <= kept(approach, covered, column(at)))
        .forEach(found::add);
    var left = new TreeSet<Position>(ORDER);
    for (Position at : found) {
      Position above = up(at);
      while (found.contains(above) || bore.contains(above)) {
        above = up(above);
      }
      if (falls(context, at) || !own.contains(above) && falls(context, above)) {
        left.add(column(at));
      }
    }
    return found.stream().filter(at -> !left.contains(column(at))).toList();
  }

  /// Whether a block falls, as the ground was before the tunnel, so that a solve after the build
  /// finds the same.
  private static boolean falls(StructureContext context, Position at) {
    return context.block(at).filter(CheckBore::falls).isPresent();
  }

  /// The height up to which the tunnel keeps the ground of a column.
  private static long kept(TunnelApproach approach, Map<Position, Long> covered, Position column) {
    return approach.kept(column).orElse(covered.getOrDefault(column, Long.MIN_VALUE));
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  private static Position up(Position at) {
    return new Position(at.x(), at.y() + 1, at.z());
  }
}
