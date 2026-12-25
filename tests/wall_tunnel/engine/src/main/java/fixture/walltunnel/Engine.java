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
import urban_infrastructure.Solved;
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

  /// Which ground a wall is solved over, the stand-in unless it says `real`.
  public static final Member TERRAIN =
      Member.optional(Member.choice(new Name("terrain"), "stand_in", "real"));

  public static final Role DECK = role("deck", SpatialClass.SURFACE);
  public static final Role BODY = role("body", SpatialClass.BODY);
  public static final Role EDGE = role("edge", SpatialClass.EDGE);
  public static final Role LAMP = role("lamp", SpatialClass.FIXTURE);

  /// Ground that the wall puts back where it built before.
  public static final Role EARTH = role("earth", SpatialClass.EARTH);

  private static final List<Role> ROLES = List.of(BODY, DECK, EDGE, LAMP);

  // A wall also gives back ground.
  private static final List<Role> WALL_ROLES = List.of(BODY, DECK, EDGE, LAMP, EARTH);

  @Override
  public void register(Registry registry) {
    declare(registry, "deck", DECK);
    declare(registry, "body", BODY);
    declare(registry, "edge", EDGE);
    declare(registry, "lamp", LAMP);
    declare(registry, "earth", EARTH);

    List<Declaration> wall =
        StructureMembers.declarations(StructureMembers.DEFAULT_KIT, StructureMembers.WALL_TYPE);
    wall.add(TOP.withPresentation(facts("Top", "Whether the top follows the ground or the line.")));
    wall.add(
        GROUND.withPresentation(
            facts("Ground height", "The surface of the ground beside it, else the site's floor.")));
    wall.add(
        TERRAIN.withPresentation(
            facts("Terrain", "Whether the ground is a stand-in or that of the world.")));
    List<Member> walls = StructureMembers.members(wall);
    walls.add(StructureMembers.FORMATION);
    add(registry, WALL, walls, wall, new SavedWall());

    List<Declaration> tunnel =
        StructureMembers.declarations(StructureMembers.DEFAULT_KIT, StructureMembers.TUNNEL_TYPE);
    add(registry, TUNNEL, StructureMembers.members(tunnel), tunnel, new SavedTunnel());
  }

  private static void add(
      Registry registry,
      Name name,
      List<Member> members,
      List<Declaration> declarations,
      Lowerer lowerer) {
    var kind =
        new ElementKind(
            name,
            members,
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

  /// Lays what the shared solve saved, whose file is bound to the wall's formation too.
  private static final class SavedWall implements Lowerer {
    @Override
    public List<Form> lower(Element wall) throws LoweringRefusal {
      Solved solved =
          Solved.read(
              StructureMembers.solvedFile(wall),
              WALL_ROLES,
              StructureMembers.inputs(WALL, wall),
              StructureMembers.formationFile(wall));
      return StructureForms.forms(wall, solved);
    }
  }

  /// Lays what the tunnel's solver saved.
  private static final class SavedTunnel implements Lowerer {
    @Override
    public List<Form> lower(Element tunnel) throws LoweringRefusal {
      return StructureForms.lower(TUNNEL, tunnel, ROLES);
    }
  }
}
