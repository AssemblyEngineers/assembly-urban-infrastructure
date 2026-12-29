package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureForms;

/// Cuts the gaps out of a bridge's own deck. The Engine lays a section over its whole stretch and
/// fills holes between sections side by side, so leaving stretches out of the sweep loses blocks
/// beside a gap too. Every block of the deck outside a gap is as the bridge without gaps has it, as
/// the Engine lowers both: what the cut sweep no longer sets so is saved one by one. No block of
/// the deck is left in a gap. Where the bridge cannot be laid out without its gaps, a block of the
/// deck that two sections share may be the other one's.
final class DeckGaps {
  static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  private final Frame frame;

  private DeckGaps(Frame frame) {
    this.frame = frame;
  }

  /// Gives up every run of the sweep that reaches into a gap or would set a block of the deck as
  /// the deck without gaps does not.
  ///
  /// @param spare takes what parts other than the deck gave up
  /// @return the cells of the deck to save, none for a bridge without gaps
  static List<SolvedCell> cut(Frame frame, Spare spare) {
    if (frame.wholeDeck == null) {
      return List.of();
    }
    var gaps = new DeckGaps(frame);
    gaps.release(spare);
    return gaps.patch(spare);
  }

  private void release(Spare spare) {
    for (long across : frame.columns.offsets()) {
      for (int station = frame.first; station <= frame.last(); station++) {
        if (frame.walk.stretch(across, station).stream().anyMatch(frame::gapped)) {
          int at = station;
          // The deck's cells are not kept aside: those outside a gap are found again in the patch.
          frame.columns.release(
              across,
              station,
              height -> frame.columns.rank(across, at, height) == PartClasses.DECK);
        }
      }
    }
  }

  /// The blocks of the deck outside every gap that the sweep does not set as a deck. A run that
  /// reaches one of them, or one inside a gap, would set it too, so it is given up, which can
  /// change more.
  private List<SolvedCell> patch(Spare spare) {
    var drawn = new TreeMap<Position, LoweredCell>(ORDER);
    // [#cut] made this for a bridge with a deck drawn whole.
    drawn.putAll(lower(requireNonNull(frame.wholeDeck)));
    drawn.keySet().removeIf(frame::gapped);
    // A section reached into the deck there, so the deck is not wanted back.
    drawn.keySet().removeAll(frame.intoDeck);
    while (true) {
      Map<Position, LoweredCell> swept = lower(frame.columns);
      var missing = new TreeMap<Position, LoweredCell>(drawn);
      missing.keySet().removeIf(at -> swept.containsKey(at) && deck(swept.get(at)));
      var inside = new HashSet<Position>();
      swept.forEach((at, cell) -> {
        if (deck(cell) && frame.gapped(at)) {
          inside.add(at);
        }
      });
      var wrong = new HashSet<Position>(inside);
      wrong.addAll(missing.keySet());
      boolean released = releaseAt(wrong, spare);
      // A block that the filling alone sets in a gap is of no run. The nearest runs about it make
      // it, at most the deck's width away.
      for (long reach = 1; !released && reach <= frame.right - frame.left; reach++) {
        released = releaseAt(beside(inside, reach), spare);
      }
      if (!released) {
        return missing.entrySet().stream()
            .map(cell -> new SolvedCell(cell.getKey(), null, cell.getValue().part().orElseThrow()))
            .toList();
      }
    }
  }

  /// The blocks level with some blocks and no more than `reach` columns from one, either way.
  private static Set<Position> beside(Set<Position> blocks, long reach) {
    var beside = new HashSet<Position>();
    for (Position at : blocks) {
      for (long x = at.x() - reach; x <= at.x() + reach; x++) {
        for (long z = at.z() - reach; z <= at.z() + reach; z++) {
          beside.add(new Position(x, at.y(), z));
        }
      }
    }
    return beside;
  }

  /// Saves, over the finished sweep, each block of the deck outside the gaps that it does not set
  /// as the bridge without gaps does: a single cell wins over the sweep. The patch cannot see all
  /// of them, since which of two sections has a block they share follows the keys of the finished
  /// sweep, with the sections that braces and slots name among them.
  ///
  /// @param whole the same layout with no gap
  /// @param sweep the finished sweep
  /// @param braced the blocks of the braces, which stay theirs, save where the sweep has there the
  ///   block of the deck that a step block of `whole` stands in place of
  /// @param cells the cells saved so far, in which this replaces and adds
  static void settle(
      Frame frame,
      TypeLayout whole,
      Form.Sweep sweep,
      Set<Position> braced,
      List<SolvedCell> cells) {
    var drawn = new TreeMap<Position, LoweredCell>(ORDER);
    drawn.putAll(
        lower(frame, StructureForms.forms(Closing.bare(whole.line().sweep()), whole.cells())));
    Map<Position, LoweredCell> now = lower(frame, StructureForms.forms(Closing.bare(sweep), cells));
    var other = new LinkedHashMap<Position, SolvedCell>();
    drawn.forEach((at, cell) -> {
      LoweredCell there = now.get(at);
      boolean unlike = there == null || deck(there) && !there.state().equals(cell.state());
      boolean braces =
          braced.contains(at)
              && !(there != null && there.state().equals(whole.unstepped().get(at)));
      if (deck(cell) && unlike && !frame.gapped(at) && !braces) {
        Part part = cell.part().orElseThrow();
        // Where two forms set one block, the Engine takes the higher tag, over a single cell too.
        // So a step block is saved under the tag that the cut sweep has there.
        if (there != null && whole.unstepped().containsKey(at)) {
          part = Part.of(part.role(), there.part().orElseThrow().tag(), part.content());
        }
        other.put(at, new SolvedCell(at, null, part));
      }
    });
    cells.removeIf(cell -> other.containsKey(cell.at()));
    cells.addAll(other.values());
  }

  /// Whether a cell is one of a deck, at a station with an even number or an odd one.
  static boolean deck(LoweredCell cell) {
    String tag = PartClasses.tag(PartClasses.DECK);
    return cell.part()
        .filter(part -> part.tag().equals(tag) || part.tag().equals(Emitter.odd(tag)))
        .isPresent();
  }

  /// Gives up the cells of the runs that reach a block, and says whether there were any.
  private boolean releaseAt(Set<Position> blocks, Spare spare) {
    var released = new HashSet<Position>();
    for (long across : frame.columns.offsets()) {
      for (int station = frame.first; station <= frame.last(); station++) {
        int at = station;
        List<Columns.Span> given =
            frame.columns.release(
                across,
                station,
                height -> frame.blocks(across, at, height).stream().anyMatch(blocks::contains));
        given.forEach(run -> released.addAll(frame.blocks(across, at, run.bottom())));
        spare.add(
            across, station, given.stream().filter(run -> run.rank() != PartClasses.DECK).toList());
      }
    }
    return !released.isEmpty();
  }

  private Map<Position, LoweredCell> lower(Columns columns) {
    return lower(frame, List.of(Emitter.sweep(frame, columns, List.of(), List.of())));
  }

  static Map<Position, LoweredCell> lower(Frame frame, List<Form> forms) {
    return frame.request.lower().apply(forms) instanceof Lowered lowered
        ? lowered.cells()
        : Map.of();
  }
}
