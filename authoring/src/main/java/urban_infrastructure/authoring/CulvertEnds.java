package urban_infrastructure.authoring;

import java.util.Set;
import org.assemblyengine.extension.api.space.Position;

/// The two ends of a culvert and the way out of each.
final class CulvertEnds {
  private final StructureLine line;
  private final Set<Position> onward;
  private final int last;

  CulvertEnds(CulvertCourse course) {
    this.line = course.line();
    this.onward = course.onward();
    this.last = line.stations().size() - 1;
  }

  /// The way out of the end at `station`, which is the first or the last.
  Position out(int station) {
    return TunnelPortals.out(line, station, station == 0 ? -1 : 1);
  }

  /// Whether a column lies past an end of the culvert, where its channel or its path goes on.
  boolean past(Position column) {
    if (onward.contains(column)) {
      return true;
    }
    int station = CulvertColumn.nearest(line.stations(), column);
    if (station != 0 && station != last) {
      return false;
    }
    Position end = line.stations().get(station);
    Position out = out(station);
    return (column.x() - end.x()) * out.x() + (column.z() - end.z()) * out.z() > 0;
  }
}
