package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Side;
import urban_infrastructure.Lock;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;

/// The blocks of a lock, taken from the section of the kit that the lock names. Every one that
/// holds water back is a whole block that does not fall.
///
/// @param wall the walls and head walls
/// @param floor the floor of the chamber
/// @param sill what is under a gate
/// @param gate a solid gate
/// @param coping the top of the walls, the wall's own part where the section draws none
/// @param water the water that the lock writes
record LockParts(Part wall, Part floor, Part sill, Part gate, Part coping, Part water) {
  private static final String TAG = "lock";

  /// The tag of the floor and the sills, by which a later solve knows the waterway over them in the
  /// solved file.
  static final String BED_TAG = "bed";

  /// @param heading the way the path runs, which turns the blocks as a section turns them
  static LockParts read(Problem problem, Side heading) {
    Element structure = problem.element();
    Kit kit = structure.kitOrDefault(StructureMembers.KIT);
    Name section =
        structure.has(StructureMembers.SECTION.name())
            ? structure.name(StructureMembers.SECTION.name())
            : new Name(Lock.SECTION);
    Name member =
        structure.has(StructureMembers.SECTION.name())
            ? StructureMembers.SECTION.name()
            : StructureMembers.KIT.name();
    if (!kit.hasSection(section)) {
      throw refuse(
          problem,
          member,
          "The kit " + kit.name().text() + " has no section " + section.text() + ".");
    }
    Map<String, Part> painted = painted(problem, kit, section, heading, member);
    Part wall = required(problem, painted, "wall", section, member);
    var parts =
        new LockParts(
            wall,
            bed(required(problem, painted, "floor", section, member)),
            bed(required(problem, painted, "sill", section, member)),
            required(problem, painted, "gate", section, member),
            painted.getOrDefault("coping", wall),
            Part.of(
                StructureRoles.BODY, TAG, new BlockState("minecraft:water", Map.of("level", "0"))));
    parts.requireSealing(problem, kit, member);
    return parts;
  }

  private static Part bed(Part painted) {
    return Part.of(StructureRoles.BODY, BED_TAG, painted.content());
  }

  private static Map<String, Part> painted(
      Problem problem, Kit kit, Name section, Side heading, Name member) {
    var painted = new HashMap<String, Part>();
    try {
      kit.section(
          section,
          heading,
          0,
          1,
          (paint, block) -> {
            Part part = Part.of(StructureRoles.BODY, TAG, block);
            painted.put(paint.text(), part);
            return Optional.of(part);
          });
    } catch (LoweringRefusal unturned) {
      throw refuse(
          problem,
          member,
          "The section "
              + section.text()
              + " of the kit "
              + kit.name().text()
              + " cannot be read: "
              + unturned.getMessage());
    }
    return painted;
  }

  private static Part required(
      Problem problem, Map<String, Part> painted, String role, Name section, Name member) {
    Part part = painted.get(role);
    if (part == null) {
      throw refuse(
          problem,
          member,
          "The section "
              + section.text()
              + " draws no block of the role "
              + role
              + ". A lock takes its wall, floor, sill and gate from it.");
    }
    return part;
  }

  private void requireSealing(Problem problem, Kit kit, Name member) {
    for (Part part : List.of(wall, floor, sill, gate, coping)) {
      BlockState state = part.content();
      if (!WallSealBlocks.full(state) || WallSealBlocks.falls(state)) {
        throw refuse(
            problem,
            StructureMembers.KIT.name(),
            "The lock "
                + problem.element().name().text()
                + " cannot hold water: "
                + state.block()
                + " of the kit "
                + kit.name().text()
                + " lets water by or falls. Its walls, floor, sills and gates need whole blocks"
                + " that do not fall.");
      }
    }
  }

  private static Refusal refuse(Problem problem, Name member, String reason) {
    Element structure = problem.element();
    var refusal = new Refusal(reason, problem.bounds());
    Name subject = structure.has(member) ? member : StructureMembers.PATH.name();
    return refusal.at(new StopSubject(structure.name(), subject));
  }
}
