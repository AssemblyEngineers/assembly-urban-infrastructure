package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.VanillaTraits;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// What the cells around fixtures hold once the host is built: the world as it was before the
/// fixtures, with the host's blocks in it whether or not they are built yet.
///
/// @param host the blocks the host sets, by their cells
/// @param cleared the cells the host empties
/// @param stranded the cells that would be left with nothing to hold them were what stands in some
///   cells taken, as the Engine judges it
/// @param givesWay whether the block at a cell lets a falling one into its place, as the Engine
///   judges it
/// @param refused takes each cell that a part was held off for the host emptying it
record FixtureWorld(
    SnapshotWorld before,
    NaturalGround ground,
    Map<Position, BlockState> host,
    Set<Position> cleared,
    Function<Set<Position>, List<Position>> stranded,
    Predicate<Position> givesWay,
    Set<Position> refused) {
  /// What a cell holds. A part may take air, a plant or natural ground, and nothing else.
  enum Holds {
    AIR,
    PLANT,
    GROUND,
    WATER,
    TREE,
    BUILT
  }

  /// A cell that the host empties is the host's, like one it sets: its plan says what the cell
  /// holds, so a second element cannot use it.
  Holds holds(Position at) {
    if (host.containsKey(at)) {
      return Holds.BUILT;
    }
    if (cleared.contains(at)) {
      refused.add(at);
      return Holds.BUILT;
    }
    Optional<BlockState> block = block(at);
    if (block.isEmpty()) {
      return Holds.BUILT;
    }
    BlockState state = block.get();
    if (SupportBlocks.AIR.contains(state.block())) {
      return Holds.AIR;
    }
    if (SupportBlocks.holdsWater(state)) {
      return Holds.WATER;
    }
    NaturalGround.Kind kind = ground.kindOf(state);
    if (kind == NaturalGround.Kind.ROCK || kind == NaturalGround.Kind.SOIL) {
      return Holds.GROUND;
    }
    if (VanillaTraits.foliage().contains(state.block())) {
      return Holds.PLANT;
    }
    return kind == NaturalGround.Kind.VEGETATION ? Holds.TREE : Holds.BUILT;
  }

  /// Whether a cell is water itself, not a block that only holds it.
  boolean water(Position at) {
    return holds(at) == Holds.WATER
        && block(at).filter(there -> SupportBlocks.WATER.contains(there.block())).isPresent();
  }

  /// The block at a cell before the fixtures, empty when the snapshot does not hold it.
  Optional<BlockState> block(Position at) {
    return StructureBlocks.block(before, at);
  }

  /// Whether a part's lowest block, `foot`, can stand on the block at the cell under it: one that
  /// [carries][FixtureFooting] it, with something under it where it [falls][FixtureFooting#falls],
  /// and, for a block of the world that is not listed there, that does not give way.
  boolean bears(Position under, BlockState foot) {
    boolean hosted = host.containsKey(under);
    if (!hosted && cleared.contains(under)) {
      return false;
    }
    return (hosted ? Optional.of(requireNonNull(host.get(under))) : block(under))
        .filter(state -> FixtureFooting.carries(ground, state, foot))
        .filter(state -> !FixtureFooting.falls(state) || rests(under))
        .filter(state ->
            hosted || FixtureFooting.listed(ground, state.block()) || !givesWay.test(under))
        .isPresent();
  }

  /// Whether a falling block at a cell stays there: on a block of the host, or on one of the world
  /// that does not give way.
  private boolean rests(Position at) {
    var below = new Position(at.x(), at.y() - 1, at.z());
    return host.containsKey(below) || !cleared.contains(below) && !givesWay.test(below);
  }

  /// Which blocks fixtures may replace and remove, by their ids: natural ground and plants.
  static Predicate<String> replaceable(NaturalGround ground) {
    return block -> {
      NaturalGround.Kind kind = ground.kindOf(new BlockState(block, Map.of()));
      return kind == NaturalGround.Kind.ROCK
          || kind == NaturalGround.Kind.SOIL
          || VanillaTraits.foliage().contains(block);
    };
  }
}
