package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.check.CheckMembers;

/// What a wall's layout tells the check of the wall it laid: its top at each station, the returns
/// it has to have where the ground behind an end is low, and what its type and itself ask of its
/// cells.
final class WallMembers {
  private WallMembers() {}

  static CheckMembers of(Frame frame, WallLayout layout, SupportLayout supports) {
    TypeSpec.Wall wall = frame.spec.wall();
    long left = 1 - wall.thick();
    var stations = new ArrayList<CheckMembers.Station>();
    for (int station = frame.first; station <= frame.last(); station++) {
      var columns = new LinkedHashSet<Position>();
      for (long across = left; across <= 0; across++) {
        for (Position at : frame.walk.stretch(across, station)) {
          columns.add(new Position(at.x(), 0, at.z()));
        }
      }
      stations.add(new CheckMembers.Station(columns, frame.world(layout.top(station))));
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

  private static List<CheckMembers.End> ends(Frame frame, WallLayout layout) {
    TypeSpec.Wall wall = frame.spec.wall();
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
      var behind = new Position(cell.x(), frame.world(layout.top(end)) - above, cell.z());
      var returns = new LinkedHashSet<Position>();
      int[] stations = layout.returnStations(start);
      for (int station = stations[0]; station <= stations[1]; station++) {
        for (long across = left - reach; across < left; across++) {
          returns.addAll(frame.blocks(across, station, layout.top(station)));
        }
      }
      ends.add(new CheckMembers.End(behind, returns));
    }
    return ends;
  }
}
