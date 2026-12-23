package fixture.structure;

import java.nio.ByteBuffer;
import java.util.List;
import org.assemblyengine.extension.api.Component;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.MemberPresentation;
import org.assemblyengine.extension.api.MemberPresentation.Declaration;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Registry;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.RoleDeclaration;
import org.assemblyengine.extension.api.RoleName;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Lowerer;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureMembers;

/// Registers the test structure: the members every kind of structure shares and a width, with a
/// flat deck one block thick along the line. It exists so that the offline tests can take the
/// shared members through solve and plan, and it is never published.
public final class Engine implements Component {
  /// The kind's name, which its solved files carry.
  public static final Name KIND = new Name("test_structure");

  /// The deck width in blocks, odd.
  public static final Member WIDTH = new Member(new Name("width"), Member.Type.INTEGER);

  /// The role that owns the cells of the deck.
  public static final Role DECK =
      new Role(new RoleName("structurefixture:deck"), SpatialClass.SURFACE, Scope.UNSCOPED);

  private static final String DEFAULT_KIT = "structurefixture:kits/plain.aekit";

  /// The place of the surface class in the roles that `Solved.read` takes.
  private static final int SURFACE = 1;

  @Override
  public void register(Registry registry) {
    registry.role(new RoleDeclaration(new Name("deck"), SpatialClass.SURFACE, Scope.UNSCOPED));

    List<Declaration> declarations = StructureMembers.declarations(DEFAULT_KIT);
    declarations.add(
        WIDTH.withPresentation(
            MemberPresentation.builder()
                .label("Width")
                .description("The width of the deck in blocks, an odd number.")
                .unit("blocks")
                .minimum(1)
                .maximum(9)
                .build()));
    var kind =
        new ElementKind(
            KIND,
            StructureMembers.members(declarations),
            List.of(),
            List.of(StructureMembers.CARRIED),
            new Deck());
    registry.elementKind(
        kind.withPresentation(new MemberPresentation.Kind(declarations, List.of())));
  }

  /// Lays the deck that the solver saved.
  private static final class Deck implements Lowerer {
    @Override
    public List<Form> lower(Element structure) throws LoweringRefusal {
      ByteBuffer file = StructureMembers.solvedFile(structure);
      var roles = new Role[Solved.CLASSES];
      roles[SURFACE] = DECK;
      Solved solved = Solved.read(file, roles, StructureMembers.inputs(KIND, structure), null);
      return List.of(solved.line().sweep());
    }
  }
}
