package urban_infrastructure;

import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.Component;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.MemberPresentation;
import org.assemblyengine.extension.api.MemberPresentation.Declaration;
import org.assemblyengine.extension.api.MemberPresentation.Group;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Registry;
import org.assemblyengine.extension.api.SettingsDeclaration;
import org.assemblyengine.extension.api.TakeOutDeclaration;

/// The entry the Engine loads for Urban Infrastructure. It registers the site settings, the kinds
/// of structure type and the kinds `bridge`, `wall`, `fixtures`, `tunnel`, `lock`, `culvert`,
/// `weir` and `conduit`.
public final class Engine implements Component {
  /// Makes the entry, which holds nothing.
  public Engine() {}

  /// The blocks that stay clear over a road where a site sets no `clear_over_road`.
  public static final long CLEAR_OVER_ROAD = 4;

  private static final Name CLEARANCES = new Name("clearances");

  @Override
  public void register(Registry registry) {
    registry.settings(settings());
    registry.elementKind(TypeKinds.bridge());
    registry.elementKind(TypeKinds.wall());
    registry.elementKind(TypeKinds.tunnel());
    registry.elementKind(LockType.kind());
    registry.elementKind(CulvertType.kind());
    registry.elementKind(WeirType.kind());
    // Before the kinds, which place their parts in these roles.
    StructureRoles.register(registry);
    Bridge.register(registry);
    Wall.register(registry);
    Fixtures.register(registry);
    Tunnel.register(registry);
    Conduit.register(registry);
    Lock.register(registry);
    Culvert.register(registry);
    Weir.register(registry);
    registry.takeOut(takeOut());
  }

  /// Keeps the element of a structure that still stands from being deleted, which would leave its
  /// blocks in the world with nothing to take them out by. The ground role is not listed: it holds
  /// the ground that a solve gives back, which is no part of a structure.
  private static TakeOutDeclaration takeOut() {
    return new TakeOutDeclaration(
        StructureMembers.REMOVE.name(),
        "yes",
        List.of(
            StructureRoles.BODY,
            StructureRoles.SURFACE,
            StructureRoles.EDGE,
            StructureRoles.OVERLAY,
            StructureRoles.FIXTURE,
            StructureRoles.WATERWAY));
  }

  /// Declares the room a structure leaves over what it crosses, the same for every structure of a
  /// site.
  private static SettingsDeclaration settings() {
    List<Declaration> declarations =
        List.of(
            clearance(
                "clear_over_road",
                "Clearance over roads",
                "Set how many blocks stay clear over a road, across its full width.",
                CLEAR_OVER_ROAD),
            clearance(
                "clear_over_water",
                "Clearance over water",
                "Set how many blocks stay clear over water, across its full width.",
                6));
    var members = new ArrayList<Member>();
    for (Declaration declaration : declarations) {
      members.add(declaration.member());
    }
    return new SettingsDeclaration(new Name("urban_infrastructure"), members)
        .withPresentation(
            new MemberPresentation.Kind(
                declarations, List.of(new Group(CLEARANCES, "Clearances"))));
  }

  private static Declaration clearance(String name, String label, String description, long blocks) {
    return Member.optional(new Name(name), Member.Type.INTEGER)
        .withPresentation(
            MemberPresentation.builder()
                .label(label)
                .description(description)
                .group(CLEARANCES)
                .unit("blocks")
                .minimum(0)
                .maximum(64)
                .defaultValue(blocks)
                .build());
  }
}
