package urban_infrastructure.authoring;

import java.util.Objects;
import java.util.Optional;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.SpatialClass;

/// The calling component's four layout roles, as its lowerer gives them to `StructureForms`. A
/// support trial can also read markings through the caller's overlay role.
///
/// ```java
/// var roles = new TypeRoles(MyRoles.BODY, MyRoles.SURFACE, MyRoles.EDGE, MyRoles.LAMP);
/// ```
///
/// @param body piers, footings, caps, ribs, braces, linings and walls
/// @param surface the top of a deck the structure builds itself
/// @param edge what stands on that deck: its parapets and curbs
/// @param fixture a role of class fixture, which no part of a layout takes
/// @param overlay the caller's role for markings in a solved file read by a support trial
public record TypeRoles(Role body, Role surface, Role edge, Role fixture, Optional<Role> overlay) {
  /// Give the four layout roles alone. A trial refuses a file that needs an overlay role.
  public TypeRoles(Role body, Role surface, Role edge, Role fixture) {
    this(body, surface, edge, fixture, Optional.empty());
  }

  /// Include the role for overlays when reading a crossing or neighbor.
  public TypeRoles(Role body, Role surface, Role edge, Role fixture, Role overlay) {
    this(body, surface, edge, fixture, Optional.of(overlay));
  }

  /// Checks that each role is of the class of its place.
  public TypeRoles {
    require(body, SpatialClass.BODY);
    require(surface, SpatialClass.SURFACE);
    require(edge, SpatialClass.EDGE);
    require(fixture, SpatialClass.FIXTURE);
    Objects.requireNonNull(overlay, "give an overlay role or an empty optional");
    overlay.ifPresent(role -> require(role, SpatialClass.OVERLAY));
  }

  private static void require(Role role, SpatialClass spatial) {
    Objects.requireNonNull(role, "a type's layout needs all four roles");
    if (role.spatialClass() != spatial) {
      throw new IllegalArgumentException(
          role.name().text() + " is not a role of class " + spatial.text());
    }
  }
}
