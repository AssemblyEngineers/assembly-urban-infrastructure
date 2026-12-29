package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Weir;

/// The two waters of a weir between them, and which of the path's points is at which. The ends are
/// found from the levels, so a path drawn from the lower water to the upper one solves the same
/// way.
///
/// @param upper the upper water
/// @param lower the lower water
/// @param from the point of the path at the upper water, where the crest starts
/// @param to the point at the lower water
record WeirEnds(Water upper, Water lower, Position from, Position to) {
  /// One of the two waters.
  ///
  /// @param level the y of its highest source
  /// @param bed the y of the block under it
  /// @param body the water_body that the design names for it, empty where the world's water counts
  record Water(long level, long bed, Optional<WaterAt.Body> body) {
    /// Whether this water is at a cell, or its body is going to put it there.
    boolean holds(SnapshotWorld world, Position at) {
      if (at.y() > level) {
        return false;
      }
      if (body.isPresent()) {
        return at.y() > bed && body.get().covers(at);
      }
      return StructureBlocks.block(world, at)
          .filter(state -> state.block().equals("minecraft:water"))
          .isPresent();
    }
  }

  private record Reach(Position point, Optional<Named> named, Optional<WaterAt.Column> standing) {}

  /// A water_body that the weir names, with the member that names it.
  private record Named(Name member, WaterAt.Body body) {}

  static WeirEnds read(
      Problem problem, SnapshotWorld world, Position first, Position last, long width) {
    Optional<Named> upper = named(problem, Weir.UPPER.name());
    Optional<Named> lower = named(problem, Weir.LOWER.name());
    LockShape shape = LockShape.between(first, last, width, 1, 1);
    Reach start = reach(problem, world, shape, first, new long[] {-1, 0}, upper, lower);
    long end = shape.length();
    Reach far = reach(problem, world, shape, last, new long[] {end, end + 1}, upper, lower);
    Water atStart = water(problem, start, "first");
    Water atEnd = water(problem, far, "last");
    if (atStart.level() == atEnd.level()) {
      throw refuse(
          problem,
          first,
          last,
          "The water at both ends of the weir "
              + name(problem)
              + " stands at Y "
              + atStart.level()
              + ". A weir lets water fall from one level to another, so it needs two.");
    }
    boolean forward = atStart.level() > atEnd.level();
    var ends =
        forward
            ? new WeirEnds(atStart, atEnd, first, last)
            : new WeirEnds(atEnd, atStart, last, first);
    requireNamed(problem, upper, ends.upper(), ends.from(), "upper");
    requireNamed(problem, lower, ends.lower(), ends.to(), "lower");
    return ends;
  }

  private static Optional<Named> named(Problem problem, Name member) {
    return problem.element().has(member)
        ? Optional.of(new Named(member, WaterAt.body(problem, member)))
        : Optional.empty();
  }

  /// What is at one point and one block past it, in the columns that the crest's width could take.
  private static Reach reach(
      Problem problem,
      SnapshotWorld world,
      LockShape shape,
      Position point,
      long[] rows,
      Optional<Named> upper,
      Optional<Named> lower) {
    Optional<Named> found = Optional.empty();
    Optional<WaterAt.Column> standing = Optional.empty();
    long half = shape.width() / 2;
    for (long u : rows) {
      long middle = u <= 0 ? 0 : shape.aside();
      for (long v = middle - half; v <= middle + half; v++) {
        Position column = shape.column(u, v);
        for (Optional<Named> each : List.of(upper, lower)) {
          if (each.isPresent() && each.get().body().covers(column)) {
            requireOne(problem, found, each.get(), point);
            found = each;
          }
        }
        Optional<WaterAt.Column> here =
            WaterAt.column(world, column.x(), column.z(), point.y(), problem.bounds());
        if (here.isPresent()) {
          standing = Optional.of(both(standing, here.get()));
        }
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
      Problem problem, Optional<Named> found, Named next, Position point) {
    if (found.isPresent() && !found.get().member().equals(next.member())) {
      throw refuse(
          problem,
          point,
          point,
          "Both water_bodies that the weir "
              + name(problem)
              + " names reach the end at "
              + StructureBlocks.told(point)
              + ". Keep the upper water at one end and the lower at the other.");
    }
  }

  private static Water water(Problem problem, Reach reach, String which) {
    if (reach.named().isPresent()) {
      WaterAt.Body body = reach.named().orElseThrow().body();
      return new Water(body.level(), body.bed(), Optional.of(body));
    }
    if (reach.standing().isEmpty()) {
      throw refuse(
          problem,
          reach.point(),
          reach.point(),
          "No water is at the "
              + which
              + " point of the path of "
              + name(problem)
              + ", at "
              + StructureBlocks.told(reach.point())
              + (namesAny(problem)
                  ? ". Take the point to the water's edge. A water_body that upper or lower names"
                      + " counts only where it reaches the point or one block past it."
                  : ". Take the point to the water's edge, or name the water_body there in upper or"
                      + " lower."));
    }
    return new Water(
        reach.standing().orElseThrow().level(),
        reach.standing().orElseThrow().bed(),
        Optional.empty());
  }

  /// A named body has to be at the end that its member says.
  private static void requireNamed(
      Problem problem, Optional<Named> named, Water at, Position point, String member) {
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
            + ", does not reach the point of the path at "
            + StructureBlocks.told(point)
            + ", where the water is at Y "
            + at.level()
            + ". Its water has to lie at that point or one block past it.";
    throw new Refusal(reason, new Box(point, point))
        .at(new StopSubject(problem.element().name(), named.get().member()));
  }

  /// The two waters of a weir in a dam, which holds its upper water to `level`. A named body says
  /// which side it is on. Else the point with water at the dam's level is the upper one, and one
  /// with water under it the lower one.
  static WeirEnds atDam(
      Problem problem,
      SnapshotWorld world,
      Spillway spillway,
      Position one,
      Position two,
      long level) {
    Optional<Named> upper = named(problem, Weir.UPPER.name());
    Optional<Named> lower = named(problem, Weir.LOWER.name());
    long along = Long.signum(spillway.to() - spillway.from());
    Reach first = beside(problem, world, spillway, one, -along, upper, lower);
    Reach second = beside(problem, world, spillway, two, along, upper, lower);
    boolean forward = firstIsUpper(problem, first, second, level);
    Reach above = forward ? first : second;
    Reach below = forward ? second : first;
    return new WeirEnds(
        aboveDam(problem, above, upper, level),
        belowDam(problem, below, level),
        above.point(),
        below.point());
  }

  /// What is at a point of a spillway's path and one block further from the dam.
  private static Reach beside(
      Problem problem,
      SnapshotWorld world,
      Spillway spillway,
      Position point,
      long outward,
      Optional<Named> upper,
      Optional<Named> lower) {
    Optional<Named> found = Optional.empty();
    Optional<WaterAt.Column> standing = Optional.empty();
    long at = spillway.alongX() ? point.x() : point.z();
    for (long along : new long[] {at, at + outward}) {
      for (long across = spillway.first(); across <= spillway.last(); across++) {
        Position column = spillway.column(along, across);
        for (Optional<Named> each : List.of(upper, lower)) {
          if (each.isPresent() && each.get().body().covers(column)) {
            requireOne(problem, found, each.get(), point);
            found = each;
          }
        }
        Optional<WaterAt.Column> here =
            WaterAt.column(world, column.x(), column.z(), point.y(), problem.bounds());
        if (here.isPresent()) {
          standing = Optional.of(both(standing, here.get()));
        }
      }
    }
    return new Reach(point, found, standing);
  }

  private static boolean firstIsUpper(Problem problem, Reach first, Reach second, long level) {
    requireTold(problem, first, second, level);
    requireTold(problem, second, first, level);
    Optional<Boolean> byFirst = upper(first, level);
    Optional<Boolean> bySecond = upper(second, level).map(above -> !above);
    if (byFirst.isPresent()) {
      return byFirst.get();
    }
    return bySecond.orElseThrow(() ->
        refuse(
            problem,
            first.point(),
            second.point(),
            "No water is at either point of the path of "
                + name(problem)
                + ", so it cannot tell which side of the dam is the upper one. Name the"
                + " water_body in upper or lower."));
  }

  /// One water alone, under the dam's level and not named, may be the pool or a lake that stands
  /// low, so it can't tell which side of the dam is the upper one.
  private static void requireTold(Problem problem, Reach wet, Reach other, long level) {
    if (namesAny(problem)
        || other.standing().isPresent()
        || wet.standing().filter(water -> water.level() < level).isEmpty()) {
      return;
    }
    throw refuse(
        problem,
        wet.point(),
        other.point(),
        "The only water at the path of "
            + name(problem)
            + " is at "
            + StructureBlocks.told(wet.point())
            + " and stands at Y "
            + wet.standing().orElseThrow().level()
            + ", under the dam's water at Y "
            + level
            + ", so it may be the pool or a lake that stands low. Let the upper water stand at Y "
            + level
            + " too, or name the water_body there in upper or lower.");
  }

  private static boolean namesAny(Problem problem) {
    return problem.element().has(Weir.UPPER.name()) || problem.element().has(Weir.LOWER.name());
  }

  /// Whether the water at one end says that it is the upper one.
  private static Optional<Boolean> upper(Reach reach, long level) {
    if (reach.named().isPresent()) {
      return Optional.of(reach.named().orElseThrow().member().equals(Weir.UPPER.name()));
    }
    return reach.standing().map(water -> water.level() >= level);
  }

  private static Water aboveDam(Problem problem, Reach reach, Optional<Named> upper, long level) {
    if (upper.isPresent()) {
      WaterAt.Body body = upper.get().body();
      if (reach.named().filter(found -> found.member().equals(Weir.UPPER.name())).isEmpty()
          || body.level() != level) {
        String reason =
            "The upper water of "
                + name(problem)
                + ", "
                + body.name().text()
                + " at Y "
                + body.level()
                + ", has to lie at the point "
                + StructureBlocks.told(reach.point())
                + " and stand at Y "
                + level
                + ", the highest water that the dam holds. Write that level, or the dam's"
                + " water_level.";
        throw new Refusal(reason, new Box(reach.point(), reach.point()))
            .at(new StopSubject(problem.element().name(), Weir.UPPER.name()));
      }
      return new Water(level, body.bed(), Optional.of(body));
    }
    long bed = reach.standing().map(WaterAt.Column::bed).orElse(level - 1);
    return new Water(level, bed, Optional.empty());
  }

  private static Water belowDam(Problem problem, Reach reach, long level) {
    boolean named =
        reach.named().filter(found -> found.member().equals(Weir.LOWER.name())).isPresent();
    if (!named && (problem.element().has(Weir.LOWER.name()) || reach.standing().isEmpty())) {
      throw refuse(
          problem,
          reach.point(),
          reach.point(),
          "No water is at "
              + StructureBlocks.told(reach.point())
              + " below the dam, and the water that "
              + name(problem)
              + " lets over needs a pool there. Draw a water_body up to the dam's face and name it"
              + " in lower.");
    }
    Water water =
        named
            ? new Water(
                reach.named().orElseThrow().body().level(),
                reach.named().orElseThrow().body().bed(),
                Optional.of(reach.named().orElseThrow().body()))
            : new Water(
                reach.standing().orElseThrow().level(),
                reach.standing().orElseThrow().bed(),
                Optional.empty());
    if (water.level() >= level) {
      throw refuse(
          problem,
          reach.point(),
          reach.point(),
          "The lower water of "
              + name(problem)
              + " stands at Y "
              + water.level()
              + ", not under the dam's water at Y "
              + level
              + ", so nothing would fall.");
    }
    return water;
  }

  private static Refusal refuse(Problem problem, Position one, Position other, String reason) {
    Box box = StructureBlocks.around(List.of(one, other));
    return new Refusal(reason, box)
        .at(new StopSubject(problem.element().name(), StructureMembers.PATH.name()));
  }

  private static String name(Problem problem) {
    return problem.element().name().text();
  }
}
