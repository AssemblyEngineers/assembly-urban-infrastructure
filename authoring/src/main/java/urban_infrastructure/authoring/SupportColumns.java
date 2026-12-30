package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Predicate;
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

  /// Whether firm ground one block deep bears, in place of rock.
  private final boolean ground;

  /// A column as it was asked for.
  ///
  /// @param floor the height a column that ends in the air stops above, or the lowest long
  /// @param open whether the column ends at the bottom of the site, where nothing has to bear
  private record Read(long x, long z, long from, long down, long floor, boolean open) {}

  private final Map<Read, Column> read = new HashMap<>();

  SupportColumns(SupportWorld world) {
    this(world, false);
  }

  /// @param ground whether firm ground bears, as for a support that does not ask for rock
  SupportColumns(SupportWorld world, boolean ground) {
    this.world = world;
    this.ground = ground;
  }

  /// The block at a cell, empty when the cell was not captured.
  Optional<BlockState> block(Position at) {
    return world.block(at);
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
    return read.computeIfAbsent(new Read(x, z, from, down, Long.MIN_VALUE, false), this::read);
  }

  /// The column at x and z of a leg that may end in the air, from a height down to the ground or to
  /// the block at `floor`, which is not read. Without ground above it, its bearing is `floor`.
  ///
  /// @throws Uncaptured when a cell on the way was not captured
  Column above(long x, long z, long from, long floor) {
    return read.computeIfAbsent(new Read(x, z, from, floor, floor, false), this::read);
  }

  /// The column at x and z under a structure, from a height down to the ground, for what stands in
  /// it. Nothing has to bear there, so it ends at the bottom of the site where no ground comes
  /// before.
  ///
  /// @throws Uncaptured when the site does not hold the column
  Column under(long x, long z, long from) {
    return read.computeIfAbsent(new Read(x, z, from, from, Long.MIN_VALUE, true), this::read);
  }

  /// Whether water lies under a block with only air between, fewer than `clear` blocks below it.
  boolean overWater(Position block, long clear) {
    for (long deep = 1; deep <= clear; deep++) {
      var at = new Position(block.x(), block.y() - deep, block.z());
      Optional<BlockState> state = world.block(at);
      if (state.isEmpty() || !SupportBlocks.AIR.contains(state.get().block())) {
        return state.filter(there -> isWater(at, there)).isPresent();
      }
    }
    return false;
  }

  private Column read(Read from) {
    var water = new ArrayList<Long>();
    var built = new ArrayList<Long>();
    var trees = new ArrayList<Long>();
    int rock = 0;
    OptionalLong bearing = OptionalLong.empty();
    int deep = ground ? 1 : BEARING_DEEP;
    for (long y = from.from(); y > Math.max(from.floor(), from.from() - DEEPEST); y--) {
      if (bearing.isPresent() && y < from.down()) {
        break;
      }
      var at = new Position(from.x(), y, from.z());
      Optional<BlockState> held = world.block(at);
      if (held.isEmpty() && from.open() && y < from.from()) {
        break;
      }
      BlockState state = held.orElseThrow(() -> new Uncaptured(at));
      boolean owned = world.owned(at);

      rock = !owned && (ground ? world.firm(at) : world.bears(at)) ? rock + 1 : 0;
      if (rock == deep && bearing.isEmpty()) {
        bearing = OptionalLong.of(y + deep - 1);
        if (y < from.down()) {
          break;
        }
      }

      note(at, state, water, built, trees);
    }
    return new Column(bearing, water, built, trees);
  }

  /// The heights that hold something built in one column, the highest first, from `from` down to
  /// the first natural ground under `low`, or to where the site ends. Of those that no natural
  /// ground lies over, only the ones that `taken` holds are given.
  ///
  /// @param ground whether the block at a cell is natural ground itself
  List<Long> baredDownTo(
      long x, long z, long from, long low, Predicate<Position> ground, Predicate<Position> taken) {
    var bared = new ArrayList<Long>();
    boolean covered = false;
    for (long y = from; y > from - DEEPEST; y--) {
      var at = new Position(x, y, z);
      Optional<BlockState> held = world.block(at);
      if (held.isEmpty()) {
        break;
      }
      if (ground.test(at)) {
        if (y < low) {
          break;
        }
        covered = true;
      }

      var built = new ArrayList<Long>();
      note(at, held.get(), new ArrayList<>(), built, new ArrayList<>());
      if (!built.isEmpty() && (covered || taken.test(at))) {
        bared.add(y);
      }
    }
    return bared;
  }

  /// A waterlogged block that somebody built is something built, not water.
  private boolean isWater(Position at, BlockState state) {
    return SupportBlocks.WATER.contains(state.block())
        || world.natural(at) && SupportBlocks.holdsWater(state);
  }

  /// Adds what one cell holds to the list it belongs in.
  private void note(
      Position at, BlockState state, List<Long> water, List<Long> built, List<Long> trees) {
    if (SupportBlocks.AIR.contains(state.block())) {
      return;
    }
    boolean natural = world.natural(at);
    if (isWater(at, state)) {
      water.add(at.y());
    } else if (!natural && !world.owned(at)) {
      built.add(at.y());
    }
    if (natural && SupportBlocks.tree(state)) {
      trees.add(at.y());
    }
  }
}
