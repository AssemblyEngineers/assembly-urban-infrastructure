package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Line;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;

/// Where a culvert's barrel is laid: along its own path, or, where the culvert names a channel,
/// along that channel's line between the places nearest the two ends of the path. The barrel's
/// columns are then columns of the channel, on a slant and round a bend too, and the path says only
/// where the culvert begins and ends.
///
/// @param line the line that places the barrel, with the stations of the culvert only
/// @param first the station of the whole line that is the culvert's first
/// @param channel the width of the channel, 0 where the path places the barrel
/// @param reversed whether the path runs against the channel's points
/// @param onward the columns of the channel before the culvert's first station and past its last
record CulvertCourse(
    StructureLine line, int first, long channel, boolean reversed, Set<Position> onward) {

  static CulvertCourse alongPath(StructureLine path) {
    return new CulvertCourse(path, 0, 0, false, Set.of());
  }

  /// @throws earthworks.authoring.Refusal where the path does not run along the channel
  static CulvertCourse alongChannel(
      Problem problem, StructureLine path, CulvertDesign.Channel channel) {
    var course = new InChannel(problem, path, channel, walk(channel.line()), sides(channel));
    course.requireWater();
    int start = course.station(path.stations().getFirst());
    int end = course.station(path.stations().getLast());
    course.requireAlong(start, end);
    int from = Math.min(start, end);
    int to = Math.max(start, end);
    var stretch =
        new StructureLine(
            channel.points(),
            channel.radii(),
            channel.line(),
            course.walk().subList(from, to + 1),
            0,
            to - from,
            path.source());
    var onward = new HashSet<Position>();
    for (Position column : course.sides().keySet()) {
      int station = course.station(column);
      if (station < from || station > to) {
        onward.add(column);
      }
    }
    return new CulvertCourse(stretch, from, channel.width(), end < start, onward);
  }

  /// The columns of a barrel of `width`. Along a channel they are those of the channel's own band.
  /// Where a path runs against the channel's points, a barrel wider than the channel has its extra
  /// column on the path's right.
  ///
  /// @throws IllegalArgumentException where a bend is too sharp for the width
  Map<Position, CulvertColumn> band(long width) {
    if (channel == 0) {
      return CulvertColumn.band(line, width);
    }
    List<Path.BandCell> cells =
        reversed && width > channel
            ? line.line().path().band(-(width / 2), (width - 1) / 2)
            : line.line().cells(width);
    List<Position> walk = walk(line.line());
    var columns = new LinkedHashMap<Position, CulvertColumn>();
    for (Path.BandCell cell : cells) {
      var at = new Position(cell.at().x(), 0, cell.at().z());
      int station = CulvertColumn.nearest(walk, at) - first;
      if (station >= 0 && station < line.stations().size()) {
        columns.putIfAbsent(at, new CulvertColumn(at, station, cell.across()));
      }
    }
    return columns;
  }

  private static List<Position> walk(Line line) {
    return line.stations().stream().map(Path.Cell::at).toList();
  }

  /// The columns of the channel, each with how far across its line it is.
  private static Map<Position, Long> sides(CulvertDesign.Channel channel) {
    var sides = new HashMap<Position, Long>();
    for (Path.BandCell cell : channel.line().cells(channel.width())) {
      sides.putIfAbsent(new Position(cell.at().x(), 0, cell.at().z()), cell.across());
    }
    return sides;
  }

  /// A path as it lies in the channel that it names.
  private record InChannel(
      Problem problem,
      StructureLine path,
      CulvertDesign.Channel body,
      List<Position> walk,
      Map<Position, Long> sides) {

    int station(Position at) {
      return CulvertColumn.nearest(walk, at);
    }

    /// The ends of the path and every block between them lie in the channel's water.
    void requireWater() {
      List<Position> stations = path.stations();
      for (Position end : List.of(stations.getFirst(), stations.getLast())) {
        if (!body.water().covers(end)) {
          throw refuse(
              "The path of "
                  + name()
                  + " ends at X "
                  + end.x()
                  + ", Z "
                  + end.z()
                  + ", where "
                  + channelName()
                  + " has no water. Put both ends of the path in the channel.");
        }
      }
      for (Position at : stations) {
        if (!body.water().covers(at)) {
          throw refuse(
              "The path of "
                  + name()
                  + " leaves "
                  + channelName()
                  + " at X "
                  + at.x()
                  + ", Z "
                  + at.z()
                  + ". A culvert that names a channel follows it, so keep the path in its water.");
        }
      }
    }

    /// The path goes further along the channel than across it, and its corners lie between its
    /// ends.
    void requireAlong(int start, int end) {
      List<Position> stations = path.stations();
      long across = side(stations.getLast()) - side(stations.getFirst());
      if (Math.abs(end - start) <= Math.abs(across)) {
        throw refuse(
            "The path of "
                + name()
                + " runs across "
                + channelName()
                + " and not along it. Put its two ends along the channel, further apart than they"
                + " lie across it.");
      }
      for (Position corner : path.corners()) {
        int station = station(new Position(corner.x(), 0, corner.z()));
        if (station < Math.min(start, end) - 1 || station > Math.max(start, end) + 1) {
          throw refuse(
              "The path of "
                  + name()
                  + " turns back along "
                  + channelName()
                  + " at X "
                  + corner.x()
                  + ", Z "
                  + corner.z()
                  + ". The points between its ends lie between them along the channel.");
        }
      }
    }

    /// Of a station of the path, which [#requireWater] found in the channel's water. The sides are
    /// those of the band that the water covers.
    private long side(Position at) {
      return requireNonNull(sides.get(new Position(at.x(), 0, at.z())));
    }

    private String name() {
      return problem.element().name().text();
    }

    private String channelName() {
      return body.water().name().text();
    }

    private earthworks.authoring.Refusal refuse(String reason) {
      return CulvertDesign.refuse(problem, StructureMembers.PATH.name(), reason);
    }
  }
}
