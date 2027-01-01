package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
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
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// The cells that the Engine gives each station of a walked sweep on the line of each offset, so
/// that a layout can say which blocks a section, a brace or a slot reaches. Only the structure's
/// own stations are asked for, so that the rest of a host's line may run near the site's edge.
///
/// Which cell of an offset line a station has depends on the corner each cell is of, which the
/// Engine does not give a component. It does give the points of a slot, one for each station at the
/// station's own cell. So each offset is asked for once, by lowering a sweep of one section with a
/// slot at every station that follows it, from the structure's first station to the one after its
/// last. A station's stretch is the cells of the offset line from its own cell up to the one before
/// the next station's, its own alone when the next station has the same cell, and to the end of the
/// line for the last station. Every cell is at the height of the path.
final class Walk implements Supports.Walked {
  private static final Name PROBE = new Name("probe");

  private final Path path;
  private final Function<List<Form>, Lowering> lower;
  private final Part part;
  private final List<Path.Cell> centre;

  /// The structure's first station and the last one asked for, one past its own.
  private final int first;

  private final int end;
  private final Map<Long, Lane> lanes = new TreeMap<>();

  /// The line of one offset: its cells, and the index of each station's cell.
  private record Lane(List<Path.Cell> cells, int[] at) {}

  /// @param corners the corners of the line, all at the height of the sweep's path
  /// @param radii the radius at each corner
  /// @param lower the Engine's lowering, which places the cells of the stations
  /// @param part a part the lowering accepts, for the sweeps that ask it
  /// @param first the structure's first station
  /// @param last the structure's last station
  Walk(
      List<Position> corners,
      List<Long> radii,
      Function<List<Form>, Lowering> lower,
      Part part,
      int first,
      int last) {
    this.path = new Path(corners, radii, Path.Laying.WALKED);
    this.lower = lower;
    this.part = part;
    this.centre = path.cells(0);
    this.first = first;
    this.end = Math.min(last + 1, centre.size() - 1);
  }

  /// The walk of a structure's line, at the height of its first corner.
  static Walk of(StructureLine line, Function<List<Form>, Lowering> lower, TypeRoles roles) {
    return of(line, lower, roles, line.first(), line.last());
  }

  /// The same line, read for other stations than the structure's own.
  static Walk of(
      StructureLine line,
      Function<List<Form>, Lowering> lower,
      TypeRoles roles,
      int first,
      int last) {
    long base = line.corners().getFirst().y();
    List<Position> corners =
        line.corners().stream().map(at -> new Position(at.x(), base, at.z())).toList();
    var stone = new BlockState("minecraft:stone", Map.of());
    var probe = Part.of(roles.body(), PartClasses.tag(PartClasses.DECK), stone);
    return new Walk(corners, line.radii(), lower, probe, first, last);
  }

  /// The cell of each station of the line, and the way the Engine says it faces.
  List<Path.Cell> centre() {
    return centre;
  }

  /// The number of stations of the line.
  int stations() {
    return centre.size();
  }

  /// A station's cell on the line, and the way the line faces there.
  Path.Cell station(int station) {
    return centre.get(station);
  }

  /// A station's cell on the line of an offset. The station is one of the structure's.
  Position cell(long across, int station) {
    Lane lane = lane(across);
    return lane.cells().get(lane.at()[station]).at();
  }

  /// Whether the line can be laid past its bends at an offset.
  boolean fitsAt(long across) {
    return path.fitsAt(across);
  }

  @Override
  public Side facing(int station) {
    return station(station).facing();
  }

  /// The cells of a station's stretch on the line of an offset.
  @Override
  public List<Position> stretch(long across, int station) {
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

  /// Up to `count` cells of the line of an offset past one end of a stretch, the nearest first.
  ///
  /// @param station the last station of the stretch, or its first
  /// @param after whether the cells are those after the last station
  List<Position> past(long across, int station, boolean after, int count) {
    Lane lane = lane(across);
    int here = lane.at()[station];
    int next = after ? here + stretch(across, station).size() : here - 1;
    var cells = new ArrayList<Position>(count);
    while (cells.size() < count && next >= 0 && next < lane.cells().size()) {
      cells.add(lane.cells().get(next).at());
      next += after ? 1 : -1;
    }
    return cells;
  }

  /// The cell a block's offset from a station's cell on a lane, moved toward the station's right,
  /// at the height of the path. The Engine places the end of a brace or a slot this way.
  Position beside(long lane, long across, int station) {
    Position cell = cell(lane, station);
    Position ahead = step(station(station).facing());
    return new Position(cell.x() - across * ahead.z(), cell.y(), cell.z() + across * ahead.x());
  }

  /// One block the way a station faces. Its right is one block along `(-z, x)` of it.
  static Position step(Side facing) {
    return switch (facing) {
      case EAST -> new Position(1, 0, 0);
      case SOUTH -> new Position(0, 0, 1);
      case WEST -> new Position(-1, 0, 0);
      case NORTH -> new Position(0, 0, -1);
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
    if (!path.fitsAt(across)) {
      throw unlayable(across, path.corners());
    }
    List<Path.Cell> cells = across == 0 ? centre : path.cells(across);
    List<SlotPoint> points = probe(across);
    var at = new int[centre.size()];
    int here = entry(cells, points.getFirst().at());
    for (int station = first; station <= end; station++) {
      Position point = points.get(station - first).at();
      while (!cells.get(here).at().equals(point)) {
        here++;
      }
      at[station] = here;
    }
    return new Lane(cells, at);
  }

  /// The index of the first station's cell. A line that crosses itself passes a block twice, and
  /// the pass nearest the station's share of the line is taken.
  private int entry(List<Path.Cell> cells, Position point) {
    long expected = (long) first * cells.size() / centre.size();
    int found = -1;
    for (int i = 0; i < cells.size(); i++) {
      boolean nearer = found < 0 || Math.abs(i - expected) < Math.abs(found - expected);
      if (nearer && cells.get(i).at().equals(point)) {
        found = i;
      }
    }
    return found;
  }

  /// The cell of each station asked for on the line of an offset, as the Engine gives them.
  private List<SlotPoint> probe(long across) {
    var section = new Section(across, 0, 0, part, Optional.of(PROBE));
    var keys = new ArrayList<Key>();
    if (first > 0) {
      keys.add(new Key(new Place.Station(0), List.of()));
    }
    keys.add(new Key(new Place.Station(first), List.of(section)));
    if (end < centre.size() - 1) {
      keys.add(new Key(new Place.Station(end + 1), List.of()));
    }
    var slot = new Slot(PROBE, 0, 0, 1, Optional.of(PROBE));
    var anchors = path.corners().stream().<Anchor>map(Anchor.At::new).toList();
    var sweep =
        new Form.Sweep(
            anchors, path.radii(), Path.Laying.WALKED, List.of(), List.of(slot), keys, List.of());
    if (lower.apply(List.of(sweep)) instanceof Lowered lowered) {
      LoweredSlot found = lowered.slots().get(PROBE);
      if (found != null && !found.outside() && found.points().size() == end - first + 1) {
        return found.points();
      }
    }
    throw new Refusal(
        "The structure reaches " + side(across) + " of its line, which leaves the assembly.",
        around(path.corners()));
  }

  /// The stop for an offset at which the Engine cannot lay the line past one of its bends.
  static Refusal unlayable(long across, List<Position> corners) {
    return new Refusal(
        "The structure reaches "
            + side(across)
            + " of its line, where the line cannot be laid past a bend. Give the bend another"
            + " radius or the structure another width.",
        around(corners));
  }

  private static String side(long across) {
    return Math.abs(across) + (across < 0 ? " to the left" : " to the right");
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
