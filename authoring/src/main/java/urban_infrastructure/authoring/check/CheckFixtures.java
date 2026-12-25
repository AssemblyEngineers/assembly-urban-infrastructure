package urban_infrastructure.authoring.check;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Position;

/// The rows about parts that are placed one by one and the runs between them. The tags of the cells
/// say whose they are: a part's cell is tagged `part/` and the part's number, and a run's cell
/// `link/` and, for each run through it, the numbers of the two parts it joins with `:` between
/// them, the runs apart by `,`. Two cells that share a face are of one piece.
final class CheckFixtures {
  private static final String PART = "part";

  private static final String LINK = "link";

  private CheckFixtures() {}

  /// The lowest cells of each piece of parts that do not lie on a solid cell: a block of the host,
  /// or one of the world that bears.
  static List<Position> unsupported(CheckCells cells) {
    var parts = new HashSet<Position>();
    owned(cells, PART).values().forEach(parts::addAll);
    var unsupported = new ArrayList<Position>();
    for (List<Position> piece : pieces(parts)) {
      long lowest = piece.stream().mapToLong(Position::y).min().orElseThrow();
      piece.stream()
          .filter(at -> at.y() == lowest && !solid(cells, CheckCells.up(at, -1)))
          .forEach(unsupported::add);
    }
    return unsupported;
  }

  private static boolean solid(CheckCells cells, Position at) {
    if (cells.request().carried().contains(at)) {
      return true;
    }
    return !cells.set().containsKey(at)
        && !cells.removed().contains(at)
        && cells
            .block(at)
            .filter(state -> cells.request().world().bears().test(state.block()))
            .isPresent();
  }

  /// The cells of each run that does not meet its two parts where it ends. Each run is judged by
  /// its own cells and its own parts, whatever other runs and parts it touches.
  static List<Position> loose(CheckCells cells) {
    Map<String, Set<Position>> parts = owned(cells, PART);
    var loose = new LinkedHashSet<Position>();
    owned(cells, LINK)
        .forEach((joins, run) -> {
          String[] ends = joins.split(":");
          if (!meets(
              run, parts.getOrDefault(ends[0], Set.of()), parts.getOrDefault(ends[1], Set.of()))) {
            loose.addAll(run);
          }
        });
    return List.copyOf(loose);
  }

  /// Whether a run is one piece that shares a face with both of its parts, and whether each of its
  /// ends, a cell with at most one more of the run on its faces, shares one with either.
  private static boolean meets(Set<Position> run, Set<Position> from, Set<Position> to) {
    boolean reaches =
        run.stream().anyMatch(at -> beside(at, from))
            && run.stream().anyMatch(at -> beside(at, to));
    return reaches
        && pieces(run).size() == 1
        && run.stream()
            .filter(at -> CheckCells.faces(at).stream().filter(run::contains).count() < 2)
            .allMatch(at -> beside(at, from) || beside(at, to));
  }

  private static boolean beside(Position at, Set<Position> part) {
    return CheckCells.beside(at).stream().anyMatch(part::contains);
  }

  /// The cells of each part or run of a kind, by what their tags name.
  private static Map<String, Set<Position>> owned(CheckCells cells, String kind) {
    var owned = new TreeMap<String, Set<Position>>();
    String start = kind + "/";
    cells
        .set()
        .forEach((at, cell) -> {
          String tag = cell.part().orElseThrow().tag();
          if (tag.startsWith(start)) {
            for (String one : tag.substring(start.length()).split(",")) {
              owned.computeIfAbsent(one, _ -> new HashSet<>()).add(at);
            }
          }
        });
    return owned;
  }

  private static List<List<Position>> pieces(Set<Position> cells) {
    var left = new HashSet<>(cells);
    var pieces = new ArrayList<List<Position>>();
    var next = new ArrayDeque<Position>();
    while (!left.isEmpty()) {
      var piece = new ArrayList<Position>();
      Position start = left.iterator().next();
      left.remove(start);
      next.add(start);
      while (!next.isEmpty()) {
        Position at = next.remove();
        piece.add(at);
        for (Position face : CheckCells.faces(at)) {
          if (left.remove(face)) {
            next.add(face);
          }
        }
      }
      pieces.add(piece);
    }
    return pieces;
  }
}
