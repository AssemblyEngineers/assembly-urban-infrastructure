package urban_infrastructure.authoring.copy;

import java.util.Map;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// Scenes of built blocks for the tests, over flat ground with rock under its soil.
final class Scenes {
  static final BlockState STONE = block("stone_bricks");
  static final BlockState SLAB = block("smooth_stone");
  static final BlockState WALL = block("stone_brick_wall");
  static final BlockState DARK = block("polished_deepslate");

  private final Map<Position, BlockState> built = new TreeMap<>(Scene::compare);

  /// The height of the grass, over two blocks of dirt and then rock.
  private final long ground;

  Scenes(long ground) {
    this.ground = ground;
  }

  static BlockState block(String name) {
    return new BlockState("minecraft:" + name, Map.of());
  }

  Scenes set(long x, long y, long z, BlockState state) {
    built.put(new Position(x, y, z), state);
    return this;
  }

  Scenes fill(long x, long toX, long y, long toY, long z, long toZ, BlockState state) {
    for (long i = x; i <= toX; i++) {
      for (long k = z; k <= toZ; k++) {
        for (long j = y; j <= toY; j++) {
          set(i, j, k, state);
        }
      }
    }
    return this;
  }

  /// A level deck along x, its surface at `y` and `half` blocks to each side of `z`, with a parapet
  /// on each edge.
  Scenes deck(long x, long toX, long y, long z, long half) {
    fill(x, toX, y, y, z - half, z + half, SLAB);
    fill(x, toX, y + 1, y + 1, z - half, z - half, WALL);
    return fill(x, toX, y + 1, y + 1, z + half, z + half, WALL);
  }

  Scene scene() {
    var held = Scene.<BlockState>byPosition();
    held.putAll(built);
    return new Scene(held, this::ground, name -> new BlockState(name, Map.of()));
  }

  private Ground ground(Position at) {
    if (built.containsKey(at)) {
      return Ground.BUILT;
    }
    if (at.y() > ground) {
      return Ground.OPEN;
    }
    return at.y() > ground - 3 ? Ground.SOIL : Ground.ROCK;
  }
}
