package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Wall;
import urban_infrastructure.Weir;

/// The opening that a weir asks of the wall it names in `dam`: the columns between the two points
/// of the weir's path, as wide as the weir. The dam leaves them out from its water level up, and
/// the weir takes its crest there. It comes from the weir's design and type and from the dam's line
/// and thickness alone, so either of the two can be solved first and both find the same opening.
///
/// @param weir the weir
/// @param alongX whether the weir's path runs along x, else along z
/// @param first the first of its columns across the path, the z of a path along x
/// @param last the last of them
/// @param from the coordinate along the path of its first point
/// @param to that of its second point
record Spillway(Name weir, boolean alongX, long first, long last, long from, long to) {
  private static final Name WEIR_TYPE = new Name("weir_type");

  private static final Name CLEAR_WIDTH = new Name("clear_width");

  /// The blocks of water between the walls of a weir whose type writes no width.
  static final long WIDTH = 3;

  /// Where the dam's line crosses the weir's path.
  ///
  /// @param line the coordinate along the weir's path of the dam's line
  /// @param right 1 where the right of the dam's line, its front, is toward the higher coordinate
  ///   along the weir's path, else -1
  /// @param start the station of the dam's path where the crossed segment begins
  /// @param end its other end
  record Crossing(long line, long right, Position start, Position end) {}

  /// The spillways of a dam, in name order: that of each weir of the component that names it and is
  /// not taken out.
  static List<Spillway> of(Problem problem, Name dam) {
    return of(problem, dam, false);
  }

  /// [#of], with the openings of the weirs that are taken out where `takenOut` asks for them.
  static List<Spillway> of(Problem problem, Name dam, boolean takenOut) {
    var spillways = new ArrayList<Spillway>();
    List<Element> types = null;
    for (Element weir : problem.peers(Weir.KIND)) {
      if (!weir.has(Weir.DAM.name())
          || !weir.element(Weir.DAM.name()).equals(dam)
          || !takenOut && TakeOut.removed(weir)) {
        continue;
      }
      if (types == null) {
        types = problem.peers(WEIR_TYPE);
      }
      of(weir, width(weir, types)).ifPresent(spillways::add);
    }
    return spillways;
  }

  /// The weirs that name a dam, those taken out among them.
  static Set<Name> naming(Problem problem, Name dam) {
    var naming = new LinkedHashSet<Name>();
    for (Element weir : problem.peers(Weir.KIND)) {
      if (weir.has(Weir.DAM.name()) && weir.element(Weir.DAM.name()).equals(dam)) {
        naming.add(weir.name());
      }
    }
    return naming;
  }

  /// The weirs that name a dam and are taken out, whose walls the dam closes over.
  static Set<Name> takenOut(Problem problem, Name dam) {
    var taken = naming(problem, dam);
    for (Element weir : problem.peers(Weir.KIND)) {
      if (!TakeOut.removed(weir)) {
        taken.remove(weir.name());
      }
    }
    return taken;
  }

  private static long width(Element weir, List<Element> types) {
    if (weir.has(Weir.CLEAR_WIDTH.name())) {
      return weir.integer(Weir.CLEAR_WIDTH.name());
    }
    Name type =
        weir.has(StructureMembers.TYPE.name())
            ? weir.element(StructureMembers.TYPE.name())
            : new Name(Weir.WEIR_TYPE);
    return types.stream()
        .filter(each -> each.name().equals(type) && each.has(CLEAR_WIDTH))
        .findFirst()
        .map(each -> each.integer(CLEAR_WIDTH))
        .orElse(WIDTH);
  }

  /// The opening of one weir, empty where its path is not two points that run along x or z, or its
  /// width is none that a weir can have. The weir's own solve says so.
  static Optional<Spillway> of(Element weir, long width) {
    if (!weir.has(StructureMembers.PATH.name()) || width < 1 || width > 64) {
      return Optional.empty();
    }
    List<Position> path = weir.positions(StructureMembers.PATH.name());
    if (path.size() != 2) {
      return Optional.empty();
    }
    Position one = path.get(0);
    Position other = path.get(1);
    boolean alongX = one.z() == other.z() && one.x() != other.x();
    boolean alongZ = one.x() == other.x() && one.z() != other.z();
    if (!alongX && !alongZ) {
      return Optional.empty();
    }
    long across = alongX ? one.z() : one.x();
    return Optional.of(
        new Spillway(
            weir.name(),
            alongX,
            across - (width - 1) / 2,
            across + width / 2,
            alongX ? one.x() : one.z(),
            alongX ? other.x() : other.z()));
  }

  long width() {
    return last - first + 1;
  }

  /// The column at a coordinate along the path and one across it, at height 0.
  Position column(long along, long across) {
    return alongX ? new Position(along, 0, across) : new Position(across, 0, along);
  }

  /// Whether a column is one that the dam leaves out from its water level up.
  boolean takes(Position at) {
    return across(at) >= first
        && across(at) <= last
        && along(at) >= Math.min(from, to)
        && along(at) <= Math.max(from, to);
  }

  /// Where the dam's line crosses, or what keeps the opening from being cut there: it takes one
  /// straight stretch of the dam, square to the weir, with a whole thickness of dam left to each
  /// side, and both points of the path clear of the dam.
  Result crossing(List<Position> dam, List<Long> radii, long thick, long out) {
    Crossing found = null;
    for (int i = 0; i + 1 < dam.size(); i++) {
      Position start = dam.get(i);
      Position end = dam.get(i + 1);
      if (!reaches(start, end, thick)) {
        continue;
      }
      if (along(start) != along(end) || found != null) {
        return Result.stop(notSquare(thick));
      }
      long turn = Math.max(radius(radii, i - 1), radius(radii, i));
      if (first < Math.min(across(start), across(end)) + thick + turn
          || last > Math.max(across(start), across(end)) - thick - turn) {
        return Result.stop(
            "the opening would come within "
                + (thick + turn)
                + " blocks of an end or a bend of the dam, which would not stand tied beside it."
                + " Move the weir along the dam.");
      }
      long direction = Long.signum(across(end) - across(start));
      // The right of a line that runs toward higher z is toward lower x, and the right of one
      // toward higher x is toward higher z.
      found = new Crossing(along(start), alongX ? -direction : direction, start, end);
    }
    if (found == null) {
      return Result.stop("its path does not cross the dam. Draw it from one side to the other.");
    }
    long margin = thick + out;
    if (Math.min(from, to) >= found.line() - margin
        || Math.max(from, to) <= found.line() + margin) {
      return Result.stop(
          "a point of its path is in the dam or in its face. Take both points "
              + (margin + 1)
              + " blocks or more from the dam's line, one on each side.");
    }
    return new Result(Optional.of(found), "");
  }

  private long along(Position at) {
    return alongX ? at.x() : at.z();
  }

  private long across(Position at) {
    return alongX ? at.z() : at.x();
  }

  /// Whether a segment of the dam comes within its thickness of the opening.
  private boolean reaches(Position start, Position end, long thick) {
    return Math.max(along(start), along(end)) >= Math.min(from, to) - thick
        && Math.min(along(start), along(end)) <= Math.max(from, to) + thick
        && Math.max(across(start), across(end)) >= first - thick
        && Math.min(across(start), across(end)) <= last + thick;
  }

  private static String notSquare(long thick) {
    return "the dam does not cross its path once, square to it: there is a bend of the dam, or a"
        + " part of it on a slant, within "
        + thick
        + " blocks of the opening. Put the weir on a straight stretch of the dam that runs along x"
        + " or z, "
        + thick
        + " blocks from its ends and bends.";
  }

  /// Why the openings of one dam's weirs cannot all be cut: two of them leave less than two blocks
  /// of dam between them, which their walls on the face would share.
  static Optional<String> crowded(List<Spillway> spillways) {
    for (int i = 0; i < spillways.size(); i++) {
      for (int j = i + 1; j < spillways.size(); j++) {
        Spillway one = spillways.get(i);
        Spillway other = spillways.get(j);
        boolean sameStretch =
            one.alongX == other.alongX
                && Math.max(one.from, one.to) >= Math.min(other.from, other.to)
                && Math.max(other.from, other.to) >= Math.min(one.from, one.to);
        if (sameStretch && Math.max(one.first, other.first) - Math.min(one.last, other.last) <= 2) {
          return Optional.of(
              "The spillways "
                  + one.weir.text()
                  + " and "
                  + other.weir.text()
                  + " leave less than 2 blocks of dam between them. Move them apart.");
        }
      }
    }
    return Optional.empty();
  }

  /// The radius of one inner corner, which the design counts from the second point, and 0 at an
  /// end.
  private static long radius(List<Long> radii, int corner) {
    return corner >= 0 && corner < radii.size() ? radii.get(corner) : 0;
  }

  /// A crossing, or why there is none.
  record Result(Optional<Crossing> crossing, String why) {
    static Result stop(String why) {
      return new Result(Optional.empty(), why);
    }
  }

  /// The members of a dam that say where its line runs.
  static List<Position> path(Element dam) {
    return dam.has(StructureMembers.PATH.name()) && !dam.has(StructureMembers.CARRIES.name())
        ? dam.positions(StructureMembers.PATH.name())
        : List.of();
  }

  /// Whether the dam names a water_level, which is then its level.
  static boolean leveled(Element dam) {
    return dam.has(Wall.WATER_LEVEL.name());
  }
}
