package urban_infrastructure.authoring;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;

/// One column of a band along a culvert's path.
///
/// @param at the column, at y 0
/// @param station the station nearest to it, the first of two as near
/// @param across how far it is from the path, negative on one side and positive on the other
record CulvertColumn(Position at, int station, long across) {
  /// The columns of a band of `width` along a line, in the order of the band.
  static Map<Position, CulvertColumn> band(StructureLine line, long width) {
    var columns = new LinkedHashMap<Position, CulvertColumn>();
    for (Path.BandCell cell : line.line().cells(Math.toIntExact(width))) {
      var at = new Position(cell.at().x(), 0, cell.at().z());
      columns.putIfAbsent(at, new CulvertColumn(at, nearest(line.stations(), at), cell.across()));
    }
    return columns;
  }

  static int nearest(List<Position> stations, Position column) {
    int nearest = 0;
    long distance = Long.MAX_VALUE;
    for (int i = 0; i < stations.size(); i++) {
      long x = stations.get(i).x() - column.x();
      long z = stations.get(i).z() - column.z();
      long away = x * x + z * z;
      if (away < distance) {
        distance = away;
        nearest = i;
      }
    }
    return nearest;
  }

  Position at(long y) {
    return new Position(at.x(), y, at.z());
  }
}
