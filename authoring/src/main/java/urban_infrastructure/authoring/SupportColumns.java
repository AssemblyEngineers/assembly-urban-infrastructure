package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The columns of a world, each read from a height down to what bears there.
final class SupportColumns {
  /// The most blocks a column is read down before it counts as bearing nothing. No world is higher.
  static final int DEEPEST = 4096;

  /// The blocks of rock, one under the other, that make the ground bear.
  private static final int BEARING_DEEP = 3;

  /// One column from a height down.
  ///
  /// @param bearing the height of the highest block that bears, empty when nothing does
  /// @param water the heights above the bearing that hold water
  /// @param built the heights above the bearing that hold something built that the site did not
  ///   build
  /// @param trees the heights above the bearing that hold a part of a tree
  record Column(OptionalLong bearing, List<Long> water, List<Long> built, List<Long> trees) {}

  /// A cell that the world does not hold.
  static final class Uncaptured extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final transient Position at;

    private Uncaptured(Position at) {
      super("the cell " + at + " was not captured");
      this.at = at;
    }

    Position at() {
      return at;
    }
  }

  private final SupportWorld world;

  /// What was read, by the column's x and z with the height it was read from as y.
  private final Map<Position, Column> read = new HashMap<>();

  SupportColumns(SupportWorld world) {
    this.world = world;
  }

  /// The column at x and z, from a height down to its bearing.
  ///
  /// @throws Uncaptured when a cell on the way was not captured
  Column below(long x, long z, long from) {
    return read.computeIfAbsent(new Position(x, from, z), this::read);
  }

  private Column read(Position from) {
    var water = new ArrayList<Long>();
    var built = new ArrayList<Long>();
    var trees = new ArrayList<Long>();
    int rock = 0;
    for (long y = from.y(); y > from.y() - DEEPEST; y--) {
      var at = new Position(from.x(), y, from.z());
      BlockState state = world.block(at).orElseThrow(() -> new Uncaptured(at));
      boolean owned = world.owned(at);

      rock = !owned && world.bears(at) ? rock + 1 : 0;
      if (rock == BEARING_DEEP) {
        return new Column(OptionalLong.of(y + BEARING_DEEP - 1), water, built, trees);
      }

      if (SupportBlocks.AIR.contains(state.block())) {
        continue;
      }
      boolean natural = world.natural(at);
      // A waterlogged block that somebody built is something built, not water.
      if (SupportBlocks.WATER.contains(state.block())
          || natural && SupportBlocks.holdsWater(state)) {
        water.add(y);
      } else if (!natural && !owned) {
        built.add(y);
      }
      if (natural && SupportBlocks.tree(state)) {
        trees.add(y);
      }
    }
    return new Column(OptionalLong.empty(), water, built, trees);
  }
}
