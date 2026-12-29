package urban_infrastructure.authoring.copy;

import java.util.List;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// The line of a structure and the way from a block of the world to its station and offset. The
/// lanes beside the line are those the Engine lays, so a slanted line counts them as the new
/// structure will.
final class Course {
  /// The farthest from the line that a lane is laid. A block beyond it is placed by its distance.
  private static final int MOST_ACROSS = 64;

  private final Position from;
  private final boolean eastward;
  private final double alongX;
  private final double alongZ;
  private final List<Path.Cell> centre;
  private final double[] places;
  private final TreeMap<Position, int[]> columns = Scene.byPosition();

  private Course(Straight straight) {
    this.from = straight.from();
    this.eastward = straight.eastward();
    double dx = straight.to().x() - from.x();
    double dz = straight.to().z() - from.z();
    double length = Math.sqrt(dx * dx + dz * dz);
    this.alongX = length == 0 ? 1 : dx / length;
    this.alongZ = length == 0 ? 0 : dz / length;
    var path = new Path(List.of(from, straight.to()), List.of(0L, 0L), Path.Laying.WALKED);
    this.centre = path.cells(0);
    this.places = new double[centre.size()];
    for (int station = 0; station < places.length; station++) {
      places[station] = along(centre.get(station).at());
    }
    // The nearer lanes come first, so that a block that two lanes reach takes the nearer one.
    for (int across = 0; across <= MOST_ACROSS; across++) {
      lay(path, across);
      lay(path, -across);
    }
  }

  static Course of(Straight straight) {
    return new Course(straight);
  }

  private void lay(Path path, int across) {
    for (Path.Cell cell : path.cells(across)) {
      Position column = new Position(cell.at().x(), 0, cell.at().z());
      columns.computeIfAbsent(column, key -> new int[] {nearest(along(cell.at())), across});
    }
  }

  private double along(Position at) {
    return (at.x() - from.x()) * alongX + (at.z() - from.z()) * alongZ;
  }

  private int nearest(double place) {
    int low = 0;
    int high = places.length - 1;
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (places[middle] < place) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return low > 0 && place - places[low - 1] <= places[low] - place ? low - 1 : low;
  }

  /// The number of the last station.
  int length() {
    return centre.size() - 1;
  }

  /// Whether the stations count toward the east, and not toward the south.
  boolean eastward() {
    return eastward;
  }

  /// The block of the line at a station, at height 0.
  Position centre(int station) {
    return centre.get(station).at();
  }

  /// The station of a block and how far to the right of the line it lies, or null when it lies
  /// beyond either end of the line.
  int @Nullable [] locate(Position at) {
    double place = along(at);
    if (place < -0.75 || place > places[places.length - 1] + 0.75) {
      return null;
    }
    int[] found = columns.get(new Position(at.x(), 0, at.z()));
    if (found != null) {
      return found;
    }
    double across = (at.z() - from.z()) * alongX - (at.x() - from.x()) * alongZ;
    return new int[] {nearest(place), (int) Math.round(across)};
  }
}
