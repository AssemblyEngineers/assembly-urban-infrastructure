package urban_infrastructure.authoring;

import earthworks.authoring.CornerRadii;
import earthworks.authoring.Line;
import earthworks.authoring.Refusal;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.BiPredicate;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;

/// The water beside a structure that stands between or across waters: what an Earthworks
/// `water_body` of the design says of itself, or what a column of the world holds.
///
/// A body is read from its members, so it counts before it is built. Its footprint is that of
/// Earthworks: a lake's outline with its boundary, or a channel's [Line] at its width. A structure
/// that reads one declares a `Read.OfDigest` of the member that names it.
final class WaterAt {
  private static final Name LEVEL = new Name("level");
  private static final Name DEPTH = new Name("depth");
  private static final Name SHAPE = new Name("shape");
  private static final Name POINTS = new Name("points");
  private static final Name WIDTH = new Name("width");

  private WaterAt() {}

  /// A `water_body`.
  ///
  /// @param name the element's name
  /// @param level the y of its highest water
  /// @param bed the y of the highest block of its bed
  /// @param covers whether its water lies over a column
  record Body(Name name, long level, long bed, BiPredicate<Long, Long> covers) {
    boolean covers(Position column) {
      return covers.test(column.x(), column.z());
    }
  }

  /// Water in one column of the world.
  ///
  /// @param level the y of its highest source
  /// @param bed the y of the block under its lowest water
  record Column(long level, long bed) {}

  /// The body that a member of the solve's target names.
  ///
  /// @throws Refusal where the element it names is no `water_body`, or one whose level, depth or
  ///   footprint cannot be read
  static Body body(Problem problem, Name member) {
    Element structure = problem.element();
    Name name = structure.element(member);
    var subject = new StopSubject(structure.name(), member);
    Element body = problem.named(name);
    long level;
    long depth;
    // Every water_body has these, so an element that does not answer for them is of another kind.
    try {
      level = body.integer(LEVEL);
      depth = body.integer(DEPTH);
      body.choice(SHAPE);
      body.positions(POINTS);
    } catch (IllegalArgumentException | IllegalStateException other) {
      throw new Refusal(
              "The element "
                  + name.text()
                  + ", named in "
                  + member.text()
                  + ", is not a water_body.",
              problem.bounds())
          .at(subject);
    }
    if (depth < 1) {
      throw new Refusal(
              "The depth of "
                  + name.text()
                  + " is "
                  + depth
                  + ", and a water body is 1 deep at"
                  + " least.",
              problem.bounds())
          .at(subject);
    }
    return new Body(name, level, level - depth, covers(problem, body, subject));
  }

  private static BiPredicate<Long, Long> covers(
      Problem problem, Element body, StopSubject subject) {
    List<Position> points = body.positions(POINTS);
    OptionalLong width = OptionalLong.empty();
    List<Long> radii = List.of();
    if (body.choice(SHAPE) == 1) {
      if (!body.has(WIDTH) || points.size() < 2) {
        throw unreadable(problem, body, subject);
      }
      radii = CornerRadii.read(body, points.size(), "Water body points", problem.bounds());
      width = OptionalLong.of(body.integer(WIDTH));
    }
    return footprint(points, width, radii).orElseThrow(() -> unreadable(problem, body, subject));
  }

  /// The columns of a body: those of its line at its width where it is a channel, and of its
  /// outline where it has no width, as a lake. Empty where the points give none.
  ///
  /// @param radii the radius of each point of a channel
  static Optional<BiPredicate<Long, Long>> footprint(
      List<Position> points, OptionalLong width, List<Long> radii) {
    if (width.isPresent()) {
      var columns = new HashSet<Position>();
      try {
        for (Path.BandCell cell : new Line(points, radii).cells(width.getAsLong())) {
          columns.add(new Position(cell.at().x(), 0, cell.at().z()));
        }
      } catch (IllegalArgumentException unlaid) {
        return Optional.empty();
      }
      return Optional.of((x, z) -> columns.contains(new Position(x, 0, z)));
    }
    if (points.size() < 3) {
      return Optional.empty();
    }
    return Optional.of((x, z) -> inside(points, x, z));
  }

  private static Refusal unreadable(Problem problem, Element body, StopSubject subject) {
    return new Refusal(
            "The points of "
                + body.name().text()
                + " give no footprint. Solve the earthwork that digs it to see why.",
            problem.bounds())
        .at(subject);
  }

  /// Whether a column is inside a lake's outline or on it, as Earthworks has it.
  private static boolean inside(List<Position> points, long x, long z) {
    boolean inside = false;
    Position start = points.getLast();
    for (Position end : points) {
      long side = (end.x() - start.x()) * (z - start.z()) - (end.z() - start.z()) * (x - start.x());
      if (side == 0 && between(start.x(), x, end.x()) && between(start.z(), z, end.z())) {
        return true;
      }
      if ((start.z() > z) != (end.z() > z) && (side > 0) == (end.z() > start.z())) {
        inside = !inside;
      }
      start = end;
    }
    return inside;
  }

  private static boolean between(long start, long coordinate, long end) {
    return Math.min(start, end) <= coordinate && coordinate <= Math.max(start, end);
  }

  /// The water of a column of the world between the lowest and highest y of a box: the run of water
  /// nearest to `near`, among those that have a source. Empty where there is none.
  static Optional<Column> column(SnapshotWorld world, long x, long z, long near, Box within) {
    Optional<Column> nearest = Optional.empty();
    long distance = Long.MAX_VALUE;
    long y = within.min().y();
    while (y <= within.max().y()) {
      if (!water(world, x, y, z)) {
        y++;
        continue;
      }
      long low = y;
      long source = Long.MIN_VALUE;
      while (y <= within.max().y() && water(world, x, y, z)) {
        if (source(world, x, y, z)) {
          source = y;
        }
        y++;
      }
      long away = near < low ? low - near : Math.max(0, near - (y - 1));
      if (source != Long.MIN_VALUE && away < distance) {
        distance = away;
        nearest = Optional.of(new Column(source, low - 1));
      }
    }
    return nearest;
  }

  private static boolean water(SnapshotWorld world, long x, long y, long z) {
    return state(world, x, y, z)
        .filter(state -> SupportBlocks.WATER.contains(state.block()))
        .isPresent();
  }

  private static boolean source(SnapshotWorld world, long x, long y, long z) {
    return state(world, x, y, z)
        .filter(state -> state.property("level", "0").equals("0"))
        .isPresent();
  }

  private static Optional<BlockState> state(SnapshotWorld world, long x, long y, long z) {
    return StructureBlocks.block(world, new Position(x, y, z));
  }
}
