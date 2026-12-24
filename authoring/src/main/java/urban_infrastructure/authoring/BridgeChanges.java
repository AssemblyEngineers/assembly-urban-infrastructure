package urban_infrastructure.authoring;

import earthworks.authoring.GroundHistory;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.VanillaTraits;
import earthworks.authoring.VegetationClearing;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.extension.api.lowering.Firmness;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.SolvedCell;

/// What a bridge changes beside setting its parts: the trees and plants it clears, and the ground
/// it gives back where it stood before and no longer does. Each is a cell of the solved file that
/// expects the block it takes, so a plan over a block that changed since the solve takes nothing.
///
/// @param cells the cells to clear and to give back, ordered by x, then z, then y
/// @param cleared the cells that held vegetation
record BridgeChanges(List<SolvedCell> cells, Set<Position> cleared) {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  /// Plans the clearing, and tells the record every cell that this solve writes.
  ///
  /// @throws earthworks.authoring.Refusal when a tree cannot be taken or a cell may not be changed
  static BridgeChanges of(BridgeDesign design, BridgeRecord record, Lowered lowered) {
    var set = new TreeMap<Position, BlockState>(ORDER);
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().isPresent()) {
            set.put(at, cell.state());
          }
        });
    Set<Position> room = BridgeClearing.room(design, lowered);
    List<VegetationClearing.Clear> clears =
        BridgeClearing.clears(design, record, room, set.keySet());
    // Nothing of a tree that the plan clears is what was there before the bridge.
    record.fell(
        clears.stream()
            .filter(BridgeChanges::ofTree)
            .map(VegetationClearing.Clear::cell)
            .filter(at -> set.containsKey(at) && !record.owns(at))
            .collect(Collectors.toSet()));

    set.forEach((at, state) -> {
      // What may not be replaced is left out, for the check to refuse in its own words.
      if (replaceable(design, at)) {
        record.write(at, state);
      }
    });
    var cells = new TreeMap<Position, SolvedCell>(ORDER);
    var emptied = new TreeSet<Position>(ORDER);
    for (VegetationClearing.Clear clear : clears) {
      Position at = clear.cell();
      // A block of the carried deck is the host's, which builds over what stands there.
      if (set.containsKey(at) || design.carried().contains(at)) {
        continue;
      }
      cells.put(at, new SolvedCell(at, clear.predecessor(), null));
      if (halfCovered(clear, set.keySet())) {
        emptied.add(at);
      } else {
        record.remove(at);
      }
    }
    var cleared = new TreeSet<Position>(ORDER);
    cleared.addAll(cells.keySet());

    // Ground given back into the room must not bring vegetation back with it.
    room.stream()
        .filter(at -> !set.containsKey(at) && !cells.containsKey(at))
        .filter(at -> hidVegetation(design, record, at))
        .forEach(emptied::add);
    emptied.forEach(at -> record.write(at, AIR));

    GroundHistory.Changes changes = record.finish();
    for (GroundHistory.SourceGuard guard : changes.sourceGuards()) {
      if (emptied.contains(guard.cell()) && !air(guard.predecessor())) {
        cells.put(guard.cell(), new SolvedCell(guard.cell(), guard.predecessor(), null));
      }
    }
    for (GroundHistory.Restoration back : changes.restorations()) {
      Part ground =
          air(back.original())
              ? null
              : Part.earth(Bridge.GROUND, "ground", back.original(), Firmness.YIELDING);
      cells.put(back.cell(), new SolvedCell(back.cell(), back.predecessor(), ground));
    }
    return new BridgeChanges(List.copyOf(cells.values()), cleared);
  }

  /// The cells that the plan empties.
  Set<Position> removed() {
    return cells.stream()
        .filter(cell -> cell.part() == null)
        .map(SolvedCell::at)
        .collect(Collectors.toSet());
  }

  private static boolean ofTree(VegetationClearing.Clear clear) {
    String block = clear.predecessor().block();
    return VanillaTraits.logs().contains(block)
        || VanillaTraits.leaves().contains(block)
        || block.equals("minecraft:vine");
  }

  private static boolean air(BlockState state) {
    return SupportBlocks.AIR.contains(state.block());
  }

  /// Whether the block that is there before the bridge is one that a bridge may replace.
  private static boolean replaceable(BridgeDesign design, Position at) {
    return BridgeCheck.block(design, at)
        .filter(
            state -> air(state) || SupportWorld.naturalBlocks(design.ground()).test(state.block()))
        .isPresent();
  }

  /// Whether a clear is one block of a two-block plant whose other block the bridge sets.
  private static boolean halfCovered(VegetationClearing.Clear clear, Set<Position> set) {
    String half = clear.predecessor().property("half", "");
    if (!half.equals("lower") && !half.equals("upper")) {
      return false;
    }
    Position at = clear.cell();
    long other = at.y() + (half.equals("lower") ? 1 : -1);
    return set.contains(new Position(at.x(), other, at.z()));
  }

  private static boolean hidVegetation(BridgeDesign design, BridgeRecord record, Position at) {
    return record.owns(at)
        && BridgeCheck.block(design, at)
            .filter(state -> NaturalGround.vegetation().contains(state.block()))
            .isPresent();
  }
}
