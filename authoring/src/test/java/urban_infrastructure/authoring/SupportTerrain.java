package urban_infrastructure.authoring;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongBinaryOperator;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// Ground for a test of the supports: grass on two blocks of dirt on stone, under air, with any
/// cell set to another block. Stone bears.
final class SupportTerrain implements SupportWorld {
  private static final Set<String> NATURAL =
      Set.of(
          "bedrock",
          "stone",
          "dirt",
          "grass_block",
          "gravel",
          "water",
          "kelp",
          "seagrass",
          "bubble_column",
          "oak_log",
          "oak_leaves",
          "vine");

  private final Map<Position, String> set = new HashMap<>();
  final Set<Position> own = new HashSet<>();
  final Set<Position> waterlogged = new HashSet<>();
  Predicate<Position> uncaptured = _ -> false;

  /// The height of the grass in a column.
  private final LongBinaryOperator surface;

  /// How many blocks of grass and dirt lie on the stone.
  long soil = 3;

  SupportTerrain(LongBinaryOperator surface) {
    this.surface = surface;
  }

  /// Flat ground with its grass at a height, so that its bearing is 3 blocks lower.
  static SupportTerrain flat(long height) {
    return new SupportTerrain((_, _) -> height);
  }

  SupportTerrain fill(long x0, long x1, long y0, long y1, long z0, long z1, String block) {
    for (long x = x0; x <= x1; x++) {
      for (long y = y0; y <= y1; y++) {
        for (long z = z0; z <= z1; z++) {
          set.put(new Position(x, y, z), block);
        }
      }
    }
    return this;
  }

  /// The height of the highest block of stone in a column of ground without soil.
  long bearingAt(long x, long z) {
    return surface.applyAsLong(x, z) - soil;
  }

  private String name(Position at) {
    String placed = set.get(at);
    if (placed != null) {
      return placed;
    }
    long top = surface.applyAsLong(at.x(), at.z());
    if (at.y() > top) {
      return "air";
    }
    if (at.y() > top - soil) {
      return at.y() == top ? "grass_block" : "dirt";
    }
    return "stone";
  }

  @Override
  public Optional<BlockState> block(Position at) {
    if (uncaptured.test(at)) {
      return Optional.empty();
    }
    String name = name(at);
    Map<String, String> properties =
        waterlogged.contains(at) ? Map.of("waterlogged", "true") : Map.of();
    return Optional.of(new BlockState("minecraft:" + name, properties));
  }

  @Override
  public boolean bears(Position at) {
    return name(at).equals("stone");
  }

  @Override
  public boolean natural(Position at) {
    return NATURAL.contains(name(at));
  }

  @Override
  public boolean owned(Position at) {
    return own.contains(at);
  }
}
