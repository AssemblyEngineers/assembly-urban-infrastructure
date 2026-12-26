package fixture.road.authoring;

import earthworks.authoring.NaturalGround;
import java.util.OptionalLong;
import java.util.Set;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// The captured ground under a road.
///
/// @param world the stored snapshot
/// @param bounds the site
/// @param subject the member a stop names
/// @param found what the road has found under its stations before
/// @param fill the farthest the ground may lie below the deck's underside for a station to stand on
///   it
record Ground(SnapshotWorld world, Box bounds, StopSubject subject, FoundGround found, long fill) {
  /// What a road that writes no `fill` stands on.
  static final long FILL = 2;

  /// The farthest the ground may rise above the deck's surface for a station to stand on it.
  private static final long ABOVE = 8;

  /// The rock and soil that count as ground. Vegetation, water and built blocks are passed over,
  /// the road's own deck among them.
  private static final Set<String> NATURAL =
      Set.of(
          "minecraft:stone",
          "minecraft:andesite",
          "minecraft:granite",
          "minecraft:diorite",
          "minecraft:deepslate",
          "minecraft:tuff",
          "minecraft:calcite",
          "minecraft:sandstone",
          "minecraft:red_sandstone",
          "minecraft:grass_block",
          "minecraft:dirt",
          "minecraft:coarse_dirt",
          "minecraft:rooted_dirt",
          "minecraft:podzol",
          "minecraft:mycelium",
          "minecraft:gravel",
          "minecraft:sand",
          "minecraft:red_sand",
          "minecraft:clay",
          "minecraft:mud");

  /// Whether a block was there for the road to take: air, water, ground or a plant.
  static boolean replaceable(String block) {
    return NATURAL.contains(block)
        || NaturalGround.vegetation().contains(block)
        || block.equals("minecraft:air")
        || block.equals("minecraft:cave_air")
        || block.equals("minecraft:water");
  }

  /// Whether a station stands on the ground: the top of the ground under the center of the deck is
  /// at most `fill` cells below the deck and at most eight blocks above it. The top is the one that
  /// was found there first, where the road has held the column.
  boolean carries(Position station) {
    OptionalLong top = found.top(station.x(), station.z(), () -> top(station.x(), station.z()));
    return top.isPresent()
        && top.getAsLong() >= station.y() - 1 - fill
        && top.getAsLong() <= station.y() + ABOVE;
  }

  private OptionalLong top(long x, long z) {
    for (long y = bounds.max().y(); y >= bounds.min().y(); y--) {
      if (NATURAL.contains(block(x, y, z))) {
        return OptionalLong.of(y);
      }
    }
    return OptionalLong.empty();
  }

  /// Reads the whole state, so that a saved solution goes stale when the cell changes.
  private String block(long x, long y, long z) {
    try {
      return world.blockState(Math.toIntExact(x), Math.toIntExact(y), Math.toIntExact(z)).block();
    } catch (IllegalStateException unknown) {
      var column = new Box(new Position(x, bounds.min().y(), z), new Position(x, y, z));
      throw new Refusal("There is no captured ground at " + x + ", " + z + ".", column, subject);
    }
  }
}
