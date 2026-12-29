package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.VanillaTraits;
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
/// no block is taken before it is known what it hangs together with. A piece of natural blocks only
/// goes. A piece that holds a block somebody built stays, its other natural blocks too, since a
/// solve cannot tell what else will hold it, and the plan judges it. Snow and plants are the
/// exception: one goes with the block under it, whatever it touches at its side, which never held
/// it. What only such snow or plants joined to a built block goes too. Plants on a cell that the
/// plan itself writes are taken before any of this, by [GroundCover].
final class LeftOnNothing {
  static final BlockState WATER = new BlockState("minecraft:water", Map.of("level", "0"));

  static final List<Position> SIDES =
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
  /// @param taken the blocks of it that go with their support, by their cells
  record Piece(List<Position> cells, Map<Position, BlockState> taken) {
    /// The cells of the blocks of it that stay.
    List<Position> kept() {
      return cells.stream().filter(at -> !taken.containsKey(at)).toList();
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
    return joined(found, removed, put);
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

  private static List<Piece> joined(
      TreeMap<Position, Optional<BlockState>> found,
      Set<Position> removed,
      Map<Position, BlockState> put) {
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
        requireNonNull(found.get(at)).ifPresent(block -> natural.put(at, block));
        for (Position side : SIDES) {
          Position other = beside(at, side);
          if (found.containsKey(other) && seen.add(other)) {
            cells.add(other);
          }
        }
      }
      Set<Position> held = held(cells, natural, unheld(natural, found, removed, put));
      natural.keySet().removeAll(held);
      pieces.add(new Piece(cells, natural));
    }
    return pieces;
  }

  /// The natural blocks of a piece that are joined to a block somebody built by their faces, or
  /// through each other, without any that goes for want of the block under it.
  private static Set<Position> held(
      List<Position> cells, Map<Position, BlockState> natural, Set<Position> unheld) {
    var held = new LinkedHashSet<Position>();
    var frontier = new ArrayList<>(cells.stream().filter(at -> !natural.containsKey(at)).toList());
    for (int next = 0; next < frontier.size(); next++) {
      for (Position side : SIDES) {
        Position other = beside(frontier.get(next), side);
        if (natural.containsKey(other) && !unheld.contains(other) && held.add(other)) {
          frontier.add(other);
        }
      }
    }
    return held;
  }

  /// The snow and plants among some natural blocks of a piece whose block underneath goes: one that
  /// the plan takes or replaces, or one of these. They are gone through from the lowest of each
  /// column up.
  private static Set<Position> unheld(
      TreeMap<Position, BlockState> natural,
      Map<Position, Optional<BlockState>> found,
      Set<Position> removed,
      Map<Position, BlockState> put) {
    var unheld = new LinkedHashSet<Position>();
    natural.forEach((at, block) -> {
      var under = new Position(at.x(), at.y() - 1, at.z());
      boolean goes =
          found.containsKey(under)
              ? unheld.contains(under)
              : removed.contains(under) || put.containsKey(under);
      if (goes && VanillaTraits.foliage().contains(block.block())) {
        unheld.add(at);
      }
    });
    return unheld;
  }

  static Position beside(Position at, Position side) {
    return new Position(at.x() + side.x(), at.y() + side.y(), at.z() + side.z());
  }
}
