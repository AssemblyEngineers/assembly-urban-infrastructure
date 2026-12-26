package fixture.pennant;

import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.Component;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.PartKind;
import org.assemblyengine.extension.api.Registry;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.RoleDeclaration;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.PartLowerer;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// Registers the part kind `pennant`: one block that stands for a pennant at each place of a slot.
/// The design binds it with `on` and `slot`, which the Engine gives every part kind, so nothing
/// here knows what a bridge is.
public final class Engine implements Component {
  @Override
  public void register(Registry registry) {
    Role staff =
        registry.role(
            new RoleDeclaration(new Name("pennant"), SpatialClass.FIXTURE, Scope.UNSCOPED));
    registry.partKind(new PartKind(new Name("pennant"), List.of(), new Staff(staff)));
  }

  private static final class Staff implements PartLowerer {
    private final Role role;

    Staff(Role role) {
      this.role = role;
    }

    @Override
    public Map<Position, Part> lower(Element pennant) {
      var stone = new BlockState("minecraft:polished_andesite", Map.of());
      // A parapet fills the place itself, so the pennant stands one over it.
      return Map.of(new Position(0, 1, 0), Part.of(role, "staff", stone));
    }
  }
}
