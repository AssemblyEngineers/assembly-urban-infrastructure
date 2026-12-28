package urban_infrastructure.authoring;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.check.CheckBore;
import urban_infrastructure.authoring.check.CheckMembers;

/// What a headwall or a collar has to cover, worked out from the type and the line for the check.
/// Nothing here is read from what the layout laid for a portal, so that a portal laid too narrow,
/// too low or open over its mouth fails its row.
///
/// Across the line it reaches `portal_out` past the lining on each side, and up it reaches
/// `portal_up` over the lining's roof. Beside the clear width it stands from the floor up, and over
/// the clear width from the clear height up.
final class TunnelPortalCover {
  private static final int COURSES = 3;

  private TunnelPortalCover() {}

  /// @param mouth the portal, of which only the station and the reach of the lining are read
  /// @param line the line with the stretch that is built
  /// @param walk the columns beside the line
  /// @param taken the columns, at height 0, of the clear space and of the carried deck, which no
  ///   founded column of a headwall is in
  /// @param width the clear width
  static CheckBore.Portal of(
      TunnelMouth mouth,
      TypeSpec.Tunnel tunnel,
      StructureLine line,
      Supports.Walked walk,
      Set<Position> taken,
      long width) {
    boolean headwall =
        tunnel.portalSection().isEmpty() && tunnel.portalForm() == TypeSpec.Portal.HEADWALL;
    if (!headwall && !tunnel.collar()) {
      return new CheckBore.Portal(Optional.empty(), Set.of(), mouth.mouth());
    }

    long floor = line.stations().get(mouth.station()).y();
    long top = floor + mouth.roof() + tunnel.portalUp();
    var cover = new LinkedHashSet<Position>();
    var beside = new LinkedHashSet<Position>();
    var threshold = new LinkedHashSet<Position>();
    for (long across = mouth.left() - tunnel.portalOut();
        across <= mouth.right() + tunnel.portalOut();
        across++) {
      boolean over = across >= -((width - 1) / 2) && across <= width / 2;
      for (Position block : walk.stretch(across, mouth.station())) {
        for (long y = floor + (over ? tunnel.clearHeight() : 0) + 1; y <= top; y++) {
          cover.add(new Position(block.x(), y, block.z()));
        }
        var column = new Position(block.x(), 0, block.z());
        if (over) {
          threshold.add(new Position(block.x(), floor, block.z()));
        } else if (!taken.contains(column)) {
          beside.add(column);
        }
      }
    }
    addGaps(mouth, tunnel, walk, width, floor, top, taken, cover, beside);
    cover.removeAll(mouth.way());
    Optional<CheckMembers.Wall> wall =
        headwall
            ? Optional.of(
                new CheckMembers.Wall(
                    List.of(new CheckMembers.Station(beside, top, Set.of(), Map.of())),
                    List.of(),
                    CheckMembers.Bearing.ROCK,
                    COURSES,
                    1,
                    false,
                    0))
            : Optional.empty();
    return new CheckBore.Portal(wall, cover, mouth.mouth(), threshold);
  }

  /// The columns between offsets must meet the face and, beside the opening, reach bearing.
  private static void addGaps(
      TunnelMouth mouth,
      TypeSpec.Tunnel tunnel,
      Supports.Walked walk,
      long width,
      long floor,
      long top,
      Set<Position> taken,
      Set<Position> cover,
      Set<Position> beside) {
    TunnelFace.gaps(
            walk,
            mouth.station(),
            mouth.sign(),
            -((width - 1) / 2),
            width / 2,
            mouth.left() - tunnel.portalOut(),
            mouth.right() + tunnel.portalOut())
        .forEach((column, over) -> {
          if (!over
              && !taken.contains(column)
              && !mouth.mouth().contains(new Position(column.x(), floor + 1, column.z()))) {
            beside.add(column);
          }
          long from = over ? floor + tunnel.clearHeight() + 1 : floor;
          for (long y = from; y <= top; y++) {
            var at = new Position(column.x(), y, column.z());
            if (!mouth.mouth().contains(at)) {
              cover.add(at);
            }
          }
        });
  }
}
