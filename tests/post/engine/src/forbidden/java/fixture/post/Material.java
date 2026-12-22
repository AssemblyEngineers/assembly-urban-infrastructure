package fixture.post;

import java.util.Map;
import org.assemblyengine.extension.api.space.BlockState;

/// The block a post is made of, in the build of the fixture that the loader must refuse. It picks
/// the block from a clock, which the allow-list bars because two plans of one design would differ.
final class Material {
  private Material() {}

  static BlockState block() {
    String block = System.nanoTime() % 2 == 0 ? "minecraft:stone" : "minecraft:dirt";
    return new BlockState(block, Map.of());
  }
}
