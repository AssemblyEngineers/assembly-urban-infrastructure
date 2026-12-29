package urban_infrastructure.authoring.check;

import static java.util.Objects.requireNonNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Position;

/// The row about the deck, read as the highest of its cells in each column.
final class CheckDeck {
  /// The most columns that a gap inside the deck has. A larger area that the deck closes around is
  /// the inside of a loop of its line.
  private static final int HOLE_COLUMNS = 64;

  private CheckDeck() {}

  /// The columns that the deck has to cover and does not, the cells of the deck in a gap, the cells
  /// of every step larger than the design allows between two columns that share a side, those of
  /// every piece but the largest of a deck without gaps, and the missing cells of every hole. A
  /// structure without a deck fails with all its cells too.
  static Collection<Position> broken(CheckCells cells) {
    var tops = new HashMap<Position, Long>();
    for (Position at : cells.deck()) {
      tops.merge(column(at), at.y(), Math::max);
    }
    var broken = new ArrayList<Position>();
    if (tops.isEmpty()) {
      broken.addAll(cells.set().keySet());
    }
    for (Position station : cells.request().deckColumns()) {
      if (!tops.containsKey(column(station))) {
        broken.add(station);
      }
    }
    var gaps = new HashSet<Position>();
    cells.request().gapColumns().forEach(at -> gaps.add(column(at)));
    cells.deckParts().filter(at -> gaps.contains(column(at))).forEach(broken::add);
    CheckMembers.Asked asked = cells.members().asked();
    broken.addAll(steps(tops, asked.maxStep()));
    // A deck with gaps is in the pieces that its gaps leave. On a slant a stretch of a station or
    // two is columns that do not even share a side, so only what has no gap is held to one piece.
    if (gaps.isEmpty()) {
      broken.addAll(loosePieces(tops, asked.maxStep()));
    }
    broken.addAll(holes(tops, gaps));
    return broken;
  }

  private static List<Position> steps(Map<Position, Long> tops, long most) {
    var steps = new ArrayList<Position>();
    tops.forEach((column, top) -> {
      for (Position next : CheckCells.beside(column)) {
        Long other = tops.get(next);
        if (other != null && Math.abs(other - top) > most) {
          steps.add(at(column, top));
        }
      }
    });
    return steps;
  }

  /// The top cells of the pieces that are left when the largest is taken out, the one with the
  /// lowest cell where two are as large. Two columns are of one piece when they share a side and
  /// their tops differ by no more than a step may be.
  private static List<Position> loosePieces(Map<Position, Long> tops, long most) {
    var pieces = new ArrayList<List<Position>>();
    var seen = new HashSet<Position>();
    for (Position start : new TreeMap<>(tops).keySet()) {
      if (seen.add(start)) {
        pieces.add(piece(start, tops, seen, most));
      }
    }
    Comparator<List<Position>> largest = Comparator.comparingInt(List::size);
    pieces.sort(
        largest
            .reversed()
            .thenComparing(piece -> piece.stream().min(Position::compareTo).orElseThrow()));
    return pieces.stream().skip(1).flatMap(List::stream).toList();
  }

  private static List<Position> piece(
      Position start, Map<Position, Long> tops, Set<Position> seen, long most) {
    var piece = new ArrayList<Position>();
    var next = new ArrayDeque<>(List.of(start));
    while (!next.isEmpty()) {
      Position column = next.remove();
      long top = requireNonNull(tops.get(column));
      piece.add(at(column, top));
      for (Position side : CheckCells.beside(column)) {
        Long other = tops.get(side);
        if (other != null && Math.abs(other - top) <= most && seen.add(side)) {
          next.add(side);
        }
      }
    }
    return piece;
  }

  /// The missing cells of the areas of at most [#HOLE_COLUMNS] columns that the deck closes around,
  /// each at the lowest height of the deck beside it. The rim of a gap is an edge of the deck, so
  /// an area that reaches a gap is no hole.
  private static List<Position> holes(Map<Position, Long> tops, Set<Position> gaps) {
    var holes = new ArrayList<Position>();
    var seen = new HashSet<Position>();
    var outside = new HashSet<Position>(gaps);
    for (Position column : tops.keySet()) {
      for (Position start : CheckCells.beside(column)) {
        if (!tops.containsKey(start) && !seen.contains(start) && !outside.contains(start)) {
          hole(start, tops, seen, outside, holes);
        }
      }
    }
    return holes;
  }

  private static void hole(
      Position start,
      Map<Position, Long> tops,
      Set<Position> seen,
      Set<Position> outside,
      List<Position> holes) {
    var area = new HashSet<Position>(List.of(start));
    var next = new ArrayDeque<>(List.of(start));
    long beside = Long.MAX_VALUE;
    boolean open = false;
    while (!next.isEmpty() && !open) {
      for (Position side : CheckCells.beside(next.remove())) {
        Long top = tops.get(side);
        if (top != null) {
          beside = Math.min(beside, top);
        } else if (outside.contains(side)) {
          open = true;
        } else if (area.add(side)) {
          next.add(side);
        }
      }
      open |= area.size() > HOLE_COLUMNS;
    }

    seen.addAll(area);
    if (open) {
      outside.addAll(area);
      return;
    }
    for (Position column : area) {
      holes.add(at(column, beside));
    }
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  private static Position at(Position column, long height) {
    return new Position(column.x(), height, column.z());
  }
}
