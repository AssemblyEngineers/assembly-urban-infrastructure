package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Lock;
import urban_infrastructure.StructureMembers;

/// The two waters of a lock, and which of the path's points is at which. The ends are found from
/// the levels, so a path drawn from the lower water to the upper one solves the same way.
///
/// @param upper the upper water
/// @param lower the lower water
/// @param from the point of the path at the upper water
/// @param to the point at the lower water
record LockEnds(Water upper, Water lower, Position from, Position to) {
  /// The water at one end.
  ///
  /// @param level the y of its highest source
  /// @param bed the y of the block under it
  /// @param body the water_body that the design names for it, empty where the world's water counts
  record Water(long level, long bed, Optional<WaterAt.Body> body) {}

  /// What lies past one end of the path: the named body whose water reaches there, or the water of
  /// the world.
  private record Reach(Position point, Optional<Member> named, Optional<WaterAt.Column> standing) {}

  /// A water_body that the lock names, with the member that names it.
  private record Member(Name name, WaterAt.Body body) {}

  static LockEnds read(
      Problem problem, SnapshotWorld world, Position first, Position last, long width) {
    Optional<Member> upper = named(problem, Lock.UPPER.name());
    Optional<Member> lower = named(problem, Lock.LOWER.name());
    LockShape shape = LockShape.between(first, last, width, 1, 1);
    Reach start = reach(problem, world, shape, first, -1, upper, lower);
    Reach end = reach(problem, world, shape, last, shape.length() + 1, upper, lower);
    List<Member> waters = Stream.concat(upper.stream(), lower.stream()).toList();
    requireOnLand(problem, shape, waters, first, 0, 1, "first");
    requireOnLand(problem, shape, waters, last, shape.length(), -1, "last");
    Water atStart = water(problem, start, "first");
    Water atEnd = water(problem, end, "last");
    if (atStart.level() == atEnd.level()) {
      throw refuse(
          problem,
          first,
          last,
          "The water at both ends of the lock "
              + name(problem)
              + " stands at Y "
              + atStart.level()
              + ". A lock steps from one level to another, so it needs two.");
    }
    boolean forward = atStart.level() > atEnd.level();
    var ends =
        forward
            ? new LockEnds(atStart, atEnd, first, last)
            : new LockEnds(atEnd, atStart, last, first);
    requireNamed(problem, upper, ends.upper(), ends.from(), "upper", "above");
    requireNamed(problem, lower, ends.lower(), ends.to(), "lower", "below");
    return ends;
  }

  private static Optional<Member> named(Problem problem, Name member) {
    return problem.element().has(member)
        ? Optional.of(new Member(member, WaterAt.body(problem, member)))
        : Optional.empty();
  }

  /// A point in a named water would put its gate in the water. The stop says where along the path
  /// the land begins.
  ///
  /// @param u the row of the point
  /// @param inward the step in `u` toward the other point
  private static void requireOnLand(
      Problem problem,
      LockShape shape,
      List<Member> waters,
      Position point,
      long u,
      long inward,
      String which) {
    Optional<Member> over = over(shape, waters, u);
    if (over.isEmpty()) {
      return;
    }
    long row = u;
    while (row >= 0 && row <= shape.length() && over(shape, waters, row).isPresent()) {
      row += inward;
    }
    Position land = shape.column(row, shape.middle(row));
    String move =
        row < 0 || row > shape.length()
            ? "move the path out of it"
            : "move this one to " + told(new Position(land.x(), point.y(), land.z()));
    String reason =
        "The "
            + which
            + " point of the path of "
            + name(problem)
            + ", at "
            + told(point)
            + ", lies in the water of "
            + over.get().body().name().text()
            + ". Each point of a lock's path has to be on land beside its water: "
            + move
            + ".";
    throw refuse(problem, point, point, reason);
  }

  /// The first of some waters that lies over the row `u` of the chamber's width.
  private static Optional<Member> over(LockShape shape, List<Member> waters, long u) {
    long half = shape.width() / 2;
    for (long v = shape.middle(u) - half; v <= shape.middle(u) + half; v++) {
      Position column = shape.column(u, v);
      for (Member water : waters) {
        if (water.body().covers(column)) {
          return Optional.of(water);
        }
      }
    }
    return Optional.empty();
  }

  /// What is past one point, in the columns at `u` that the chamber's width could take on either
  /// side of the path.
  private static Reach reach(
      Problem problem,
      SnapshotWorld world,
      LockShape shape,
      Position point,
      long u,
      Optional<Member> upper,
      Optional<Member> lower) {
    Optional<Member> found = Optional.empty();
    Optional<WaterAt.Column> standing = Optional.empty();
    long middle = u < 0 ? 0 : shape.aside();
    long half = shape.width() / 2;
    for (long v = middle - half; v <= middle + half; v++) {
      Position column = shape.column(u, v);
      for (Optional<Member> member : List.of(upper, lower)) {
        if (member.isPresent() && member.get().body().covers(column)) {
          requireOne(problem, found, member.get(), point);
          found = member;
        }
      }
      Optional<WaterAt.Column> here =
          WaterAt.column(world, column.x(), column.z(), point.y(), problem.bounds());
      if (here.isPresent()) {
        standing = Optional.of(both(standing, here.get()));
      }
    }
    return new Reach(point, found, standing);
  }

  /// The water of two columns at one end: the higher surface over the lower bed.
  private static WaterAt.Column both(Optional<WaterAt.Column> one, WaterAt.Column other) {
    if (one.isEmpty()) {
      return other;
    }
    return new WaterAt.Column(
        Math.max(one.get().level(), other.level()), Math.min(one.get().bed(), other.bed()));
  }

  private static void requireOne(
      Problem problem, Optional<Member> found, Member next, Position point) {
    if (found.isPresent() && !found.get().name().equals(next.name())) {
      throw refuse(
          problem,
          point,
          point,
          "Both water_bodies that the lock "
              + name(problem)
              + " names reach the end at "
              + told(point)
              + ". Keep the upper water at one end and the lower at the other.");
    }
  }

  private static Water water(Problem problem, Reach reach, String which) {
    if (reach.named().isPresent()) {
      WaterAt.Body body = reach.named().get().body();
      return new Water(body.level(), body.bed(), Optional.of(body));
    }
    if (reach.standing().isEmpty()) {
      throw refuse(
          problem,
          reach.point(),
          reach.point(),
          "No water is past the "
              + which
              + " point of the path of "
              + name(problem)
              + ", at "
              + told(reach.point())
              + ". Take the point to the water's edge, or name the water_body there in upper or"
              + " lower.");
    }
    return new Water(
        reach.standing().get().level(), reach.standing().get().bed(), Optional.empty());
  }

  /// A named body has to reach the end that its member says.
  private static void requireNamed(
      Problem problem,
      Optional<Member> named,
      Water at,
      Position point,
      String member,
      String side) {
    if (named.isEmpty()
        || at.body().filter(body -> body.name().equals(named.get().body().name())).isPresent()) {
      return;
    }
    WaterAt.Body body = named.get().body();
    String reason =
        "The "
            + member
            + " water of "
            + name(problem)
            + ", "
            + body.name().text()
            + " at Y "
            + body.level()
            + ", does not reach the gate "
            + side
            + " the lock, at "
            + told(point)
            + ", where the water is at Y "
            + at.level()
            + ". Its water has to lie just past that point, on the side away from the chamber.";
    Element element = problem.element();
    throw new Refusal(reason, new Box(point, point))
        .at(new StopSubject(element.name(), named.get().name()));
  }

  private static Refusal refuse(Problem problem, Position one, Position other, String reason) {
    Box box =
        new Box(
            new Position(
                Math.min(one.x(), other.x()),
                Math.min(one.y(), other.y()),
                Math.min(one.z(), other.z())),
            new Position(
                Math.max(one.x(), other.x()),
                Math.max(one.y(), other.y()),
                Math.max(one.z(), other.z())));
    return new Refusal(reason, box)
        .at(new StopSubject(problem.element().name(), StructureMembers.PATH.name()));
  }

  private static String name(Problem problem) {
    return problem.element().name().text();
  }

  private static String told(Position at) {
    return "[" + at.x() + ", " + at.y() + ", " + at.z() + "]";
  }
}
