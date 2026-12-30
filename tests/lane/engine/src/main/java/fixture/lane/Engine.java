package fixture.lane;

import java.util.List;
import org.assemblyengine.extension.api.Component;
import org.assemblyengine.extension.api.Element;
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

  /// The prospective bridge's boxes, distinct from the trial lane's own keep boxes.
  public static final Member BRIDGE_KEEP =
      Member.optional(Member.records(new Name("bridge_keep"), StructureMembers.BOX));

  /// The bridges the caller knows about, including any neighbor.
  public static final Member BRIDGES = Member.optional(Member.elements(new Name("bridges")));

  /// The existing bridge whose supports the lane tries again.
  public static final Member CANDIDATE =
      Member.optional(new Name("candidate"), Member.Type.ELEMENT);

  /// A solved bridge beside the trial, whose blocks the caller supplies.
  public static final Member BESIDE = Member.optional(new Name("beside"), Member.Type.ELEMENT);

  /// The file the solver saves its answer in.
  public static final Member SOLVED = Member.solvedDataFile(new Name("solved"));

  /// The kind's name.
  public static final Name KIND = new Name("lane");

  /// The same deck with a solver that only tries a prospective bridge.
  public static final Name TRIAL = new Name("support_trial");

  /// A second kind for a solver that checks prospective structures at known stations.
  public static final Name TUNNEL_TRIAL = new Name("trial_lane");

  /// The kit to try.
  public static final Member TUNNEL_KIT = Member.kitFile(new Name("tunnel_kit"));

  /// An existing lane overhead.
  public static final Member CROSSING = Member.optional(new Name("crossing"), Member.Type.ELEMENT);

  /// Whether the fixture knows that the element overhead has no formation.
  public static final Member CROSSING_GROUND =
      Member.optional(Member.choice(new Name("crossing_ground"), "none", "unknown"));

  /// Whether to add a bridge or a second tunnel after the first tunnel.
  public static final Member JOIN =
      Member.optional(Member.choice(new Name("join"), "none", "bridge", "tunnel"));

  /// A caller that reads a solved host through its own roles.
  public static final Name PROBE = new Name("host_probe");

  /// The host whose solved blocks the caller reads.
  public static final Member SOURCE = new Member(new Name("source"), Member.Type.ELEMENT);

  /// Whether the caller supplies an envelope role.
  public static final Member OMIT_ENVELOPE =
      Member.optional(Member.choice(new Name("omit_envelope"), "no", "yes"));

  /// The roles of the lane, which its solver also lays the bridge's type under to try it.
  public static final Role BODY = role("body", SpatialClass.BODY);

  /// The deck.
  public static final Role DECK = role("deck", SpatialClass.SURFACE);

  /// A parapet, which no lane has.
  public static final Role EDGE = role("edge", SpatialClass.EDGE);

  /// A lamp, which no lane has.
  public static final Role FIXTURE = role("fixture", SpatialClass.FIXTURE);

  /// A painted marking.
  public static final Role OVERLAY = role("overlay", SpatialClass.OVERLAY);

  /// Ground returned by a moved host.
  public static final Role GROUND = role("ground", SpatialClass.EARTH);

  /// The open water of a waterway.
  public static final Role WATERWAY =
      new Role(new RoleName("lanefixture:waterway"), SpatialClass.ENVELOPE, Scope.UNSCOPED, true);

  /// The trial with a neighbor also saves that element's digest.
  public static byte trialVersion(Element lane) {
    return lane.has(BESIDE.name()) ? (byte) 4 : (byte) 3;
  }

  @Override
  public void register(Registry registry) {
    declare(registry, "body", BODY);
    declare(registry, "deck", DECK);
    declare(registry, "edge", EDGE);
    declare(registry, "fixture", FIXTURE);
    declare(registry, "overlay", OVERLAY);
    declare(registry, "ground", GROUND);
    declare(registry, "waterway", WATERWAY);
    registry.elementKind(
        new ElementKind(
            PROBE,
            List.of(SOURCE, OMIT_ENVELOPE, SOLVED),
            List.of(),
            List.of(new Read.OfDigest(SOURCE.name())),
            new HostProbe()));
    registry.elementKind(lane(KIND, List.of(new Read.OfDigest(OVER.name()))));
    registry.elementKind(
        new ElementKind(
            TUNNEL_TRIAL,
            List.of(
                LINE,
                RADIUS,
                WIDTH,
                OVER,
                UNDER,
                BRIDGE_KIT,
                TUNNEL_KIT,
                CROSSING,
                CROSSING_GROUND,
                JOIN,
                SOLVED),
            List.of(),
            List.of(
                new Read.OfDigest(OVER.name()),
                new Read.OfDigest(UNDER.name()),
                new Read.OfDigest(CROSSING.name())),
            new TrialDeck()));
    registry.elementKind(
        lane(
            TRIAL,
            List.of(
                new Read.OfDigest(OVER.name()),
                new Read.OfDigest(UNDER.name()),
                new Read.OfDigest(BESIDE.name()))));
  }

  /// Both kinds use the same deck and kit. Only the trial supplies the bridge’s own boxes.
  private static ElementKind lane(Name kind, List<Read> reads) {
    return new ElementKind(
            kind,
            kind.equals(TRIAL)
                ? List.of(
                    LINE,
                    RADIUS,
                    WIDTH,
                    OVER,
                    UNDER,
                    BRIDGE_KIT,
                    StructureMembers.KEEP,
                    BRIDGE_KEEP,
                    BRIDGES,
                    CANDIDATE,
                    BESIDE,
                    SOLVED)
                : List.of(
                    LINE, RADIUS, WIDTH, OVER, UNDER, BRIDGE_KIT, StructureMembers.KEEP, SOLVED),
            List.of(),
            reads,
            new Deck(kind.equals(TRIAL)))
        .withPresentation(
            new MemberPresentation.Kind(
                List.of(
                    BRIDGE_KIT.withPresentation(
                        MemberPresentation.builder()
                            .label("Bridge kit")
                            .description("Left out: the kit the proposed bridge will have.")
                            .defaultDataFile(StructureMembers.DEFAULT_KIT)
                            .build())),
                List.of()));
  }

  private static Role role(String name, SpatialClass spatial) {
    return new Role(new RoleName("lanefixture:" + name), spatial, Scope.UNSCOPED);
  }

  private static void declare(Registry registry, String name, Role role) {
    registry.role(
        new RoleDeclaration(
            new Name(name), role.spatialClass(), Scope.UNSCOPED, role.runningWater()));
  }
}
