package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.VanillaTraits;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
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
record FixtureWorld(
    SnapshotWorld before,
    NaturalGround ground,
    Map<Position, BlockState> host,
    Set<Position> cleared,
    Function<Set<Position>, List<Position>> stranded) {
  /// The blocks that carry a part, beside natural ground and bedrock: full blocks that people build
  /// with, slabs and stairs, and the walls, fences and panes of a parapet. A block that is not
  /// named here carries nothing.
  private static final Pattern BUILT =
      Pattern.compile(
          "minecraft:((.*_)?(planks|bricks|tiles|concrete|terracotta|wool|block|ore|log|wood|hyphae"
              + "|glass|pillar|prismarine|andesite|diorite|granite|deepslate|basalt|blackstone|tuff"
              + "|calcite|sandstone|cobblestone|quartz|froglight|copper|ice|slab|stairs|wall|fence"
              + "|pane)"
              + "|(crimson|warped|stripped_crimson|stripped_warped)_stem"
              + "|stone|.*_stone|lodestone|glowstone|sea_lantern|redstone_lamp|shroomlight|bookshelf"
              + "|obsidian|crying_obsidian|netherrack|packed_mud|dirt_path|iron_bars)");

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
    if (host.containsKey(at) || cleared.contains(at)) {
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

  /// The block at a cell before the fixtures, empty when the snapshot does not hold it.
  Optional<BlockState> block(Position at) {
    return StructureBlocks.block(before, at);
  }

  /// Whether a part can stand on the block at a cell: one that carries, with a full top. A slab has
  /// one unless it is a bottom slab, and stairs do upside down.
  boolean bears(Position at) {
    Optional<BlockState> there =
        host.containsKey(at)
            ? Optional.of(host.get(at))
            : cleared.contains(at) ? Optional.empty() : block(at);
    return there.filter(state -> solid(ground).test(state.block()) && topped(state)).isPresent();
  }

  private static boolean topped(BlockState state) {
    if (state.block().endsWith("_slab")) {
      return !state.property("type", "bottom").equals("bottom");
    }
    return !state.block().endsWith("_stairs") || state.property("half", "bottom").equals("top");
  }

  /// Which blocks a part can stand on, by their ids: natural ground, bedrock and the built blocks
  /// of [#BUILT]. The check, which is given ids alone, judges by these.
  static Predicate<String> solid(NaturalGround ground) {
    return block -> {
      NaturalGround.Kind kind = ground.kindOf(new BlockState(block, Map.of()));
      return kind == NaturalGround.Kind.ROCK
          || kind == NaturalGround.Kind.SOIL
          || SupportBlocks.BEDROCK.equals(block)
          || BUILT.matcher(block).matches();
    };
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
