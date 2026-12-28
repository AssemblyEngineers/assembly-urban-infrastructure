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
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Weir;

/// The blocks of a weir, taken from the section of the kit that the weir names. Every one is a
/// whole block that does not fall.
///
/// @param wall the side walls, head walls and what carries the sill and the floor
/// @param floor the top of a landing
/// @param sill the top of the crest
/// @param coping the top of the walls, the wall's own part where the section draws none
record WeirParts(Part wall, Part floor, Part sill, Part coping) {
  private static final String TAG = "weir";

  /// @param heading the way the path runs, which turns the blocks as a section turns them
  static WeirParts read(Problem problem, Side heading) {
    Element structure = problem.element();
    Kit kit = structure.kitOrDefault(StructureMembers.KIT);
    boolean named = structure.has(StructureMembers.SECTION.name());
    Name section = named ? structure.name(StructureMembers.SECTION.name()) : new Name(Weir.SECTION);
    Name member = named ? StructureMembers.SECTION.name() : StructureMembers.KIT.name();
    if (!kit.hasSection(section)) {
      throw refuse(
          problem,
          member,
          "The kit " + kit.name().text() + " has no section " + section.text() + ".");
    }
    Map<String, Part> painted = painted(problem, kit, section, heading, member);
    Part wall = required(problem, painted, "wall", section, member);
    var parts =
        new WeirParts(
            wall,
            required(problem, painted, "floor", section, member),
            required(problem, painted, "sill", section, member),
            painted.getOrDefault("coping", wall));
    parts.requireSealing(problem, kit);
    return parts;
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
              + ". A weir takes its wall, floor and sill from it.");
    }
    return part;
  }

  private void requireSealing(Problem problem, Kit kit) {
    for (Part part : List.of(wall, floor, sill, coping)) {
      BlockState state = part.content();
      if (!WallSealBlocks.full(state) || WallSealBlocks.falls(state)) {
        throw refuse(
            problem,
            StructureMembers.KIT.name(),
            "The weir "
                + problem.element().name().text()
                + " cannot hold water: "
                + state.block()
                + " of the kit "
                + kit.name().text()
                + " lets water by or falls. Its walls, floor and sill need whole blocks that do"
                + " not fall.");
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
