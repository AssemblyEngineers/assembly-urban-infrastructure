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

/// The kind of structure type `weir_type`, as `docs/types.md` in the repository gives it: data-only
/// like the other types, so the solver of a weir checks its ranges.
final class WeirType {
  private static final String BLOCKS = "blocks";
  private static final Name SHAPE = new Name("shape");

  private WeirType() {}

  static ElementKind kind() {
    List<Declaration> declarations = new ArrayList<Declaration>();
    declarations.add(
        integer(
            "clear_width",
            facts("Clear width", "The blocks of water between the walls, the width of the crest.")
                .unit(BLOCKS)
                .defaultValue(3)
                .group(SHAPE),
            1,
            64));
    declarations.add(
        integer(
            "crest",
            facts("Crest length", "How many blocks long the crest is, along the path.")
                .unit(BLOCKS)
                .defaultValue(1)
                .group(SHAPE),
            1,
            3));
    declarations.add(
        integer(
            "thick",
            facts("Wall thickness", "How thick the side walls and head walls are.")
                .unit(BLOCKS)
                .defaultValue(1)
                .group(SHAPE),
            1,
            8));
    declarations.add(
        integer(
            "margin",
            facts("Above the water", "How far the walls stand above the upper water.")
                .unit(BLOCKS)
                .defaultValue(1)
                .group(SHAPE),
            1,
            16));
    declarations.add(
        choice(
            "bearing",
            facts("Bearing", "What the walls, sill and floor go down to.")
                .choice("rock", "Rock", "Rock, three blocks deep.")
                .choice("ground", "Ground", "Any rock or soil that does not fall.")
                .defaultValue("rock")
                .group(SHAPE),
            "rock",
            "ground"));
    return ElementKind.dataOnly(new Name("weir_type"), TypeMember.members(declarations))
        .withPresentation(
            new MemberPresentation.Kind(declarations, List.of(new Group(SHAPE, "Shape"))));
  }
}
