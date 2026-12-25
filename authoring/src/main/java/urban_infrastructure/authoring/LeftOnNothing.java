package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;

/// What taking blocks away would leave on nothing, as a structure and fixtures ask it, in pieces of
/// the blocks that touch by their faces.
///
/// The Engine is asked again for as long as more goes, and only then are the pieces made, so that
/// no block is taken before it is known what it hangs together with. A piece that holds a block
/// somebody built stays whole, its natural blocks too, since a solve cannot tell what else will
/// hold it, and the plan judges it. A piece of natural blocks only goes.
final class LeftOnNothing {
  private static final BlockState WATER = new BlockState("minecraft:water", Map.of("level", "0"));

  private static final List<Position> SIDES =
      List.of(
          new Position(-1, 0, 0),
          new Position(1, 0, 0),
          new Position(0, -1, 0),
          new Position(0, 1, 0),
          new Position(0, 0, -1),
          new Position(0, 0, 1));

  private LeftOnNothing() {}

  /// Blocks left on nothing that touch.
  ///
  /// @param cells the cells of its blocks, the first of them by x, then z, then y in front
  /// @param natural the blocks of it that can go with their support, by their cells
  record Piece(List<Position> cells, Map<Position, BlockState> natural) {
    /// Whether it holds a block that is not natural, which keeps the whole of it.
    boolean stays() {
      return natural.size() < cells.size();
    }

    /// Whether a block of it has a face on one of some cells.
    boolean touches(Set<Position> others) {
      return cells.stream()
          .anyMatch(at -> SIDES.stream().anyMatch(side -> others.contains(beside(at, side))));
    }
  }

  /// The pieces that a plan would leave on nothing, ordered by their first cells.
  ///
  /// @param gone the cells that the plan takes a block from
  /// @param put the blocks that the plan sets
  /// @param water the cells that hold water once the plan has taken their block
  /// @param judged whether a block that is left is one to gather: not one that the plan sets or
  ///   takes anyway
  /// @param writtenOff takes the block at a cell off the plan where it is ground that the element
  ///   gives back, and says whether it was
  /// @param natural the block at a cell where it can go with its support, or none where somebody
  ///   built it
  static List<Piece> pieces(
      Problem problem,
      List<Position> gone,
      Map<Position, BlockState> put,
      Set<Position> water,
      Predicate<Position> judged,
      Predicate<Position> writtenOff,
      Function<Position, Optional<BlockState>> natural) {
    var removed = new LinkedHashSet<>(gone);
    var standing = new HashMap<>(put);
    removed.stream().filter(water::contains).forEach(at -> standing.putIfAbsent(at, WATER));
    var found = new TreeMap<Position, Optional<BlockState>>(FixtureChanges.ORDER);
    boolean more = !removed.isEmpty();
    while (more) {
      more = false;
      for (Position at : problem.stranded(List.copyOf(removed), standing)) {
        if (found.containsKey(at) || !judged.test(at)) {
          continue;
        }
        if (!writtenOff.test(at)) {
          Optional<BlockState> block = natural.apply(at);
          found.put(at, block);
          if (block.isEmpty()) {
            continue;
          }
        }
        removed.add(at);
        if (water.contains(at)) {
          standing.put(at, WATER);
        } else {
          standing.remove(at);
        }
        more = true;
      }
    }
    return joined(found);
  }

  /// Takes the block at a cell off the plan where the plan would give it back as ground, which the
  /// record then still owes to the cell.
  static boolean writeOff(StructureRecord record, Map<Position, SolvedCell> cells, Position at) {
    SolvedCell back = cells.get(at);
    if (back == null || back.part() == null) {
      return false;
    }
    record.owe(at, back.part().content());
    cells.put(at, new SolvedCell(at, back.expected(), null));
    return true;
  }

  private static List<Piece> joined(TreeMap<Position, Optional<BlockState>> found) {
    var pieces = new ArrayList<Piece>();
    var seen = new HashSet<Position>();
    for (Position first : found.keySet()) {
      if (!seen.add(first)) {
        continue;
      }
      var cells = new ArrayList<Position>(List.of(first));
      var natural = new TreeMap<Position, BlockState>(FixtureChanges.ORDER);
      for (int next = 0; next < cells.size(); next++) {
        Position at = cells.get(next);
        found.get(at).ifPresent(block -> natural.put(at, block));
        for (Position side : SIDES) {
          Position other = beside(at, side);
          if (found.containsKey(other) && seen.add(other)) {
            cells.add(other);
          }
        }
      }
      pieces.add(new Piece(cells, natural));
    }
    return pieces;
  }

  private static Position beside(Position at, Position side) {
    return new Position(at.x() + side.x(), at.y() + side.y(), at.z() + side.z());
  }
}
