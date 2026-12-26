package fixture.lane;

import java.util.List;
import org.assemblyengine.extension.api.Component;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.MemberPresentation;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Registry;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.RoleDeclaration;
import org.assemblyengine.extension.api.RoleName;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.read.Read;
import urban_infrastructure.StructureMembers;

/// Registers the kind `lane`, a small road of another component that asks for its own structures: a
/// deck that may turn and climb, whose solver proposes a `bridge` where the ground is too low and a
/// `tunnel` where it stands high over the deck.
public final class Engine implements Component {
  /// The corners of the line, each at the height of the deck there.
  public static final Member LINE = new Member(new Name("line"), Member.Type.POSITIONS);

  /// The radii of the line's inner corners.
  public static final Member RADIUS = Member.optional(new Name("radius"), Member.Type.INTEGERS);

  /// The width of the deck.
  public static final Member WIDTH = new Member(new Name("width"), Member.Type.INTEGER);

  /// The `bridge_type` of the bridge the lane asks for.
  public static final Member OVER = new Member(new Name("over"), Member.Type.ELEMENT);

  /// The `tunnel_type` of the tunnel the lane asks for. A lane without it asks for none.
  public static final Member UNDER = Member.optional(new Name("under"), Member.Type.ELEMENT);

  /// No design writes this. Its default is the kit of a bridge that names none, so the solver tries
  /// the type out in the blocks that the proposed bridge will have.
  public static final Member BRIDGE_KIT = Member.optional(Member.kitFile(new Name("bridge_kit")));

  /// The file the solver saves its answer in.
  public static final Member SOLVED = Member.solvedDataFile(new Name("solved"));

  /// The kind's name.
  public static final Name KIND = new Name("lane");

  /// The roles of the lane, which its solver also lays the bridge's type under to try it.
  public static final Role BODY = role("body", SpatialClass.BODY);

  /// The deck.
  public static final Role DECK = role("deck", SpatialClass.SURFACE);

  /// A parapet, which no lane has.
  public static final Role EDGE = role("edge", SpatialClass.EDGE);

  /// A lamp, which no lane has.
  public static final Role FIXTURE = role("fixture", SpatialClass.FIXTURE);

  @Override
  public void register(Registry registry) {
    declare(registry, "body", BODY);
    declare(registry, "deck", DECK);
    declare(registry, "edge", EDGE);
    declare(registry, "fixture", FIXTURE);
    registry.elementKind(
        new ElementKind(
                KIND,
                List.of(
                    LINE, RADIUS, WIDTH, OVER, UNDER, BRIDGE_KIT, StructureMembers.KEEP, SOLVED),
                List.of(),
                List.of(new Read.OfDigest(OVER.name())),
                new Deck())
            .withPresentation(
                new MemberPresentation.Kind(
                    List.of(
                        BRIDGE_KIT.withPresentation(
                            MemberPresentation.builder()
                                .label("Bridge kit")
                                .description("Left out: the kit the proposed bridge will have.")
                                .defaultDataFile(StructureMembers.DEFAULT_KIT)
                                .build())),
                    List.of())));
  }

  private static Role role(String name, SpatialClass spatial) {
    return new Role(new RoleName("lanefixture:" + name), spatial, Scope.UNSCOPED);
  }

  private static void declare(Registry registry, String name, Role role) {
    registry.role(new RoleDeclaration(new Name(name), role.spatialClass(), Scope.UNSCOPED));
  }
}
