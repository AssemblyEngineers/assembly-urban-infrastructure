package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Wall;
import urban_infrastructure.Weir;

/// The dam that a weir is the spillway of, as far as the weir has to know it: all from the dam's
/// design and its type, never from its solve.
///
/// @param name the wall
/// @param spillway the opening it leaves
/// @param crossing where its line crosses the weir's path
/// @param type its type
/// @param top the y of its highest block at the opening, its coping not counted
/// @param level the y of the highest water it holds
/// @param facesBack whether the wall holds ground at its back
record WeirDam(
    Name name,
    Spillway spillway,
    Spillway.Crossing crossing,
    TypeSpec.Wall type,
    long top,
    long level,
    boolean facesBack) {
  private static final Name WALL_TYPE = new Name("wall_type");

  private static final Name RADIUS = StructureMembers.RADIUS.name();

  /// Reads the wall that the weir names in `dam`.
  ///
  /// @throws Refusal where that is no wall the weir can be the spillway of
  static WeirDam read(Problem problem, long width) {
    Element weir = problem.element();
    Name name = weir.element(Weir.DAM.name());
    Element dam =
        named(problem.peers(Wall.KIND), name)
            .orElseThrow(() -> refuse(problem, name.text() + ", named in dam, is not a wall."));
    if (TakeOut.removed(dam)) {
      throw refuse(
          problem,
          "The dam "
              + name.text()
              + ", named in dam, is taken out of the world. Take "
              + weir.name().text()
              + " out too, with `"
              + StructureMembers.REMOVE.name().text()
              + " = yes`.");
    }
    TypeSpec.Wall type = type(problem, dam);
    if (!holds(dam, type)) {
      throw refuse(
          problem,
          "The wall " + name.text() + " holds no water, so it needs no spillway. Name a dam.");
    }
    Spillway spillway =
        Spillway.of(weir, width)
            .orElseThrow(() ->
                refuse(
                    problem, "The path of a spillway runs along x or along z, square to its dam."));
    List<Position> path = Spillway.path(dam);
    if (path.isEmpty()) {
      throw refuse(
          problem,
          "The dam " + name.text() + " has no path of its own, so it can have no spillway.");
    }
    Spillway.Result result =
        spillway.crossing(
            path,
            dam.has(RADIUS) ? dam.integers(RADIUS) : List.of(),
            type.thick(),
            type.copingOut());
    Spillway.Crossing crossing =
        result
            .crossing()
            .orElseThrow(() ->
                refuse(
                    problem,
                    "The weir " + weir.name().text() + " cannot be a spillway: " + result.why()));
    OptionalLong height = topHeight(dam, type);
    if (height.isEmpty()) {
      throw refuse(problem, followTheLine(name));
    }
    if (crossing.start().y() != crossing.end().y()) {
      throw refuse(
          problem,
          "The dam "
              + name.text()
              + " climbs where the weir crosses it, and a spillway needs a level stretch of dam.");
    }
    long level = level(dam, path, height.getAsLong());
    var read =
        new WeirDam(
            name,
            spillway,
            crossing,
            type,
            crossing.start().y() + height.getAsLong(),
            level,
            WallDesign.facesBack(dam, type));
    Spillway.crowded(Spillway.of(problem, name))
        .ifPresent(why -> {
          throw refuse(problem, why);
        });
    return read;
  }

  /// Whether the wall that is solved holds water, without which it can have no spillway. Its type
  /// is read as its own solve reads it, so that the question adds nothing to what the solve asks
  /// for.
  static boolean solvesWater(Problem problem) {
    Element wall = problem.element();
    Name type = wall.elementOrDefault(StructureMembers.TYPE);
    var read = StructureType.read(problem, type, StructureType.Kind.WALL);
    return holds(wall, read.spec().requiredWall());
  }

  private static boolean holds(Element dam, TypeSpec.Wall type) {
    return dam.has(Wall.HOLDS.name()) ? dam.choice(Wall.HOLDS.name()) == 1 : type.holdsWater();
  }

  /// The water level at which a spillway takes the water of a dam, empty where the dam can have no
  /// spillway.
  static OptionalLong level(Problem problem, Element dam) {
    List<Position> path = Spillway.path(dam);
    if (path.isEmpty()) {
      return OptionalLong.empty();
    }
    OptionalLong height;
    try {
      height = topHeight(dam, type(problem, dam));
    } catch (Refusal unread) {
      return OptionalLong.empty();
    }
    return height.isEmpty() ? height : OptionalLong.of(level(dam, path, height.getAsLong()));
  }

  private static long level(Element dam, List<Position> path, long height) {
    return dam.has(Wall.WATER_LEVEL.name())
        ? dam.integer(Wall.WATER_LEVEL.name())
        : path.stream().mapToLong(Position::y).min().orElseThrow() + height;
  }

  /// How far above the dam's line its top is, empty where the ground sets its top.
  static OptionalLong topHeight(Element dam, TypeSpec.Wall type) {
    if (dam.has(Wall.TOP_HEIGHT.name())) {
      return OptionalLong.of(dam.integer(Wall.TOP_HEIGHT.name()));
    }
    if (type.topHeight().isPresent()) {
      return type.topHeight();
    }
    boolean line = dam.has(Wall.TOP.name()) ? dam.choice(Wall.TOP.name()) == 1 : type.topLine();
    return line ? OptionalLong.of(0) : OptionalLong.empty();
  }

  static String followTheLine(Name dam) {
    return "A spillway needs a dam whose top follows its line, so that the weir knows it before"
        + " the dam is solved. Set top = line or top_height on "
        + dam.text()
        + ".";
  }

  private static TypeSpec.Wall type(Problem problem, Element dam) {
    Name type =
        dam.has(StructureMembers.TYPE.name())
            ? dam.element(StructureMembers.TYPE.name())
            : new Name(StructureMembers.WALL_TYPE);
    Element element =
        named(problem.peers(WALL_TYPE), type)
            .orElseThrow(() -> refuse(problem, type.text() + " is not a wall_type."));
    return TypeReader.read(
            TypeFields.of(problem.bounds(), type, element), type, StructureType.Kind.WALL)
        .requiredWall();
  }

  private static Optional<Element> named(List<Element> elements, Name name) {
    return elements.stream().filter(each -> each.name().equals(name)).findFirst();
  }

  private static Refusal refuse(Problem problem, String reason) {
    return new Refusal(reason, problem.bounds())
        .at(new StopSubject(problem.element().name(), Weir.DAM.name()));
  }
}
