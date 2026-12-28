package urban_infrastructure.authoring;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;

/// The approaches are the bands that still touch the carried deck as the road leaves each end. A
/// turn can keep touching it all the way back under the bridge, so each approach ends after at most
/// one deck width of stations.
final class BridgeApproach {
  private BridgeApproach() {}

  /// The deck outside the stretch and its two approaches, including both heights at a crossing.
  static List<Position> returns(TypeRequest request, CarriedDeck.Cells deck, long width) {
    StructureLine line = request.line();
    if (line.first() == 0 && line.last() == line.stations().size() - 1
        || straightInPlan(line.corners())) {
      return List.of();
    }
    var whole =
        new StructureLine(
            line.corners(),
            line.radii(),
            line.line(),
            line.stations(),
            0,
            line.stations().size() - 1,
            line.source());
    var walk = Walk.of(whole, request.lower(), request.roles());
    var columns = new HashSet<Position>();
    for (int station = line.first(); station <= line.last(); station++) {
      for (long across = -width / 2; across <= width / 2; across++) {
        walk.stretch(across, station).forEach(at -> columns.add(SupportJudge.column(at)));
      }
    }

    int first = endOfApproach(walk, columns, line.first(), -1, width);
    int last = endOfApproach(walk, columns, line.last(), 1, width);
    var laid = LaidLine.of(line.corners(), line.radii()).at(line.stations());
    return HostLine.roadwayOutside(laid, width, first, last).stream()
        .filter(at -> !deck.stretch().contains(at))
        .toList();
  }

  /// A straight road cannot return. Its slant can put a curb past an end in the same column as the
  /// abutment. An intermediate waypoint or a change of grade leaves this true. The host's line has
  /// already refused a leg that folds straight back.
  private static boolean straightInPlan(List<Position> corners) {
    for (int i = 1; i < corners.size() - 1; i++) {
      if (LaidLine.turns(corners, i)) {
        return false;
      }
    }
    return true;
  }

  /// The last station still on the approach, or the end of the bridge if there is none.
  private static int endOfApproach(
      Walk walk, Set<Position> columns, int end, int step, long width) {
    int station = end;
    for (long walked = 0; walked < width; walked++) {
      int next = station + step;
      if (next < 0 || next >= walk.stations() || !touches(walk, columns, next, width)) {
        break;
      }
      station += step;
    }
    return station;
  }

  /// One column of the station's band is enough for the whole station to be on the approach.
  private static boolean touches(Walk walk, Set<Position> columns, int station, long width) {
    for (long across = -width / 2; across <= width / 2; across++) {
      if (walk.stretch(across, station).stream().anyMatch(at -> touches(columns, at))) {
        return true;
      }
    }
    return false;
  }

  /// Columns touch when they share a side or stand one over the other.
  private static boolean touches(Set<Position> columns, Position at) {
    long x = at.x();
    long z = at.z();
    return columns.contains(new Position(x, 0, z))
        || columns.contains(new Position(x - 1, 0, z))
        || columns.contains(new Position(x + 1, 0, z))
        || columns.contains(new Position(x, 0, z - 1))
        || columns.contains(new Position(x, 0, z + 1));
  }
}
