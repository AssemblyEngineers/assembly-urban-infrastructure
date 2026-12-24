package urban_infrastructure.authoring.check;

import static urban_infrastructure.authoring.check.CheckCells.air;
import static urban_infrastructure.authoring.check.CheckCells.beside;
import static urban_infrastructure.authoring.check.CheckCells.faces;
import static urban_infrastructure.authoring.check.CheckCells.holdsWater;
import static urban_infrastructure.authoring.check.CheckCells.up;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.extension.api.space.Position;

/// The rows about what holds a structure up.
final class CheckSupports {
  /// How many blocks of rock, one under the other, make the ground bear.
  private static final int BEARING_DEEP = 3;

  private CheckSupports() {}

  /// The lowest cells of the columns of supports and abutments that do not reach bearing, and the
  /// cells of the caps that nothing holds.
  static Set<Position> unsupported(CheckCells cells) {
    var columns = new TreeMap<Integer, Set<Position>>();
    var caps = new TreeMap<Integer, Set<Position>>();
    for (Position at : cells.set().keySet()) {
      cells
          .support(at)
          .ifPresent(of -> {
            var into = of.cap() ? caps : columns;
            into.computeIfAbsent(of.rank(), _ -> new HashSet<>()).add(at);
          });
    }

    var unsupported = new TreeSet<Position>();
    columns.forEach((rank, column) -> unsupported.addAll(gaps(cells, rank, column)));
    caps.forEach(
        (rank, cap) -> unsupported.addAll(loose(cells, cap, columns.getOrDefault(rank, Set.of()))));
    return unsupported;
  }

  /// The lowest cells of the columns of one support, or of the abutments, that have a gap under
  /// them. A column goes down through the other cells of the whole to the first block of the world,
  /// which has to bear.
  private static List<Position> gaps(CheckCells cells, int rank, Set<Position> column) {
    var gaps = new ArrayList<Position>();
    for (Position at : column) {
      if (!column.contains(up(at, -1)) && !grounded(cells, at)) {
        gaps.add(at);
      }
    }
    if (CheckCells.abutment(rank)) {
      gaps.removeIf(at -> leans(cells, column, at));
    }
    return gaps;
  }

  /// Whether a column of an abutment that ends short of rock rests on ground all the same: what is
  /// directly under it is neither air nor water, and it shares a side with a column of the abutment
  /// that does reach rock.
  private static boolean leans(CheckCells cells, Set<Position> abutments, Position lowest) {
    Position under = ground(cells, lowest);
    return !cells.removed().contains(under)
        && cells.block(under).filter(state -> !air(state) && !holdsWater(state)).isPresent()
        && beside(lowest).stream()
            .anyMatch(next -> abutments.contains(next) && grounded(cells, next));
  }

  /// The cells of the stretches of one support's caps that nothing holds. A stretch is held by a
  /// column of its support that it shares a face with, by the deck or the rest of the structure
  /// above it, or by bearing rock that it lies on. A support without a column is held by rock
  /// alone.
  private static List<Position> loose(CheckCells cells, Set<Position> cap, Set<Position> columns) {
    var loose = new ArrayList<Position>();
    var seen = new HashSet<Position>();
    for (Position start : cap) {
      if (!seen.add(start)) {
        continue;
      }
      var stretch = new ArrayList<Position>(List.of(start));
      for (int i = 0; i < stretch.size(); i++) {
        for (Position next : faces(stretch.get(i))) {
          if (cap.contains(next) && seen.add(next)) {
            stretch.add(next);
          }
        }
      }
      boolean held =
          stretch.stream().anyMatch(at -> onRock(cells, at))
              || !columns.isEmpty()
                  && stretch.stream().anyMatch(at -> hung(cells, cap, columns, at));
      if (!held) {
        loose.addAll(stretch);
      }
    }
    return loose;
  }

  /// Whether a cell of a cap shares a face with a column of its support, or with another cell of
  /// the whole above it.
  private static boolean hung(
      CheckCells cells, Set<Position> cap, Set<Position> columns, Position at) {
    Position above = up(at, 1);
    return cells.whole(above) && !cap.contains(above)
        || faces(at).stream().anyMatch(columns::contains);
  }

  /// Whether bearing rock lies directly under a cell.
  private static boolean onRock(CheckCells cells, Position at) {
    return !cells.whole(up(at, -1)) && grounded(cells, at);
  }

  /// The first block under a cell that is no cell of the whole.
  private static Position ground(CheckCells cells, Position at) {
    Position under = up(at, -1);
    while (cells.whole(under)) {
      under = up(under, -1);
    }
    return under;
  }

  private static boolean grounded(CheckCells cells, Position lowest) {
    Position under = ground(cells, lowest);
    for (int deep = 0; deep < BEARING_DEEP; deep++) {
      if (!bears(cells, up(under, -deep))) {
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

  /// The set cells that no path through faces joins to a column of a support, an abutment or
  /// bearing ground. The path may run through the carried deck.
  static List<Position> floating(CheckCells cells) {
    var reached = new HashSet<Position>();
    for (Position at : cells.set().keySet()) {
      if (cells.support(at).filter(of -> !of.cap()).isPresent()) {
        reach(cells, at, reached);
      }
    }
    // The ground is read only under what no column holds, so that a change to it elsewhere under
    // the structure leaves the solve current.
    var whole = new TreeSet<Position>(cells.set().keySet());
    whole.addAll(cells.request().carried());
    for (Position at : whole) {
      if (!reached.contains(at) && onRock(cells, at)) {
        reach(cells, at, reached);
      }
    }
    return cells.set().keySet().stream().filter(at -> !reached.contains(at)).toList();
  }

  private static void reach(CheckCells cells, Position from, Set<Position> reached) {
    if (!reached.add(from)) {
      return;
    }
    var next = new ArrayDeque<Position>(List.of(from));
    while (!next.isEmpty()) {
      for (Position face : faces(next.remove())) {
        if (cells.whole(face) && reached.add(face)) {
          next.add(face);
        }
      }
    }
  }
}
