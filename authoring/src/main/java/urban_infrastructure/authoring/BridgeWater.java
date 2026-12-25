package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;

/// The blocks of a bridge that keep the water of the cell they take. A block that can be
/// waterlogged is written waterlogged where the cell held a water source, so that the surface of
/// the water stays whole. Where the water was flowing it is written dry, since a waterlogged block
/// there would be a source that pours where no water was. Only the blocks of supports and abutments
/// may stand in water, which [BridgeCheck#requireReplaceable] holds.
final class BridgeWater {
  private static final String WATERLOGGED = "waterlogged";

  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  private BridgeWater() {}

  /// The cells to save so that the plan writes waterlogged blocks, each with the part that the
  /// layout gave it. Such a cell wins over the sweep's, which has the same part but for the
  /// property.
  ///
  /// @param lowered what the layout's forms lower to
  static List<SolvedCell> waterlogged(BridgeDesign design, BridgeRecord record, Lowered lowered) {
    var wet = new ArrayList<SolvedCell>();
    lowered.cells().entrySet().stream()
        .filter(cell -> takesWater(cell.getValue()))
        .map(Map.Entry::getKey)
        .filter(at -> heldSource(design, record, at))
        .sorted(ORDER)
        .forEach(at -> wet.add(new SolvedCell(at, null, filled(lowered.cells().get(at)))));
    return wet;
  }

  /// The cells of a layout with these in place of any at the same positions.
  static List<SolvedCell> with(List<SolvedCell> cells, List<SolvedCell> wet) {
    var merged = new LinkedHashMap<Position, SolvedCell>();
    cells.forEach(cell -> merged.put(cell.at(), cell));
    wet.forEach(cell -> merged.put(cell.at(), cell));
    return List.copyOf(merged.values());
  }

  /// Whether a cell's block can be waterlogged and is not. A double slab fills its cell.
  private static boolean takesWater(LoweredCell cell) {
    BlockState state = cell.state();
    return cell.part().isPresent()
        && state.property(WATERLOGGED, "").equals("false")
        && !state.property("type", "").equals("double");
  }

  /// Whether the cell held a water source before the bridge: water at level 0, a water plant or a
  /// waterlogged block. One that somebody built is refused by the check.
  ///
  /// The ground that the record keeps has no level. So a cell where the bridge stands keeps what
  /// its block there says, when that block can be waterlogged.
  private static boolean heldSource(BridgeDesign design, BridgeRecord record, Position at) {
    if (record.owns(at)) {
      Optional<String> now =
          BridgeCheck.block(design.problem().world(), at)
              .map(state -> state.property(WATERLOGGED, ""))
              .filter(value -> !value.isEmpty());
      if (now.isPresent()) {
        return now.get().equals("true");
      }
    }
    return BridgeCheck.block(design, at)
        .filter(SupportBlocks::holdsWater)
        .filter(state ->
            !state.block().equals("minecraft:water") || state.property("level", "0").equals("0"))
        .isPresent();
  }

  private static Part filled(LoweredCell cell) {
    Part part = cell.part().orElseThrow();
    var properties = new LinkedHashMap<>(part.content().properties());
    properties.put(WATERLOGGED, "true");
    return new Part(
        part.role(),
        part.tag(),
        new BlockState(part.content().block(), properties),
        part.firmness(),
        part.payload());
  }
}
