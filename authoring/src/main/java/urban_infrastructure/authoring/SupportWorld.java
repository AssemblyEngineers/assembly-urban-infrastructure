package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// What [Supports] reads of the world. A solver gives one from its snapshot with [#of], or writes
/// its own, from a plan or for a test.
///
/// ```java
/// NaturalGround ground = NaturalGround.read(problem);
/// SupportWorld world = SupportWorld.of(problem.world(), ground, own::contains, -64);
///
/// // The independent check is given the same two tables.
/// var checked =
///     new CheckWorld(
///         problem.world(),
///         SupportWorld.naturalBlocks(ground),
///         SupportWorld.bearingBlocks(ground),
///         -64);
/// ```
public interface SupportWorld {
  /// The block at a cell, empty when the cell was not captured. A question that needs such a cell
  /// is refused.
  Optional<BlockState> block(Position at);

  /// Whether the block at a cell is rock that bears. A support stands where this holds for a cell
  /// and the two under it.
  boolean bears(Position at);

  /// Whether the block at a cell is rock or soil that does not fall, which a support with `ground`
  /// bearing stands on. A world that does not say takes only what bears.
  default boolean firm(Position at) {
    return bears(at);
  }

  /// Whether the block at a cell is natural ground or grows on it, which a support may replace.
  boolean natural(Position at);

  /// Whether the site built the block at a cell itself. Such a block never bears and never stands
  /// in a support's way.
  boolean owned(Position at);

  /// The world as a snapshot holds it, with Earthworks' tables of natural ground.
  ///
  /// @param snapshot the solve's view of the world, `problem.world()`
  /// @param ground Earthworks' natural ground, with what the site adds to it
  /// @param owned whether the site built the block at a cell. It is asked for no cell below
  ///   `bottom`, where a snapshot holds none
  /// @param bottom the lowest height of the world, -64 in the overworld of 1.20. What lies below it
  ///   bears, as the independent check takes it
  static SupportWorld of(
      SnapshotWorld snapshot, NaturalGround ground, Predicate<Position> owned, long bottom) {
    Objects.requireNonNull(snapshot, "a world needs the snapshot");
    Objects.requireNonNull(owned, "a world needs to know what the site owns");
    return new SnapshotSupportWorld(
        snapshot, bearingBlocks(ground), firmBlocks(ground), naturalBlocks(ground), owned, bottom);
  }

  /// Which blocks bear, by their ids: the rock and ore that Earthworks knows, with what the site
  /// lists in `extra_natural`, and bedrock, which Earthworks' tables leave out and which is what
  /// lies under a world. Soil does not bear, and neither does anything built. [#of] uses this, and
  /// a solver gives it to the independent check, so the two cannot disagree.
  ///
  /// Earthworks takes a block that only `extra_natural` lists as rock. A site that lists a paving
  /// block there therefore makes its paving bear.
  static Predicate<String> bearingBlocks(NaturalGround ground) {
    Objects.requireNonNull(ground, "bearing needs Earthworks' natural ground");
    return block ->
        SupportBlocks.BEDROCK.equals(block)
            || ground.kindOf(new BlockState(block, java.util.Map.of())) == NaturalGround.Kind.ROCK;
  }

  /// Which blocks are firm ground, by their ids: what [#bearingBlocks] takes, and the soil that
  /// Earthworks knows but for what falls.
  static Predicate<String> firmBlocks(NaturalGround ground) {
    return firmBlocksOf(
        bearingBlocks(ground),
        block ->
            ground.kindOf(new BlockState(block, java.util.Map.of())) == NaturalGround.Kind.SOIL);
  }

  /// The same, over any way of asking what bears and what is soil, as [#naturalBlocksOf] is.
  static Predicate<String> firmBlocksOf(Predicate<String> bears, Predicate<String> soil) {
    Objects.requireNonNull(bears, "firm blocks need what bears");
    Objects.requireNonNull(soil, "firm blocks need the soil");
    return block -> bears.test(block) || !SupportBlocks.FALLING.contains(block) && soil.test(block);
  }

  /// Which blocks are natural, by their ids: Earthworks' rock, soil and vegetation, bedrock, and
  /// the plants and columns that are always water, which a pier in water has to replace. For the
  /// independent check, as [#bearingBlocks] is.
  static Predicate<String> naturalBlocks(NaturalGround ground) {
    Objects.requireNonNull(ground, "natural blocks need Earthworks' natural ground");
    return naturalBlocksOf(block ->
        ground.kindOf(new BlockState(block, java.util.Map.of())) != NaturalGround.Kind.NONE);
  }

  /// The same, over any way of asking whether Earthworks' tables hold a block. A survey asks its
  /// own, since it has no solve to read a [NaturalGround] from.
  ///
  /// @param earthworks whether a block is rock, soil or vegetation to Earthworks or to the site
  static Predicate<String> naturalBlocksOf(Predicate<String> earthworks) {
    Objects.requireNonNull(earthworks, "natural blocks need Earthworks' tables");
    return block ->
        SupportBlocks.WATER.contains(block)
            || SupportBlocks.BEDROCK.equals(block)
            || earthworks.test(block);
  }
}
