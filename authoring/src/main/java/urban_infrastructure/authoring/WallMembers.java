package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.check.CheckMembers;

/// What a wall's layout tells the check of the wall it laid: its top at each station, the returns
/// it has to have where the ground behind an end is low, and what its type and itself ask of its
/// cells.
final class WallMembers {
  private WallMembers() {}

  static CheckMembers of(Frame frame, WallLayout layout, SupportLayout supports) {
    TypeSpec.Wall wall = frame.spec.requiredWall();
    long left = 1 - wall.thick();
    var stations = new ArrayList<CheckMembers.Station>();
    long out = wall.coping().isPresent() ? wall.copingOut() : 0;
    for (int station = frame.first; station <= frame.last(); station++) {
      Set<Position> columns = columns(frame, station, left, 0);
      Set<Position> coped = columns(frame, station, left - out, out);
      stations.add(
          new CheckMembers.Station(
              columns,
              frame.world(layout.top(station)),
              coped,
              held(frame, layout, station, coped, columns)));
    }
    var asked =
        new CheckMembers.Wall(
            stations,
            ends(frame, layout),
            CheckMembers.Bearing.valueOf(wall.bearing().name()),
            wall.leastCourses(),
            frame.request.choices().maxStep(),
            wall.coping().isPresent(),
            wall.copingOut());
    return new CheckMembers(
        List.of(), List.of(), supports.members(), CheckMembers.Asked.DEFAULT, Optional.of(asked));
  }

  /// The columns, at height 0, of one station's stretch from one offset to another, but for those
  /// of a structure that the wall meets.
  private static Set<Position> columns(Frame frame, int station, long from, long to) {
    var columns = new LinkedHashSet<Position>();
    for (long across = from; across <= to; across++) {
      for (Position at : frame.walk.stretch(across, station)) {
        if (!frame.joined.theirs(at)) {
          columns.add(new Position(at.x(), 0, at.z()));
        }
      }
    }
    return columns;
  }

  /// The tops of those of a station's columns that the deck of what the wall carries holds at
  /// another height than the station's.
  private static Map<Position, Long> held(
      Frame frame, WallLayout layout, int station, Set<Position> coped, Set<Position> columns) {
    var held = new HashMap<Position, Long>();
    var all = new LinkedHashSet<>(columns);
    all.addAll(coped);
    for (Position column : all) {
      long top = layout.top(column, station);
      if (top != layout.top(station)) {
        held.put(column, frame.world(top));
      }
    }
    return held;
  }

  private static List<CheckMembers.End> ends(Frame frame, WallLayout layout) {
    TypeSpec.Wall wall = frame.spec.requiredWall();
    long reach = layout.returns();
    var ends = new ArrayList<CheckMembers.End>();
    if (reach == 0) {
      return ends;
    }
    long left = 1 - wall.thick();
    long above = WallLayout.above(wall, frame.request.choices());
    for (boolean start : new boolean[] {true, false}) {
      int end = start ? frame.first : frame.last();
      Position cell = frame.walk.cell(left - 1, end);
      if (frame.joined.theirs(cell)) {
        continue;
      }
      var behind = new Position(cell.x(), frame.world(layout.top(end)) - above, cell.z());
      var returns = new LinkedHashSet<Position>();
      int[] stations = layout.returnStations(start);
      for (int station = stations[0]; station <= stations[1]; station++) {
        for (long across = left - reach; across < left; across++) {
          for (Position at : frame.walk.stretch(across, station)) {
            if (!frame.joined.theirs(at)) {
              returns.add(new Position(at.x(), frame.world(layout.top(at, station)), at.z()));
            }
          }
        }
      }
      ends.add(new CheckMembers.End(behind, returns));
    }
    return ends;
  }
}
