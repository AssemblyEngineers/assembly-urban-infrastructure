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
import urban_infrastructure.StructureForms;
import urban_infrastructure.StructureMembers;

/// Registers the test structure: a bridge with the members every kind of structure shares and a
/// width. It exists so that the offline tests can take the shared members and the types library
/// through solve and plan, and it is never published.
public final class Engine implements Component {
  /// The kind's name, which its solved files carry.
  public static final Name KIND = new Name("test_structure");

  /// The deck width in blocks, odd.
  public static final Member WIDTH = new Member(new Name("width"), Member.Type.INTEGER);

  /// The ground the structure asks of an earthwork that fits it, in Earthworks' format. The solve
  /// that writes `solved` writes it too.
  public static final Member FORMATION = Member.solvedDataFile(new Name("formation"));

  /// The role of the surface of the deck.
  public static final Role DECK = role("deck", SpatialClass.SURFACE);

  /// The role of what carries.
  public static final Role BODY = role("body", SpatialClass.BODY);

  /// The role of what stands on the deck.
  public static final Role EDGE = role("edge", SpatialClass.EDGE);

  /// The role of lamps.
  public static final Role LAMP = role("lamp", SpatialClass.FIXTURE);

  /// What a solved file of this kind places its parts in.
  private static final List<Role> ROLES = List.of(BODY, DECK, EDGE, LAMP);

  public static final String DEFAULT_KIT = "structurefixture:kits/plain.aekit";

  /// A type in the test component's library, so a design needs none of its own.
  private static final String DEFAULT_TYPE = "test_beam";

  @Override
  public void register(Registry registry) {
    declare(registry, "deck", DECK);
    declare(registry, "body", BODY);
    declare(registry, "edge", EDGE);
    declare(registry, "lamp", LAMP);

    List<Declaration> declarations = StructureMembers.declarations(DEFAULT_KIT, DEFAULT_TYPE);
    declarations.add(
        WIDTH.withPresentation(
            MemberPresentation.builder()
                .label("Width")
                .description("The width of the deck in blocks, an odd number.")
                .unit("blocks")
                .minimum(1)
                .maximum(9)
                .build()));
    List<Member> members = StructureMembers.members(declarations);
    members.add(FORMATION);
    var kind =
        new ElementKind(
            KIND,
            members,
            List.of(),
            List.of(StructureMembers.CARRIED, StructureMembers.TYPED),
            new Deck());
    registry.elementKind(
        kind.withPresentation(new MemberPresentation.Kind(declarations, List.of())));
  }

  private static Role role(String name, SpatialClass spatial) {
    return new Role(new RoleName("structurefixture:" + name), spatial, Scope.UNSCOPED);
  }

  private static void declare(Registry registry, String name, Role role) {
    registry.role(new RoleDeclaration(new Name(name), role.spatialClass(), Scope.UNSCOPED));
  }

  /// Lays what the solver saved. A structure with a formation reads its solved file here, since
  /// [StructureForms#lower] reads one without.
  private static final class Deck implements Lowerer {
    @Override
    public List<Form> lower(Element structure) throws LoweringRefusal {
      ByteBuffer file = StructureMembers.solvedFile(structure);
      Solved solved =
          Solved.read(file, ROLES, StructureMembers.inputs(KIND, structure), formation(structure));
      return StructureForms.forms(solved.line().sweep(), solved.cells());
    }

    private static ByteBuffer formation(Element structure) throws LoweringRefusal {
      try {
        return structure.dataFile(FORMATION.name());
      } catch (IllegalStateException unsolved) {
        throw new LoweringRefusal("missing_solution");
      }
    }
  }
}
