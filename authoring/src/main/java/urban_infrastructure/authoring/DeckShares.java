package urban_infrastructure.authoring;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureForms;

/// Gives a section with `into_deck` the blocks that it shares with a bridge's own deck. On a
/// slanted or bent line neighboring stations share blocks, so the deck of one still reaches a block
/// that the section took from the deck of another, and the deck ranks higher in the sweep. Each
/// such block below the surface is saved by itself, since a single cell wins over the sweep.
/// Releasing the neighbor's cell instead would lose its other blocks.
final class DeckShares {
  private DeckShares() {}

  /// @param sweep the finished sweep
  /// @param cells the cells saved so far, in which this replaces and adds
  static void take(Frame frame, Form.Sweep sweep, List<SolvedCell> cells) {
    if (frame.reaching.offsets().isEmpty()) {
      return;
    }
    var reached = new TreeMap<Position, LoweredCell>(DeckGaps.ORDER);
    reached.putAll(
        DeckGaps.lower(frame, List.of(Emitter.sweep(frame, frame.reaching, List.of(), List.of()))));
    Map<Position, LoweredCell> now =
        DeckGaps.lower(frame, StructureForms.forms(Closing.bare(sweep), cells));
    var taken = new LinkedHashMap<Position, SolvedCell>();
    reached.forEach((at, cell) -> {
      Part part = cell.part().orElseThrow();
      LoweredCell there = now.get(at);
      // The role tells the deck's underside from its surface and from what stands on that.
      if (there != null
          && DeckGaps.deck(there)
          && there.part().orElseThrow().role().equals(part.role())
          && !there.state().equals(cell.state())) {
        // Where two forms set one block, the Engine takes the higher tag, over a single cell too.
        String tag = there.part().orElseThrow().tag();
        taken.put(at, new SolvedCell(at, null, Part.of(part.role(), tag, part.content())));
      }
    });
    cells.removeIf(cell -> taken.containsKey(cell.at()));
    cells.addAll(taken.values());
  }
}
