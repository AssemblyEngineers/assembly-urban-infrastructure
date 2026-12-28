package urban_infrastructure;

import java.util.List;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Registry;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.RoleDeclaration;
import org.assemblyengine.extension.api.RoleName;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;

/// The roles that the kinds of this component place their parts in, one for each class of part.
///
/// The Engine lets a component lower roles of its own only, so a kind of structure that another
/// component declares has roles of its own.
public final class StructureRoles {
  /// What carries or encloses.
  public static final Role BODY = role("body", SpatialClass.BODY);

  /// The walked top of a deck.
  public static final Role SURFACE = role("surface", SpatialClass.SURFACE);

  /// The parapets and curbs of a deck.
  public static final Role EDGE = role("edge", SpatialClass.EDGE);

  /// Markings on a deck.
  public static final Role OVERLAY = role("overlay", SpatialClass.OVERLAY);

  /// Lamps and the other parts that stand in slots.
  public static final Role FIXTURE = role("fixture", SpatialClass.FIXTURE);

  /// Ground that a structure puts back where it took it before. It is the only `EARTH` of a
  /// structure and it yields, so an earthwork's own ground wins where the two differ.
  public static final Role GROUND = role("ground", SpatialClass.EARTH);

  /// The air of a waterway, which game water is meant to run through once it is built: a cell of it
  /// is in place while it holds air or flowing water. Source water and a solid block are changes.
  public static final Role WATERWAY =
      new Role(
          new RoleName("urban_infrastructure:waterway"),
          SpatialClass.ENVELOPE,
          Scope.UNSCOPED,
          true);

  /// The roles a solved file of this component's kinds places its parts in.
  public static final List<Role> ALL =
      List.of(BODY, SURFACE, EDGE, OVERLAY, FIXTURE, GROUND, WATERWAY);

  private StructureRoles() {}

  static void register(Registry registry) {
    declare(registry, "body", BODY);
    declare(registry, "surface", SURFACE);
    declare(registry, "edge", EDGE);
    declare(registry, "overlay", OVERLAY);
    declare(registry, "fixture", FIXTURE);
    declare(registry, "ground", GROUND);
    declare(registry, "waterway", WATERWAY);
  }

  private static Role role(String name, SpatialClass spatial) {
    return new Role(new RoleName("urban_infrastructure:" + name), spatial, Scope.UNSCOPED);
  }

  private static void declare(Registry registry, String name, Role role) {
    registry.role(
        new RoleDeclaration(
            new Name(name), role.spatialClass(), Scope.UNSCOPED, role.runningWater()));
  }
}
