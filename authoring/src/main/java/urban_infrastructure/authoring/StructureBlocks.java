package urban_infrastructure.authoring;

import java.util.List;
import java.util.Optional;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// The cells and blocks that the solve of a structure reads, and how a reason names them.
final class StructureBlocks {
  /// The lowest height of an overworld. The API gives a solver no way to ask for the world's.
  static final long WORLD_BOTTOM = -64;

  private StructureBlocks() {}

  /// The block at a cell of a world, empty when it does not hold the cell.
  static Optional<BlockState> block(SnapshotWorld world, Position at) {
    try {
      return Optional.of(
          world.blockState(
              Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z())));
    } catch (IllegalStateException uncaptured) {
      return Optional.empty();
    }
  }

  /// The water under a height of a column with only air between.
  ///
  /// @param lowest the height to look under
  /// @param bottom the lowest height that is read
  static Optional<Position> waterUnder(
      SnapshotWorld world, Position column, long lowest, long bottom) {
    for (long y = lowest - 1; y >= bottom; y--) {
      var at = new Position(column.x(), y, column.z());
      Optional<BlockState> block = block(world, at);
      if (block.isEmpty() || !SupportBlocks.AIR.contains(block.get().block())) {
        return block.filter(SupportBlocks::holdsWater).map(_ -> at);
      }
    }
    return Optional.empty();
  }

  /// The smallest box that holds some cells.
  static Box around(List<Position> cells) {
    Position min = cells.getFirst();
    Position max = cells.getFirst();
    for (Position at : cells) {
      min =
          new Position(
              Math.min(min.x(), at.x()), Math.min(min.y(), at.y()), Math.min(min.z(), at.z()));
      max =
          new Position(
              Math.max(max.x(), at.x()), Math.max(max.y(), at.y()), Math.max(max.z(), at.z()));
    }
    return new Box(min, max);
  }

  /// What a summary adds where blocks that are not the element's own would lose what holds them in
  /// the plan of a solve: how many there are and where the first one is. Empty where there is none.
  /// A solve cannot tell what other elements will hold, so it says no more.
  ///
  /// @param cells the cells of those blocks, in the order that says which is first
  static String unsupported(SnapshotWorld world, List<Position> cells) {
    if (cells.isEmpty()) {
      return "";
    }
    Position at = cells.getFirst();
    String first = block(world, at).orElseThrow().block() + " at " + told(at);
    if (cells.size() == 1) {
      return " 1 block that is not its own would lose what holds it here, the "
          + first
          + ". The plan judges it.";
    }
    return " "
        + cells.size()
        + " blocks that are not its own would lose what holds them here, the first the "
        + first
        + ". The plan judges them.";
  }

  /// What a summary adds where logs of the element's own stay in the trunk of a felled tree, for an
  /// earthwork that fits it to find there. Empty where there is none.
  ///
  /// @param cells the cells of those logs, in the order that says which is first
  static String kept(SnapshotWorld world, List<Position> cells) {
    if (cells.isEmpty()) {
      return "";
    }
    Position at = cells.getFirst();
    String first = block(world, at).orElseThrow().block() + " at " + told(at);
    String where = " in the trunk of a felled tree, which an earthwork may put back, ";
    return cells.size() == 1
        ? " 1 block of its own stays" + where + "the " + first + "."
        : " " + cells.size() + " blocks of its own stay" + where + "the first the " + first + ".";
  }

  /// A cell as a reason names it.
  static String told(Position at) {
    return "[" + at.x() + ", " + at.y() + ", " + at.z() + "]";
  }
}
