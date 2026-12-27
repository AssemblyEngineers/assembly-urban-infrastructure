package urban_infrastructure.authoring;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The plants of two blocks, one over the other. A structure that covers one of them takes the
/// other too, since a plan neither takes half of such a plant nor gives half of one back. The half
/// that stood in water becomes a water source, and the other one air.
///
/// The plants are told by the ground as it was before the structure, which names a plant without
/// its properties, so a half is the neighbor above or below of the same name.
final class TwoBlockPlants {
  /// Those that are always water.
  private static final String TALL_SEAGRASS = "minecraft:tall_seagrass";

  /// Those that grow on dry ground, which the tree clearing takes whole. Earthworks allows one half
  /// of them to be written where it is told that the structure replaces them.
  static final Set<String> DRY =
      Collections.unmodifiableSet(
          new TreeSet<>(
              List.of(
                  "minecraft:tall_grass",
                  "minecraft:large_fern",
                  "minecraft:sunflower",
                  "minecraft:lilac",
                  "minecraft:rose_bush",
                  "minecraft:peony",
                  "minecraft:pitcher_plant",
                  "minecraft:small_dripleaf")));

  private TwoBlockPlants() {}

  /// Whether a block is one half of such a plant.
  static boolean is(String block) {
    return block.equals(TALL_SEAGRASS) || DRY.contains(block);
  }

  /// The cells that hold the other half of a plant that the structure covers one half of.
  ///
  /// @param set the cells that the structure sets
  static Set<Position> otherHalves(StructureContext context, Set<Position> set) {
    var halves = new HashSet<Position>();
    for (Position at : set) {
      for (Position other : partners(context, at)) {
        if (!set.contains(other) && !context.carried().contains(other)) {
          halves.add(other);
        }
      }
    }
    return halves;
  }

  /// The cells just over some cells that hold the upper half of a dry plant whose lower half is in
  /// one of them. A structure that keeps the one cell empty takes the other too.
  static List<Position> upperHalves(SnapshotWorld world, Collection<Position> cells) {
    Set<Position> taken = new HashSet<>(cells);
    return cells.stream()
        .map(at -> new Position(at.x(), at.y() + 1, at.z()))
        .filter(over -> !taken.contains(over) && upperHalf(world, over))
        .toList();
  }

  private static boolean upperHalf(SnapshotWorld world, Position at) {
    Position under = new Position(at.x(), at.y() - 1, at.z());
    Optional<String> plant =
        StructureBlocks.block(world, at).map(BlockState::block).filter(DRY::contains);
    return plant.isPresent()
        && StructureBlocks.block(world, under).map(BlockState::block).equals(plant);
  }

  /// Both cells of each plant that has a half in one of some cells.
  static List<Position> wholePlants(StructureContext context, List<Position> halves) {
    return halves.stream()
        .flatMap(at -> Stream.concat(Stream.of(at), partners(context, at).stream()))
        .toList();
  }

  /// Whether a cell holds water, or the half of a plant whose other half does. The tree clearing
  /// refuses a plant that stands in water, so the structure offers it no such cell: what it covers
  /// it builds over, as water.
  static boolean wet(StructureContext context, Position at) {
    return holdsWater(context, at)
        || partners(context, at).stream().anyMatch(other -> holdsWater(context, other));
  }

  /// The cell of the other half of the plant at a cell, or none.
  private static List<Position> partners(StructureContext context, Position at) {
    String plant = before(context, at);
    if (!is(plant)) {
      return List.of();
    }
    return List.of(
            new Position(at.x(), at.y() - 1, at.z()), new Position(at.x(), at.y() + 1, at.z()))
        .stream()
        .filter(other -> before(context, other).equals(plant))
        .toList();
  }

  /// Whether the block at a cell holds water. A half that does leaves water and not air, and the
  /// water that a structure wrote there holds it again at the next solve.
  static boolean holdsWater(StructureContext context, Position at) {
    return context.captured(at).filter(SupportBlocks::holdsWater).isPresent();
  }

  private static String before(StructureContext context, Position at) {
    return context.block(at).map(BlockState::block).orElse("");
  }
}
