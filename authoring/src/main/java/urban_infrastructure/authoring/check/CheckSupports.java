package urban_infrastructure.authoring.check;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.extension.api.space.Position;

/// The rows about what holds a structure up.
final class CheckSupports {
  /// How many blocks of rock, one under the other, make the ground bear.
  private static final int BEARING_DEEP = 3;

  private CheckSupports() {}

  /// The lowest cell of each column of a support or an abutment that has a gap under it.
  ///
  /// A column goes down through the other cells of the whole to the first block of the world, which
  /// has to bear. A cap reaches out past the columns it lies on, so for a support a stretch of
  /// lowest cells at one height is let off when a cell beside it, at that height, is of the same
  /// support and is not one of them: the support goes on down there. An abutment has no cap.
  static Set<Position> unsupported(CheckCells cells) {
    var supports = new TreeMap<Integer, Set<Position>>();
    for (Position at : cells.set().keySet()) {
      OptionalInt rank = cells.support(at);
      if (rank.isPresent()) {
        supports.computeIfAbsent(rank.getAsInt(), _ -> new HashSet<>()).add(at);
      }
    }

    var gaps = new TreeSet<Position>();
    for (Map.Entry<Integer, Set<Position>> support : supports.entrySet()) {
      Set<Position> of = support.getValue();
      var hanging = new HashSet<Position>();
      for (Position at : of) {
        if (!of.contains(CheckCells.up(at, -1)) && !grounded(cells, at)) {
          hanging.add(at);
        }
      }
      gaps.addAll(CheckCells.abutment(support.getKey()) ? hanging : uncarried(of, hanging));
    }
    return gaps;
  }

  private static boolean grounded(CheckCells cells, Position lowest) {
    Position under = CheckCells.up(lowest, -1);
    while (cells.whole(under)) {
      under = CheckCells.up(under, -1);
    }
    for (int deep = 0; deep < BEARING_DEEP; deep++) {
      if (!bears(cells, CheckCells.up(under, -deep))) {
        return false;
      }
    }
    return true;
  }

  private static boolean bears(CheckCells cells, Position at) {
    CheckWorld world = cells.request().world();
    if (at.y() < world.bottom()) {
      return true;
    }
    return !cells.removed().contains(at)
        && cells.block(at).filter(state -> world.bears().test(state.block())).isPresent();
  }

  /// The hanging cells whose stretch at their height touches no other cell of the support.
  private static Set<Position> uncarried(Set<Position> support, Set<Position> hanging) {
    var carried = new HashSet<Position>();
    var seeds = new ArrayDeque<Position>();
    for (Position at : hanging) {
      if (CheckCells.beside(at).stream()
          .anyMatch(next -> support.contains(next) && !hanging.contains(next))) {
        carried.add(at);
        seeds.add(at);
      }
    }
    while (!seeds.isEmpty()) {
      for (Position next : CheckCells.beside(seeds.remove())) {
        if (hanging.contains(next) && carried.add(next)) {
          seeds.add(next);
        }
      }
    }
    var uncarried = new HashSet<>(hanging);
    uncarried.removeAll(carried);
    return uncarried;
  }

  /// The set cells that no path through faces joins to a support or an abutment. The path may run
  /// through the carried deck.
  static List<Position> floating(CheckCells cells) {
    var reached = new HashSet<Position>();
    var next = new ArrayDeque<Position>();
    for (Position at : cells.set().keySet()) {
      if (cells.support(at).isPresent()) {
        reached.add(at);
        next.add(at);
      }
    }
    while (!next.isEmpty()) {
      Position at = next.remove();
      var faces = new ArrayList<>(CheckCells.beside(at));
      faces.add(CheckCells.up(at, 1));
      faces.add(CheckCells.up(at, -1));
      for (Position face : faces) {
        if (cells.whole(face) && reached.add(face)) {
          next.add(face);
        }
      }
    }
    return cells.set().keySet().stream().filter(at -> !reached.contains(at)).toList();
  }
}
