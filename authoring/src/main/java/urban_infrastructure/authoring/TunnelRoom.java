package urban_infrastructure.authoring;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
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
/// @param liquid whether water or lava stood in a cell before the tunnel
/// @param road the cells over its deck that the carried road holds
record TunnelRoom(
    Optional<Box> site,
    List<Supports.Below> crossed,
    TunnelNeighbors neighbors,
    Predicate<Position> built,
    Predicate<Position> liquid,
    Set<Position> road) {
  static final TunnelRoom OPEN =
      new TunnelRoom(
          Optional.empty(),
          List.of(),
          new TunnelNeighbors(List.of()),
          _ -> false,
          _ -> false,
          Set.of());

  /// What a front reaches that it may not, none where it has room. The answer comes from the
  /// design, from what it says stands there and from the ground before the tunnel, never from what
  /// the tunnel has built.
  ///
  /// @param columns the columns of the front and of the lining behind it, each with the lowest
  ///   world height of its blocks
  /// @param top the highest world height of the front
  /// @param opening the cells of the clear space that the front adds and of the way straight out of
  ///   it
  Optional<String> met(
      TypeRequest request, Map<Position, Long> columns, long top, Set<Position> opening) {
    var laid = new HashSet<Position>();
    columns.forEach((column, bottom) -> {
      for (long y = bottom; y <= top; y++) {
        laid.add(new Position(column.x(), y, column.z()));
      }
    });
    var at = new HashSet<Position>(laid);
    at.addAll(opening);
    if (site.isPresent() && !at.stream().allMatch(cell -> HostLine.contains(site.get(), cell))) {
      return Optional.of("reach past the edge of the assembly");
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
    // Not the way out: at a joint the next element builds there, and the next solve would read it.
    if (laid.stream().anyMatch(built)) {
      return Optional.of("reach into a block that somebody built");
    }
    if (opening.stream().anyMatch(this::flooded)) {
      return Optional.of("open beside water or lava");
    }
    var ground = new HashSet<Position>();
    columns.keySet().forEach(column -> ground.add(new Position(column.x(), 0, column.z())));
    return crossed.stream()
        .filter(below ->
            below.cells().stream()
                .anyMatch(cell ->
                    cell.y() <= top + 1 && ground.contains(new Position(cell.x(), 0, cell.z()))))
        .map(below -> "reach into " + below.name().text())
        .findFirst();
  }

  /// Whether water or lava stands in a cell or would run into it, which it doesn't from below.
  private boolean flooded(Position at) {
    return Stream.of(
            at,
            new Position(at.x() - 1, at.y(), at.z()),
            new Position(at.x() + 1, at.y(), at.z()),
            new Position(at.x(), at.y(), at.z() - 1),
            new Position(at.x(), at.y(), at.z() + 1),
            new Position(at.x(), at.y() + 1, at.z()))
        .anyMatch(liquid);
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
