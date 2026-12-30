package urban_infrastructure.authoring;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// What stands round a tunnel's mouths that a front of its own shape may not reach into. A layout
/// for no site has all the room there is.
///
/// @param site the bounds of the site
/// @param crossed what the design says the tunnel crosses
/// @param neighbors the other tunnels of its road
/// @param built whether a block stood in a cell before the tunnel that it may not replace, one that
///   somebody built or that is another element's
record TunnelRoom(
    Optional<Box> site,
    List<Supports.Below> crossed,
    TunnelNeighbors neighbors,
    Predicate<Position> built) {
  static final TunnelRoom OPEN =
      new TunnelRoom(Optional.empty(), List.of(), new TunnelNeighbors(List.of()), _ -> false);

  /// What a front reaches that it may not, none where it has room. The answer comes from the
  /// design, from what it says stands there and from the ground before the tunnel, never from what
  /// the tunnel has built.
  ///
  /// @param columns the columns of the front and of the lining behind it
  /// @param bottom the lowest world height of the lining in them
  /// @param top the highest world height of the front
  Optional<String> met(TypeRequest request, Collection<Position> columns, long bottom, long top) {
    var at = new HashSet<Position>();
    for (Position column : columns) {
      for (long y = bottom; y <= top; y++) {
        at.add(new Position(column.x(), y, column.z()));
      }
    }
    if (site.isPresent() && !at.stream().allMatch(cell -> HostLine.contains(site.get(), cell))) {
      return Optional.of("reach past the edge of the site");
    }
    if (request.keepOut().isPresent()) {
      KeepOut boxes = request.keepOut().get();
      if (at.stream().anyMatch(boxes::keeps)) {
        return Optional.of("reach into a keep box");
      }
      if (at.stream().anyMatch(boxes::protects)) {
        return Optional.of("reach into a protected box");
      }
    }
    if (at.stream().anyMatch(built)) {
      return Optional.of("reach into a block that somebody built");
    }
    var ground = new HashSet<Position>();
    columns.forEach(column -> ground.add(new Position(column.x(), 0, column.z())));
    return crossed.stream()
        .filter(below ->
            below.cells().stream()
                .anyMatch(cell ->
                    cell.y() <= top + 1 && ground.contains(new Position(cell.x(), 0, cell.z()))))
        .map(below -> "reach into " + below.name().text())
        .findFirst();
  }

  /// Whether another tunnel is to take one of the stations just past a mouth.
  boolean neighbored(int station, int sign, int reach) {
    for (int past = 1; past <= reach; past++) {
      if (neighbors.cover(station + sign * past)) {
        return true;
      }
    }
    return false;
  }
}
