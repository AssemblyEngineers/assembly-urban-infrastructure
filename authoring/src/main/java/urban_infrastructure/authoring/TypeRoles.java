package urban_infrastructure.authoring;

import java.util.Objects;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.SpatialClass;

/// The calling component's roles, one for each class of part that a type's forms can hold. The
/// component's lowerer gives the same four to `StructureForms`.
///
/// ```java
/// var roles = new TypeRoles(MyRoles.BODY, MyRoles.SURFACE, MyRoles.EDGE, MyRoles.LAMP);
/// ```
///
/// @param body piers, footings, caps, ribs, braces, linings and walls
/// @param surface the top of a deck the structure builds itself
/// @param edge what stands on that deck: its parapets and curbs
/// @param fixture the single blocks that records of `sections` draw by their role, such as lights
public record TypeRoles(Role body, Role surface, Role edge, Role fixture) {
  /// Checks that each role is of the class of its place.
  public TypeRoles {
    require(body, SpatialClass.BODY);
    require(surface, SpatialClass.SURFACE);
    require(edge, SpatialClass.EDGE);
    require(fixture, SpatialClass.FIXTURE);
  }

  private static void require(Role role, SpatialClass spatial) {
    Objects.requireNonNull(role, "a type's layout needs all four roles");
    if (role.spatialClass() != spatial) {
      throw new IllegalArgumentException(
          role.name().text() + " is not a role of class " + spatial.text());
    }
  }
}
