package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Lock;
import urban_infrastructure.StructureMembers;

/// What a lock's design asks for, read and checked before anything is laid.
///
/// @param ends the two waters, and which point of the path is at which
/// @param type the lock's type, with its own clear width where it writes one
/// @param shape the plan of the lock, from the upper water to the lower
/// @param parts its blocks
/// @param open whether its gates are left out
/// @param upperChamber whether the chamber holds the upper level
/// @param terrain the ground of the world as it was before the lock
/// @param world the world as it was before the lock
record LockDesign(
    Problem problem,
    LockEnds ends,
    Type type,
    LockShape shape,
    LockParts parts,
    boolean open,
    boolean upperChamber,
    WallTerrain terrain,
    KeepOut keepOut,
    SnapshotWorld world) {
  /// A `lock_type`, read and checked as `docs/types.md` says.
  record Type(long clearWidth, long gateThick, long thick, long margin, Supports.Bearing bearing) {}

  private static final List<Member> OF_A_CARRIED_LINE =
      List.of(
          StructureMembers.RADIUS,
          StructureMembers.CARRIES,
          StructureMembers.FROM,
          StructureMembers.TO,
          StructureMembers.FROM_AT,
          StructureMembers.TO_AT,
          StructureMembers.MAX_GRADE);

  /// @throws Refusal when a member holds what a lock cannot be built from
  static LockDesign read(Problem problem, SnapshotWorld world) {
    Element structure = problem.element();
    List<Position> path = path(problem);
    Type type = type(problem);
    LockEnds ends = LockEnds.read(problem, world, path.get(0), path.get(1), type.clearWidth());
    LockShape shape =
        LockShape.between(
            ends.from(), ends.to(), type.clearWidth(), type.thick(), type.gateThick());
    if (shape.chamberLength() < 1) {
      throw refuse(
          problem,
          StructureMembers.PATH.name(),
          "The path of "
              + structure.name().text()
              + " is too short: between gates "
              + type.gateThick()
              + " thick there is no chamber. Make it "
              + (2 * type.gateThick() + 1)
              + " blocks long at the least, along x or z.");
    }
    NaturalGround natural = NaturalGround.read(problem);
    var terrain =
        new WallTerrain(
            SupportWorld.of(world, natural, _ -> false, StructureBlocks.WORLD_BOTTOM),
            natural,
            problem.bounds(),
            0,
            false,
            false,
            Map.of());
    return new LockDesign(
        problem,
        ends,
        type,
        shape,
        LockParts.read(problem, shape.forward()),
        structure.has(Lock.GATES.name()) && structure.choice(Lock.GATES.name()) == 1,
        structure.has(Lock.CHAMBER.name()) && structure.choice(Lock.CHAMBER.name()) == 1,
        terrain,
        KeepOut.read(problem),
        world);
  }

  /// The two points of a path of the lock's own.
  private static List<Position> path(Problem problem) {
    Element structure = problem.element();
    String name = structure.name().text();
    for (Member member : OF_A_CARRIED_LINE) {
      if (structure.has(member.name())) {
        throw refuse(
            problem,
            member.name(),
            "The lock "
                + name
                + " has "
                + member.name().text()
                + ". A lock stands on a straight path of its own between two points, so leave "
                + member.name().text()
                + " out.");
      }
    }
    if (!structure.has(StructureMembers.PATH.name())) {
      throw refuse(
          problem,
          StructureMembers.PATH.name(),
          "The lock "
              + name
              + " has no path. Give it two points, the upper gate's and the lower's.");
    }
    List<Position> path = structure.positions(StructureMembers.PATH.name());
    if (path.size() != 2) {
      throw refuse(
          problem,
          StructureMembers.PATH.name(),
          "The path of the lock "
              + name
              + " has "
              + path.size()
              + " points. A lock is straight, from one point at its upper gate to one at its lower"
              + " gate.");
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
      type.has(new Name("gate_thick"));
    } catch (IllegalArgumentException undeclared) {
      throw refuse(
          problem,
          StructureMembers.TYPE.name(),
          "The element " + name.text() + ", named as a type, is not a lock_type.");
    }
    long width =
        structure.has(Lock.CLEAR_WIDTH.name())
            ? in(problem, structure, structure.name(), "clear_width", 5, 1, 64)
            : in(problem, type, name, "clear_width", 5, 1, 64);
    Supports.Bearing bearing =
        type.has(new Name("bearing")) && type.choice(new Name("bearing")) == 1
            ? Supports.Bearing.GROUND
            : Supports.Bearing.ROCK;
    return new Type(
        width,
        in(problem, type, name, "gate_thick", 1, 1, 8),
        in(problem, type, name, "thick", 2, 1, 8),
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

  /// The y of the highest block of the chamber's water.
  long chamberLevel() {
    return upperChamber ? ends.upper().level() : ends.lower().level();
  }

  /// The y of the chamber's floor, which is at the lower bed.
  long floor() {
    return ends.lower().bed();
  }

  /// The y of the highest block of the walls and gates.
  long top() {
    return ends.upper().level() + type.margin();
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
