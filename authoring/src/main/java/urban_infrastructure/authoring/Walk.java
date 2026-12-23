package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredSlot;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.SlotPoint;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;

/// The cells that the Engine gives each station of a walked sweep on the line of each offset, so
/// that a layout can say which blocks a section, a brace or a slot reaches.
///
/// Which cell of an offset line a station has depends on the corner each cell is of, which the
/// Engine does not give a component. It does give the points of a slot, one for each station at the
/// station's own cell. So each offset is asked for once, by lowering a sweep of one section with a
/// slot at every station that follows it. A station's stretch is the cells of the offset line from
/// its own cell up to the one before the next station's, its own alone when the next station has
/// the same cell, and to the end of the line for the last station. Every cell is at the height of
/// the path.
final class Walk {
  private static final Name PROBE = new Name("probe");

  private final Path path;
  private final Function<List<Form>, Lowering> lower;
  private final Part part;
  private final List<Path.Cell> centre;
  private final Map<Long, Lane> lanes = new TreeMap<>();

  /// The line of one offset: its cells, and the index of each station's cell.
  private record Lane(List<Path.Cell> cells, int[] at) {}

  /// @param corners the corners of the line, all at the height of the sweep's path
  /// @param radii the radius at each corner
  /// @param lower the Engine's lowering, which places the cells of the stations
  /// @param part a part the lowering accepts, for the sweeps that ask it
  Walk(List<Position> corners, List<Long> radii, Function<List<Form>, Lowering> lower, Part part) {
    this.path = new Path(corners, radii, Path.Laying.WALKED);
    this.lower = lower;
    this.part = part;
    this.centre = path.cells(0);
  }

  /// The number of stations of the line.
  int stations() {
    return centre.size();
  }

  /// A station's cell on the line, and the way the line faces there.
  Path.Cell station(int station) {
    return centre.get(station);
  }

  /// A station's cell on the line of an offset.
  Position cell(long across, int station) {
    Lane lane = lane(across);
    return lane.cells().get(lane.at()[station]).at();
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
      cells.add(lane.cells().get(i).at());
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
      lane = read(across);
      lanes.put(across, lane);
    }
    return lane;
  }

  private Lane read(long across) {
    String side = Math.abs(across) + (across < 0 ? " to the left" : " to the right");
    if (!path.fitsAt(across)) {
      throw new Refusal(
          "The structure reaches "
              + side
              + " of its line, where the line cannot be laid past a bend. Give the bend another"
              + " radius or the structure another width.",
          around(path.corners()));
    }
    List<Path.Cell> cells = across == 0 ? centre : path.cells(across);
    List<SlotPoint> points = probe(across, side);
    var at = new int[centre.size()];
    int here = 0;
    for (int station = 0; station < at.length; station++) {
      Position point = points.get(station).at();
      while (!cells.get(here).at().equals(point)) {
        here++;
      }
      at[station] = here;
    }
    return new Lane(cells, at);
  }

  /// The cell of every station on the line of an offset, as the Engine gives them.
  private List<SlotPoint> probe(long across, String side) {
    var section = new Section(across, 0, 0, part, Optional.of(PROBE));
    var key = new Key(new Place.Station(0), List.of(section));
    var slot = new Slot(PROBE, 0, 0, 1, Optional.of(PROBE));
    var anchors = path.corners().stream().<Anchor>map(Anchor.At::new).toList();
    var sweep =
        new Form.Sweep(
            anchors,
            path.radii(),
            Path.Laying.WALKED,
            List.of(),
            List.of(slot),
            List.of(key),
            List.of());
    if (lower.apply(List.of(sweep)) instanceof Lowered lowered) {
      LoweredSlot found = lowered.slots().get(PROBE);
      if (found != null && !found.outside() && found.points().size() == centre.size()) {
        return found.points();
      }
    }
    throw new Refusal(
        "The structure reaches " + side + " of its line, which leaves the site.",
        around(path.corners()));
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
}
