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
  /// @param water the heights that were read that hold water
  /// @param built the heights that were read that hold something built that the site did not build
  /// @param trees the heights that were read that hold a part of a tree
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

  /// A column as it was asked for.
  private record Read(long x, long z, long from, long down) {}

  private final Map<Read, Column> read = new HashMap<>();

  SupportColumns(SupportWorld world) {
    this.world = world;
  }

  /// The column at x and z, from a height down to its bearing.
  ///
  /// @throws Uncaptured when a cell on the way was not captured
  Column below(long x, long z, long from) {
    return below(x, z, from, from);
  }

  /// The column at x and z, from a height down to its bearing, and on to `down` where that lies
  /// under it. A support that goes below a column's bearing replaces what is there.
  ///
  /// @throws Uncaptured when a cell on the way was not captured
  Column below(long x, long z, long from, long down) {
    return read.computeIfAbsent(new Read(x, z, from, down), this::read);
  }

  private Column read(Read from) {
    var water = new ArrayList<Long>();
    var built = new ArrayList<Long>();
    var trees = new ArrayList<Long>();
    int rock = 0;
    OptionalLong bearing = OptionalLong.empty();
    for (long y = from.from(); y > from.from() - DEEPEST; y--) {
      if (bearing.isPresent() && y < from.down()) {
        break;
      }
      var at = new Position(from.x(), y, from.z());
      BlockState state = world.block(at).orElseThrow(() -> new Uncaptured(at));
      boolean owned = world.owned(at);

      rock = !owned && world.bears(at) ? rock + 1 : 0;
      if (rock == BEARING_DEEP && bearing.isEmpty()) {
        bearing = OptionalLong.of(y + BEARING_DEEP - 1);
        if (y < from.down()) {
          break;
        }
      }

      note(at, state, water, built, trees);
    }
    return new Column(bearing, water, built, trees);
  }

  /// Adds what one cell holds to the list it belongs in.
  private void note(
      Position at, BlockState state, List<Long> water, List<Long> built, List<Long> trees) {
    if (SupportBlocks.AIR.contains(state.block())) {
      return;
    }
    boolean natural = world.natural(at);
    // A waterlogged block that somebody built is something built, not water.
    if (SupportBlocks.WATER.contains(state.block()) || natural && SupportBlocks.holdsWater(state)) {
      water.add(at.y());
    } else if (!natural && !world.owned(at)) {
      built.add(at.y());
    }
    if (natural && SupportBlocks.tree(state)) {
      trees.add(at.y());
    }
  }
}
