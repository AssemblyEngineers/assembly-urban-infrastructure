package fixture.post;

import java.util.Map;
import org.assemblyengine.extension.api.space.BlockState;

/// The block a post is made of, in the build of the fixture that the loader accepts.
final class Material {
  private Material() {}

  static BlockState block() {
    return new BlockState("minecraft:stone", Map.of());
  }
}
