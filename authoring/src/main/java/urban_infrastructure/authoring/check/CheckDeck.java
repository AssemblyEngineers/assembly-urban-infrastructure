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

  /// The columns that the deck has to cover and does not, the cells of every step larger than the
  /// design allows between two columns that share a side, those of every piece of the deck but the
  /// largest of each stretch between gaps, and the missing cells of every hole. A structure without
  /// a deck fails with all its cells too.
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
    CheckMembers.Asked asked = cells.members().asked();
    broken.addAll(steps(tops, asked.maxStep()));
    broken.addAll(loosePieces(tops, asked));
    broken.addAll(holes(tops));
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

  /// The top cells of the pieces that are left when the largest of each stretch of deck is taken
  /// out, the one with the lowest cell where two are as large. A deck without a gap is one stretch.
  /// Two columns are of one piece when they share a side and their tops differ by no more than a
  /// step may be.
  private static List<Position> loosePieces(Map<Position, Long> tops, CheckMembers.Asked asked) {
    var pieces = new ArrayList<List<Position>>();
    var seen = new HashSet<Position>();
    for (Position start : new TreeMap<>(tops).keySet()) {
      if (seen.add(start)) {
        pieces.add(piece(start, tops, seen, asked.maxStep()));
      }
    }
    Comparator<List<Position>> largest = Comparator.comparingInt(List::size);
    pieces.sort(
        largest
            .reversed()
            .thenComparing(piece -> piece.stream().min(Position::compareTo).orElseThrow()));

    var kept = new HashSet<List<Position>>();
    if (asked.stretches().isEmpty()) {
      pieces.stream().findFirst().ifPresent(kept::add);
    }
    for (Set<Position> stretch : asked.stretches()) {
      var columns = new HashSet<Position>();
      stretch.forEach(at -> columns.add(column(at)));
      pieces.stream()
          .filter(piece -> piece.stream().anyMatch(at -> columns.contains(column(at))))
          .findFirst()
          .ifPresent(kept::add);
    }
    return pieces.stream().filter(piece -> !kept.contains(piece)).flatMap(List::stream).toList();
  }

  private static List<Position> piece(
      Position start, Map<Position, Long> tops, Set<Position> seen, long most) {
    var piece = new ArrayList<Position>();
    var next = new ArrayDeque<>(List.of(start));
    while (!next.isEmpty()) {
      Position column = next.remove();
      long top = tops.get(column);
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
