package fixture.walltunnel;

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
import urban_infrastructure.StructureForms;
import urban_infrastructure.StructureMembers;

/// Registers the test wall and the test tunnel, which take the wall and tunnel types through solve
/// and plan. They exist for the offline tests and the gate, and are never published.
public final class Engine implements Component {
  public static final Name WALL = new Name("test_wall");
  public static final Name TUNNEL = new Name("test_tunnel");

  /// A wall's own `top`, which wins over its type's.
  public static final Member TOP = Member.optional(Member.choice(new Name("top"), "crest", "line"));

  /// The height of the surface of the stand-in ground, which a wall's crest follows.
  public static final Member GROUND = Member.optional(new Name("ground"), Member.Type.INTEGER);

  public static final Role DECK = role("deck", SpatialClass.SURFACE);
  public static final Role BODY = role("body", SpatialClass.BODY);
  public static final Role EDGE = role("edge", SpatialClass.EDGE);
  public static final Role LAMP = role("lamp", SpatialClass.FIXTURE);

  private static final List<Role> ROLES = List.of(BODY, DECK, EDGE, LAMP);

  private static final String DEFAULT_KIT = "urban_infrastructure:kits/plain_stone.aekit";

  @Override
  public void register(Registry registry) {
    declare(registry, "deck", DECK);
    declare(registry, "body", BODY);
    declare(registry, "edge", EDGE);
    declare(registry, "lamp", LAMP);

    List<Declaration> wall = StructureMembers.declarations(DEFAULT_KIT, StructureMembers.WALL_TYPE);
    wall.add(TOP.withPresentation(facts("Top", "Whether the top follows the ground or the line.")));
    wall.add(
        GROUND.withPresentation(
            facts("Ground height", "The surface of the ground beside it, else the site's floor.")));
    add(registry, WALL, wall, new Saved(WALL));

    List<Declaration> tunnel =
        StructureMembers.declarations(DEFAULT_KIT, StructureMembers.TUNNEL_TYPE);
    add(registry, TUNNEL, tunnel, new Saved(TUNNEL));
  }

  private static void add(
      Registry registry, Name name, List<Declaration> declarations, Lowerer lowerer) {
    var kind =
        new ElementKind(
            name,
            StructureMembers.members(declarations),
            List.of(),
            List.of(StructureMembers.CARRIED, StructureMembers.TYPED),
            lowerer);
    registry.elementKind(
        kind.withPresentation(new MemberPresentation.Kind(declarations, List.of())));
  }

  private static MemberPresentation facts(String label, String description) {
    return MemberPresentation.builder().label(label).description(description).build();
  }

  private static Role role(String name, SpatialClass spatial) {
    return new Role(new RoleName("walltunnelfixture:" + name), spatial, Scope.UNSCOPED);
  }

  private static void declare(Registry registry, String name, Role role) {
    registry.role(new RoleDeclaration(new Name(name), role.spatialClass(), Scope.UNSCOPED));
  }

  /// Lays what the solver saved.
  private static final class Saved implements Lowerer {
    private final Name kind;

    private Saved(Name kind) {
      this.kind = kind;
    }

    @Override
    public List<Form> lower(Element structure) throws LoweringRefusal {
      return StructureForms.lower(kind, structure, ROLES);
    }
  }
}
