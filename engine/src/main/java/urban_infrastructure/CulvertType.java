package urban_infrastructure;

import static urban_infrastructure.TypeMember.facts;
import static urban_infrastructure.TypeMember.integer;

import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.MemberPresentation;
import org.assemblyengine.extension.api.MemberPresentation.Declaration;
import org.assemblyengine.extension.api.MemberPresentation.Group;
import org.assemblyengine.extension.api.Name;

/// The kind of structure type `culvert_type`, as `docs/types.md` in the repository gives it:
/// data-only like the other types, so the solver of a culvert checks its ranges.
///
/// Both values are the least a culvert has. The solver builds a barrel wider or higher where the
/// channel needs it.
final class CulvertType {
  private static final String BLOCKS = "blocks";
  private static final Name SHAPE = new Name("shape");

  private CulvertType() {}

  static ElementKind kind() {
    List<Declaration> declarations = new ArrayList<Declaration>();
    declarations.add(
        integer(
            "clear_width",
            facts("Least clear width", "The fewest blocks between the barrel's walls.")
                .unit(BLOCKS)
                .defaultValue(3)
                .group(SHAPE),
            1,
            64));
    declarations.add(
        integer(
            "clear_height",
            facts("Least clear height", "The fewest blocks from the barrel's floor to its roof.")
                .unit(BLOCKS)
                .defaultValue(3)
                .group(SHAPE),
            2,
            32));
    return ElementKind.dataOnly(new Name("culvert_type"), TypeMember.members(declarations))
        .withPresentation(
            new MemberPresentation.Kind(declarations, List.of(new Group(SHAPE, "Shape"))));
  }
}
