package urban_infrastructure.authoring;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The plants of two blocks, one over the other. A bridge that covers one of them takes the other
/// too, since a plan neither takes half of such a plant nor gives half of one back. The half that
/// stood in water becomes a water source, and the other one air.
///
/// The plants are told by the ground as it was before the bridge, which names a plant without its
/// properties, so a half is the neighbor above or below of the same name.
final class TwoBlockPlants {
  /// Those that are always water.
  private static final String TALL_SEAGRASS = "minecraft:tall_seagrass";

  /// Those that grow on dry ground, which the tree clearing takes whole. Earthworks allows one half
  /// of them to be written where it is told that the structure replaces them.
  static final Set<String> DRY =
      Set.of(
          "minecraft:tall_grass",
          "minecraft:large_fern",
          "minecraft:sunflower",
          "minecraft:lilac",
          "minecraft:rose_bush",
          "minecraft:peony",
          "minecraft:pitcher_plant",
          "minecraft:small_dripleaf");

  private TwoBlockPlants() {}

  /// The cells that hold the other half of a plant that the bridge covers one half of.
  ///
  /// @param set the cells that the bridge sets
  static Set<Position> otherHalves(BridgeDesign design, Set<Position> set) {
    var halves = new HashSet<Position>();
    for (Position at : set) {
      for (Position other : partners(design, at)) {
        if (!set.contains(other) && !design.carried().contains(other)) {
          halves.add(other);
        }
      }
    }
    return halves;
  }

  /// Whether a cell holds water, or the half of a plant whose other half does. The tree clearing
  /// refuses a plant that stands in water, so the bridge offers it no such cell: what it covers it
  /// builds over, as water.
  static boolean wet(BridgeDesign design, Position at) {
    return holdsWater(design, at)
        || partners(design, at).stream().anyMatch(other -> holdsWater(design, other));
  }

  /// Whether the half at a cell stood in water, so that water and not air takes its place.
  static boolean stoodInWater(BridgeDesign design, Position at) {
    return before(design, at).equals(TALL_SEAGRASS)
        || holdsWater(design, at)
        || List.of(
                new Position(at.x() - 1, at.y(), at.z()),
                new Position(at.x() + 1, at.y(), at.z()),
                new Position(at.x(), at.y(), at.z() - 1),
                new Position(at.x(), at.y(), at.z() + 1))
            .stream()
            .anyMatch(beside ->
                BridgeCheck.block(design, beside).filter(SupportBlocks::holdsWater).isPresent());
  }

  /// The cell of the other half of the plant at a cell, or none.
  private static List<Position> partners(BridgeDesign design, Position at) {
    String plant = before(design, at);
    if (!plant.equals(TALL_SEAGRASS) && !DRY.contains(plant)) {
      return List.of();
    }
    return List.of(
            new Position(at.x(), at.y() - 1, at.z()), new Position(at.x(), at.y() + 1, at.z()))
        .stream()
        .filter(other -> before(design, other).equals(plant))
        .toList();
  }

  private static boolean holdsWater(BridgeDesign design, Position at) {
    return BridgeCheck.block(design.problem().world(), at)
        .filter(SupportBlocks::holdsWater)
        .isPresent();
  }

  private static String before(BridgeDesign design, Position at) {
    return BridgeCheck.block(design, at).map(BlockState::block).orElse("");
  }
}
