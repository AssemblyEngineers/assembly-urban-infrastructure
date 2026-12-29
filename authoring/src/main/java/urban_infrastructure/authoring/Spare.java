package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;

/// The cells of the stretches that a layout had to give up. The Engine lays a section over its
/// whole stretch, so one whose stretch reaches a block that is not the structure's to set is left
/// out of the sweep, and the other blocks of the stretch are saved one by one.
final class Spare {
  /// A block that a stretch given up would have set, or one that is set by itself.
  record Held(int rank, long across, Part part) {}

  private final Frame frame;
  private final Map<Position, Held> held = new LinkedHashMap<>();

  /// The blocks of the cells that columns lent to single blocks.
  private final Map<Position, Held> lent = new HashMap<>();

  Spare(Frame frame) {
    this.frame = frame;
    frame.loose.forEach((at, mine) -> {
      if (!frame.sharedAt(at, mine.rank())) {
        held.put(at, mine);
      }
    });
  }

  /// Keeps the blocks of what a station's column of an offset gave up. Where two reach one block
  /// the higher rank has it, then the offset nearer the line, the right one before the left.
  void add(long across, int station, List<Columns.Span> given) {
    for (Columns.Span span : given) {
      for (int height = span.bottom(); height <= span.top(); height++) {
        var mine = new Held(span.rank(), across, span.part());
        boolean loan = frame.columns.lent(across, station, height);
        for (Position at : frame.blocks(across, station, height)) {
          if (frame.sharedAt(at, span.rank())) {
            continue;
          }
          held.merge(at, mine, Spare::winner);
          if (loan) {
            lent.merge(at, mine, Spare::winner);
          }
        }
      }
    }
  }

  /// The one of two that has a block both reach.
  static Held winner(Held old, Held now) {
    if (old.rank() != now.rank()) {
      return old.rank() > now.rank() ? old : now;
    }
    long near = Math.abs(now.across()) - Math.abs(old.across());
    boolean later = near != 0 ? near < 0 : now.across() > old.across();
    return later ? now : old;
  }

  /// Whether nothing was given up.
  boolean isEmpty() {
    return held.isEmpty();
  }

  /// The cells to save: each block that is the structure's to set, that no stretch of the sweep
  /// takes and that no brace of a higher rank does. A lent cell would be in the sweep still but for
  /// a single block, so where that block is not, it has its own against a lower rank of the sweep.
  ///
  /// @param braced the blocks of the braces
  List<SolvedCell> cells(Set<Position> braced) {
    if (held.isEmpty()) {
      return List.of();
    }
    Map<Position, Integer> swept = swept();
    var cells = new ArrayList<SolvedCell>();
    held.forEach((at, mine) -> {
      Held loan = frame.loose.containsKey(at) ? null : lent.get(at);
      Held has = loan == null ? mine : loan;
      int over = swept.getOrDefault(at, 0);
      boolean open = loan == null ? over == 0 : over < loan.rank();
      boolean under = has.rank() < PartClasses.BRACE && braced.contains(at);
      if (open && !under && !frame.reserved.contains(at)) {
        cells.add(new SolvedCell(at, null, has.part()));
      }
    });
    return cells;
  }

  /// The blocks of the sweep, each with the highest rank that has it.
  private Map<Position, Integer> swept() {
    var swept = new HashMap<Position, Integer>();
    for (long across : frame.columns.offsets()) {
      for (int station = frame.first; station <= frame.last(); station++) {
        for (Columns.Span span : frame.columns.at(across, station)) {
          for (int height = span.bottom(); height <= span.top(); height++) {
            for (Position at : frame.blocks(across, station, height)) {
              swept.merge(at, span.rank(), Math::max);
            }
          }
        }
      }
    }
    return swept;
  }
}
