package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;

/// The blocks of elements that follow a structure, such as its fixtures, which stand where its
/// solve wants to work. Those elements are solved after it and give the blocks up in the same plan,
/// so the structure reads each such cell as holding what was there before them.
///
/// The Engine says who built a block, and an answer makes the solved file stale once it no longer
/// holds. So the question is asked only of cells that have stopped a solve.
final class Followers {
  private final Problem problem;

  /// What each cell of a follower's block held before it.
  private final Map<Position, BlockState> shown = new TreeMap<>(FixtureChanges.ORDER);

  private final HashSet<Position> asked = new HashSet<>();

  /// The cells that a solve has been to, as far as it got.
  static final class Met {
    /// The largest box of a stop whose cells are looked through, far more than a support takes up.
    private static final long LARGEST = 65_536;

    Problem problem;
    List<String> replaces;

    /// Null until the solve has read its design.
    NaturalGround ground;

    final List<Position> used = new ArrayList<>();

    /// Those that hold a block which could have stopped the solve: the cells that it has been to,
    /// and those of the boxes that it stopped at, as where no support can be placed.
    List<Position> cells(Stopped stopped) {
      if (ground == null) {
        return List.of();
      }
      var met = new LinkedHashSet<>(used);
      stopped.stops().forEach(stop -> addCells(met, stop.box()));
      // A record of its own, since the solve may have finished the history of the one it had.
      return StructureRecord.open(problem, replaces).foreign(List.copyOf(met), ground);
    }

    private static void addCells(Set<Position> cells, Box box) {
      Position min = box.min();
      Position max = box.max();
      long wide = max.x() - min.x() + 1;
      long deep = max.z() - min.z() + 1;
      long high = max.y() - min.y() + 1;
      if (wide * deep * high > LARGEST) {
        return;
      }
      for (long x = min.x(); x <= max.x(); x++) {
        for (long z = min.z(); z <= max.z(); z++) {
          for (long y = min.y(); y <= max.y(); y++) {
            cells.add(new Position(x, y, z));
          }
        }
      }
    }
  }

  Followers(Problem problem) {
    this.problem = problem;
  }

  /// The problem as the solve reads it, without the blocks of the followers found so far.
  Problem seen() {
    return shown.isEmpty() ? problem : new Reread(problem, shown);
  }

  /// Asks who built the blocks of the cells not asked about before. True where a follower built
  /// one.
  boolean find(Collection<Position> cells) {
    List<Position> open = cells.stream().filter(asked::add).sorted(FixtureChanges.ORDER).toList();
    int before = shown.size();
    if (!open.isEmpty()) {
      problem.builders(open).entrySet().stream()
          .filter(built -> built.getValue().followsTarget())
          .forEach(built -> shown.put(built.getKey(), bare(built.getKey())));
    }
    return shown.size() > before;
  }

  /// A block that a follower put into water took its place, so the water is still there.
  private BlockState bare(Position at) {
    boolean wet =
        StructureBlocks.block(problem.world(), at)
            .filter(there -> there.property("waterlogged", "false").equals("true"))
            .isPresent();
    return new BlockState(wet ? "minecraft:water" : "minecraft:air", Map.of());
  }

  /// A cell that expects the block that is there, where the solve read a follower's cell as bare.
  SolvedCell guarded(SolvedCell cell) {
    if (cell.expected() == null || !shown.containsKey(cell.at())) {
      return cell;
    }
    BlockState there = StructureBlocks.block(problem.world(), cell.at()).orElseThrow();
    return new SolvedCell(cell.at(), there, cell.part());
  }
}
