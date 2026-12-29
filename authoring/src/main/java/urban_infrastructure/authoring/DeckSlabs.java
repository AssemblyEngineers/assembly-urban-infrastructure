package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;

/// Fills the lower half of a top slab directly over a support, its cap or an abutment.
final class DeckSlabs {
  private DeckSlabs() {}

  /// Reads the actual contacts, including those at a bend where two stations share a column. Each
  /// replacement keeps the role and tag of the part that won the cell.
  static List<SolvedCell> overSupports(Frame frame, TypeLayout layout) {
    Map<Position, LoweredCell> built = DeckGaps.lower(frame, layout.forms());
    var accepted = new HashMap<BlockState, Boolean>();
    var doubled = new ArrayList<SolvedCell>();
    built.forEach((at, cell) -> {
      if (!DeckGaps.deck(cell) || !cell.state().property("type", "").equals("top")) {
        return;
      }
      Position below = new Position(at.x(), at.y() - 1, at.z());
      LoweredCell support = built.get(below);
      boolean own = support != null && support.part().filter(BridgeCheck::holding).isPresent();
      // A bridge beside holds it where an end leaves it the block under the slab.
      if (!own && !frame.shared.contains(below)) {
        return;
      }

      Part part = doubled(cell);
      if (accepted.computeIfAbsent(part.content(), _ -> accepts(frame, at, part))) {
        doubled.add(new SolvedCell(at, null, part));
      }
    });
    return doubled;
  }

  /// A double slab fills the cell, so it cannot hold water. Keep the other states as written.
  private static Part doubled(LoweredCell cell) {
    Part part = cell.part().orElseThrow();
    BlockState state = part.content();
    var properties = new LinkedHashMap<>(state.properties());
    properties.put("type", "double");
    if (cell.state().properties().containsKey("waterlogged")) {
      properties.put("waterlogged", "false");
    }
    var block = new BlockState(state.block(), properties);
    return new Part(part.role(), part.tag(), block, part.firmness(), part.payload());
  }

  /// A block can have a top state without a double one. The Engine checks the proposed state
  /// against the site's registry when it lowers the cell.
  private static boolean accepts(Frame frame, Position at, Part part) {
    return frame.request.lower().apply(List.of(new Form.Cells(Map.of(at, part))))
        instanceof Lowered;
  }
}
