package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.lines.CurvedLine;
import org.assemblyengine.extension.api.space.lines.LineCell;

/// The cells that the Engine gives each station of a walked sweep on the line of each offset, so
/// that a layout can say which blocks a section, a brace or a slot reaches.
///
/// A station's cell on an offset line is the cell nearest the station, the first of the nearest,
/// searched from the cell of the station before it up to the last cell of a corner at or before the
/// station's own. Its stretch runs up to the next station's cell. Every cell is at the height of
/// the path.
final class Walk {
  private final List<Position> corners;
  private final List<Long> radii;
  private final List<LineCell> centre;
  private final Map<Long, Lane> lanes = new TreeMap<>();

  /// The line of one offset: its cells, and the index of each station's cell.
  private record Lane(List<LineCell> cells, int[] at) {}

  /// @param corners the corners of the line, all at the height of the sweep's path
  /// @param radii the radius at each corner
  Walk(List<Position> corners, List<Long> radii) {
    this.corners = List.copyOf(corners);
    this.radii = List.copyOf(radii);
    this.centre = read(0);
  }

  /// The number of stations of the line.
  int stations() {
    return centre.size();
  }

  /// A station's cell on the line, and the way the line faces there.
  Path.Cell station(int station) {
    return centre.get(station).cell();
  }

  /// A station's cell on the line of an offset.
  Position cell(long across, int station) {
    Lane lane = lane(across);
    return lane.cells().get(lane.at()[station]).cell().at();
  }

  /// The cells of a station's stretch on the line of an offset.
  List<Position> stretch(long across, int station) {
    Lane lane = lane(across);
    int from = lane.at()[station];
    int to =
        station == stations() - 1
            ? lane.cells().size()
            : Math.max(from + 1, lane.at()[station + 1]);
    var cells = new ArrayList<Position>(to - from);
    for (int i = from; i < to; i++) {
      cells.add(lane.cells().get(i).cell().at());
    }
    return cells;
  }

  /// The cell a block's offset from a station's cell on a lane, moved toward the station's right,
  /// at the height of the path. The Engine places the end of a brace or a slot this way.
  Position beside(long lane, long across, int station) {
    Position cell = cell(lane, station);
    return switch (station(station).facing()) {
      case EAST -> new Position(cell.x(), cell.y(), cell.z() + across);
      case SOUTH -> new Position(cell.x() - across, cell.y(), cell.z());
      case WEST -> new Position(cell.x(), cell.y(), cell.z() - across);
      case NORTH -> new Position(cell.x() + across, cell.y(), cell.z());
      case UP, DOWN -> throw new IllegalStateException("a line faces a level side");
    };
  }

  private Lane lane(long across) {
    Lane lane = lanes.get(across);
    if (lane == null) {
      List<LineCell> cells = across == 0 ? centre : read(across);
      lane = new Lane(cells, find(cells, across));
      lanes.put(across, lane);
    }
    return lane;
  }

  private List<LineCell> read(long across) {
    var cells = new ArrayList<LineCell>();
    try {
      CurvedLine.cursor(corners, radii, across).forEachRemaining(cells::add);
    } catch (IllegalArgumentException unfit) {
      throw new Refusal(
          "The structure reaches "
              + Math.abs(across)
              + (across < 0 ? " to the left" : " to the right")
              + " of its line, where the line cannot be laid past a bend. Give the bend another"
              + " radius or the structure another width.",
          around(corners));
    }
    return cells;
  }

  private static Box around(List<Position> at) {
    Position min = at.getFirst();
    Position max = at.getFirst();
    for (Position p : at) {
      min = new Position(Math.min(min.x(), p.x()), min.y(), Math.min(min.z(), p.z()));
      max = new Position(Math.max(max.x(), p.x()), max.y(), Math.max(max.z(), p.z()));
    }
    return new Box(min, max);
  }

  private int[] find(List<LineCell> cells, long across) {
    var at = new int[centre.size()];
    int here = 0;
    // Far enough past the nearest cell found that no later cell of the same corners comes back.
    double slack = 2.0 * Math.abs(across) + 8;
    for (int station = 1; station < centre.size(); station++) {
      LineCell target = centre.get(station);
      long nearest = apart(cells.get(here), target);
      double reach = Math.sqrt(nearest) + slack;
      for (int i = here + 1; i < cells.size() && cells.get(i).corner() <= target.corner(); i++) {
        long distance = apart(cells.get(i), target);
        if (distance < nearest) {
          here = i;
          nearest = distance;
          reach = Math.sqrt(nearest) + slack;
        } else if (Math.sqrt(distance) > reach) {
          break;
        }
      }
      at[station] = here;
    }
    return at;
  }

  private static long apart(LineCell cell, LineCell station) {
    long dx = cell.cell().at().x() - station.cell().at().x();
    long dz = cell.cell().at().z() - station.cell().at().z();
    return dx * dx + dz * dz;
  }
}
