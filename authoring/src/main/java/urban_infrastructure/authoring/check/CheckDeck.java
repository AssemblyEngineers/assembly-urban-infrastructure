package urban_infrastructure.authoring.check;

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

  /// The columns that the deck has to cover and does not, the cells of every step of two blocks or
  /// more between two columns that share a side, those of every piece of the deck but the largest,
  /// and the missing cells of every hole. A structure without a deck fails with all its cells too,
  /// and one that sets no cell with every column, whatever deck it carries.
  static Collection<Position> broken(CheckCells cells) {
    var tops = new HashMap<Position, Long>();
    for (Position at : cells.deck()) {
      tops.merge(column(at), at.y(), Math::max);
    }
    var broken = new ArrayList<Position>();
    if (tops.isEmpty()) {
      broken.addAll(cells.set().keySet());
    }
    boolean nothing = cells.set().isEmpty();
    for (Position station : cells.request().deckColumns()) {
      if (nothing || !tops.containsKey(column(station))) {
        broken.add(station);
      }
    }
    broken.addAll(steps(tops));
    broken.addAll(loosePieces(tops));
    broken.addAll(holes(tops));
    return broken;
  }

  private static List<Position> steps(Map<Position, Long> tops) {
    var steps = new ArrayList<Position>();
    tops.forEach((column, top) -> {
      for (Position next : CheckCells.beside(column)) {
        Long other = tops.get(next);
        if (other != null && Math.abs(other - top) >= 2) {
          steps.add(at(column, top));
        }
      }
    });
    return steps;
  }

  /// The top cells of the pieces that are left when the largest is taken out, the one with the
  /// lowest cell where two are as large. Two columns are of one piece when they share a side and
  /// their tops differ by one at most.
  private static List<Position> loosePieces(Map<Position, Long> tops) {
    var pieces = new ArrayList<List<Position>>();
    var seen = new HashSet<Position>();
    for (Position start : new TreeMap<>(tops).keySet()) {
      if (seen.add(start)) {
        pieces.add(piece(start, tops, seen));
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
      Position start, Map<Position, Long> tops, Set<Position> seen) {
    var piece = new ArrayList<Position>();
    var next = new ArrayDeque<>(List.of(start));
    while (!next.isEmpty()) {
      Position column = next.remove();
      long top = tops.get(column);
      piece.add(at(column, top));
      for (Position side : CheckCells.beside(column)) {
        Long other = tops.get(side);
        if (other != null && Math.abs(other - top) <= 1 && seen.add(side)) {
          next.add(side);
        }
      }
    }
    return piece;
  }

  /// The missing cells of the areas of at most [#HOLE_COLUMNS] columns that the deck closes around,
  /// each at the lowest height of the deck beside it.
  private static List<Position> holes(Map<Position, Long> tops) {
    var holes = new ArrayList<Position>();
    var seen = new HashSet<Position>();
    var outside = new HashSet<Position>();
    for (Position column : tops.keySet()) {
      for (Position start : CheckCells.beside(column)) {
        if (!tops.containsKey(start) && !seen.contains(start)) {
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
