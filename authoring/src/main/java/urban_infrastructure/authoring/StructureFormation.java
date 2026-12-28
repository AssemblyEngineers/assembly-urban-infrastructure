package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import java.util.Map;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// What the kind of a structure asks of an earthwork that fits it, as [StructureDesign#claim]
/// writes it into the structure's formation. Each call asks something of the earthwork's ground,
/// and none changes what the structure sets.
///
/// Only [#holdAir] and [#clearNotch] claim cells here. The solve claims every cell that the
/// structure holds or gives back. A claim on any other cell would have a later solve take what
/// stands there for the structure's own and remove it.
///
/// A column is pinned at one height. Two calls that ask one column for two heights, two clearances
/// or two openings are a mistake in the kind and throw `IllegalArgumentException`.
public final class StructureFormation {
  private final Formation.Builder formation;
  private final StructureRecord record;

  StructureFormation(Formation.Builder formation, StructureRecord record) {
    this.formation = formation;
    this.record = record;
  }

  /// Keeps a passage cell free of ground where the solve writes it. A removal without a write has
  /// no hold.
  void keepOpen(Position at) {
    if (record.holds(at)) {
      int y = Math.toIntExact(at.y());
      formation.keepOpen(Math.toIntExact(at.x()), Math.toIntExact(at.z()), y, y);
    }
  }

  /// Pins the ground of a column at `topY` and asks for the `clearAbove` blocks over it to be
  /// clear. An earthwork that fits the structure brings its ground to that height there.
  ///
  /// @param clearAbove 0 or more
  public StructureFormation column(int x, int z, int topY, int clearAbove) {
    formation.column(x, z, topY, clearAbove);
    return this;
  }

  /// Pins the ground of a column at `topY` and cuts it off from the column beside it on `side`, so
  /// that the earthwork may end in a step there, as against the face of a wall. It asks for no
  /// clear room over the column.
  public StructureFormation face(int x, int z, int topY, Formation.Side side) {
    formation.face(x, z, topY, side);
    return this;
  }

  /// Says that the cells `fromY` through `toY` of a column, each of which the structure holds, seal
  /// water, so that a water body of an earthwork takes them as its bank.
  StructureFormation seal(int x, int z, int fromY, int toY) {
    formation.seal(x, z, fromY, toY);
    return this;
  }

  /// Says that water leaves through the cells `fromY` through `toY` of a column, each of which the
  /// structure holds, so that a water body of an earthwork may stand beside them and never fills
  /// them.
  StructureFormation spill(int x, int z, int fromY, int toY) {
    formation.spill(x, z, fromY, toY);
    return this;
  }

  /// A notch is a claim without a write. A block from the earlier dam keeps its own original.
  void clearNotch(Position at) {
    int y = Math.toIntExact(at.y());
    BlockState first = record.claimedAt(at);
    if (first == null) {
      first = record.now(at).orElseGet(() -> new BlockState("minecraft:air", Map.of()));
    }
    formation.clear(Math.toIntExact(at.x()), Math.toIntExact(at.z()), y, y, first);
  }

  /// Holds a cell as one that was empty before the structure, which a spill over it needs. It is
  /// for a cell that the record does not hold yet and that the structure keeps empty once another
  /// element has taken its block out of it, as in the opening of a dam. A cell that is free now is
  /// for [StructureDesign#heldEmpty].
  StructureFormation holdAir(int x, int z, int y) {
    formation.hold(x, z, y, y, new BlockState("minecraft:air", Map.of()));
    return this;
  }

  /// Asks for the cells `fromY` through `toY` of a column to stay clear under its pinned ground, as
  /// for the bore of a tunnel. The earthwork fills around them and never into them. The column also
  /// needs [#column] or [#face], before or after.
  ///
  /// @param fromY below `toY`
  /// @param toY below the height the column is pinned at
  public StructureFormation opening(int x, int z, int fromY, int toY) {
    formation.opening(x, z, fromY, toY);
    return this;
  }

  /// Asks the earthwork to neither fill nor clear the cells `fromY` through `toY` of a column, each
  /// of which the structure holds, as for a barrel that water already runs through. Water that is
  /// in them stays.
  StructureFormation keepOpen(int x, int z, int fromY, int toY) {
    formation.keepOpen(x, z, fromY, toY);
    return this;
  }
}
