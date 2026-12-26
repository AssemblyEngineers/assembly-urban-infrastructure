package urban_infrastructure;

import static urban_infrastructure.TypeMember.choice;
import static urban_infrastructure.TypeMember.facts;
import static urban_infrastructure.TypeMember.integer;

import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.MemberPresentation;
import org.assemblyengine.extension.api.MemberPresentation.Declaration;
import org.assemblyengine.extension.api.MemberPresentation.Group;
import org.assemblyengine.extension.api.Name;

/// The kind of structure type `lock_type`, as `docs/types.md` in the repository gives it: data-only
/// like the other types, so the solver of a lock checks its ranges.
final class LockType {
  private static final String BLOCKS = "blocks";
  private static final Name SHAPE = new Name("shape");

  private LockType() {}

  static ElementKind kind() {
    List<Declaration> declarations = new ArrayList<Declaration>();
    declarations.add(
        integer(
            "clear_width",
            facts("Clear width", "The blocks of water between the chamber's walls.")
                .unit(BLOCKS)
                .defaultValue(5)
                .group(SHAPE),
            1,
            64));
    declarations.add(
        integer(
            "gate_thick",
            facts("Gate thickness", "How many blocks thick each gate is, along the path.")
                .unit(BLOCKS)
                .defaultValue(1)
                .group(SHAPE),
            1,
            8));
    declarations.add(
        integer(
            "thick",
            facts("Wall thickness", "How thick the chamber and head walls are.")
                .unit(BLOCKS)
                .defaultValue(2)
                .group(SHAPE),
            1,
            8));
    declarations.add(
        integer(
            "margin",
            facts("Above the water", "How far the walls and gates stand above the upper water.")
                .unit(BLOCKS)
                .defaultValue(1)
                .group(SHAPE),
            1,
            16));
    declarations.add(
        choice(
            "bearing",
            facts("Bearing", "What the walls and sills go down to.")
                .choice("rock", "Rock", "Rock, three blocks deep.")
                .choice("ground", "Ground", "Any rock or soil that does not fall.")
                .defaultValue("rock")
                .group(SHAPE),
            "rock",
            "ground"));
    return ElementKind.dataOnly(new Name("lock_type"), TypeMember.members(declarations))
        .withPresentation(
            new MemberPresentation.Kind(declarations, List.of(new Group(SHAPE, "Shape"))));
  }
}
