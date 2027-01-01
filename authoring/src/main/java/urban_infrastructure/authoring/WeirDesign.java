package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Weir;

/// What a weir's design asks for, read and checked before anything is laid.
///
/// @param type the weir's type, with its own clear width where it writes one
/// @param ends the two waters, and which point of the path is at which
/// @param dam the dam that it is the spillway of, empty between two waters
/// @param parts its blocks
/// @param terrain the ground of the world as it was before the weir
/// @param world the world as it was before the weir
record WeirDesign(
    Problem problem,
    Type type,
    WeirEnds ends,
    Optional<WeirDam> dam,
    WeirParts parts,
    WallTerrain terrain,
    KeepOut keepOut,
    SnapshotWorld world) {
  /// A `weir_type`, read and checked as `docs/types.md` says.
  record Type(long clearWidth, long crest, long thick, long margin, Supports.Bearing bearing) {}

  private static final List<Member> OF_A_CARRIED_LINE =
      List.of(
          StructureMembers.RADIUS,
          StructureMembers.CARRIES,
          StructureMembers.FROM,
          StructureMembers.TO,
          StructureMembers.FROM_AT,
          StructureMembers.TO_AT,
          StructureMembers.MAX_GRADE);

  /// @throws Refusal when a member holds what a weir cannot be built from
  static WeirDesign read(Problem problem, SnapshotWorld world) {
    Element structure = problem.element();
    List<Position> path = path(problem);
    Type type = type(problem);
    Optional<WeirDam> dam =
        structure.has(Weir.DAM.name())
            ? Optional.of(WeirDam.read(problem, type.clearWidth()))
            : Optional.empty();
    WeirEnds ends =
        dam.map(held ->
                WeirEnds.atDam(
                    problem, world, held.spillway(), path.get(0), path.get(1), held.level()))
            .orElseGet(
                () -> WeirEnds.read(problem, world, path.get(0), path.get(1), type.clearWidth()));
    Side heading = LockShape.between(ends.from(), ends.to(), 1, 1, 1).forward();
    NaturalGround natural = NaturalGround.read(problem);
    WallTerrain terrain = terrain(problem, world, natural, dam);
    return new WeirDesign(
        problem,
        type,
        ends,
        dam,
        WeirParts.read(problem, heading),
        terrain,
        KeepOut.read(problem),
        world);
  }

  /// The ground at the weir, read as its dam reads it: under the pools of all its spillways.
  private static WallTerrain terrain(
      Problem problem, SnapshotWorld world, NaturalGround natural, Optional<WeirDam> dam) {
    var terrain =
        new WallTerrain(
            SupportWorld.of(world, natural, _ -> false, StructureBlocks.WORLD_BOTTOM),
            natural,
            problem.bounds(),
            0,
            false,
            false,
            Map.of());
    if (dam.isEmpty()) {
      return terrain;
    }
    var weirs = new ArrayList<Element>(problem.peers(Weir.KIND));
    weirs.add(problem.element());
    return terrain.over(PoolBeds.of(problem, weirs, dam.get().name()), dam.get().type());
  }

  /// The two points of a path of the weir's own.
  private static List<Position> path(Problem problem) {
    Element structure = problem.element();
    String name = structure.name().text();
    for (Member member : OF_A_CARRIED_LINE) {
      if (structure.has(member.name())) {
        throw refuse(
            problem,
            member.name(),
            "The weir "
                + name
                + " has "
                + member.name().text()
                + ". A weir stands on a straight path of its own between two points, so leave "
                + member.name().text()
                + " out.");
      }
    }
    if (!structure.has(StructureMembers.PATH.name())) {
      throw refuse(
          problem,
          StructureMembers.PATH.name(),
          "The weir "
              + name
              + " has no path. Give it two points, where the crest starts and in the lower"
              + " water.");
    }
    List<Position> path = structure.positions(StructureMembers.PATH.name());
    if (path.size() != 2) {
      throw refuse(
          problem,
          StructureMembers.PATH.name(),
          "The path of the weir "
              + name
              + " has "
              + path.size()
              + " points. A weir is straight, from one point at its upper water to one at its lower"
              + " water.");
    }
    for (Position at : path) {
      if (!HostLine.contains(problem.bounds(), at)) {
        throw refuse(
            problem,
            StructureMembers.PATH.name(),
            "A point of the path of " + name + " is outside the assembly.");
      }
    }
    if (path.get(0).x() == path.get(1).x() && path.get(0).z() == path.get(1).z()) {
      throw refuse(
          problem,
          StructureMembers.PATH.name(),
          "The two points of the path of " + name + " are in one column.");
    }
    return path;
  }

  private static Type type(Problem problem) {
    Element structure = problem.element();
    Name name = structure.elementOrDefault(StructureMembers.TYPE);
    Element type = problem.named(name);
    try {
      type.has(new Name("crest"));
    } catch (IllegalArgumentException undeclared) {
      throw refuse(
          problem,
          StructureMembers.TYPE.name(),
          "The element " + name.text() + ", named as a type, is not a weir_type.");
    }
    long width =
        structure.has(Weir.CLEAR_WIDTH.name())
            ? in(problem, structure, structure.name(), "clear_width", Spillway.WIDTH, 1, 64)
            : in(problem, type, name, "clear_width", Spillway.WIDTH, 1, 64);
    Supports.Bearing bearing =
        type.has(new Name("bearing")) && type.choice(new Name("bearing")) == 1
            ? Supports.Bearing.GROUND
            : Supports.Bearing.ROCK;
    return new Type(
        width,
        in(problem, type, name, "crest", 1, 1, 3),
        in(problem, type, name, "thick", 1, 1, 8),
        in(problem, type, name, "margin", 1, 1, 16),
        bearing);
  }

  private static long in(
      Problem problem,
      Element element,
      Name name,
      String member,
      long unset,
      long least,
      long most) {
    Name asked = new Name(member);
    long value = element.has(asked) ? element.integer(asked) : unset;
    if (value < least || value > most) {
      throw new Refusal(
              "The "
                  + member
                  + " of "
                  + name.text()
                  + " is "
                  + value
                  + ", and it is from "
                  + least
                  + " to "
                  + most
                  + ".",
              problem.bounds())
          .at(new StopSubject(name, asked));
    }
    return value;
  }

  /// The y of the highest block of the walls.
  long top() {
    return ends.upper().level() + type.margin();
  }

  String name() {
    return problem.element().name().text();
  }

  Refusal refuse(Name member, String reason) {
    return refuse(problem, member, reason);
  }

  private static Refusal refuse(Problem problem, Name member, String reason) {
    Element structure = problem.element();
    Name subject = structure.has(member) ? member : StructureMembers.PATH.name();
    Box box = problem.bounds();
    if (structure.has(StructureMembers.PATH.name())) {
      List<Position> path = structure.positions(StructureMembers.PATH.name());
      if (path.size() > 0) {
        box = StructureBlocks.around(path);
      }
    }
    var refusal = new Refusal(reason, box);
    return structure.has(subject)
        ? refusal.at(new StopSubject(structure.name(), subject))
        : refusal;
  }
}
