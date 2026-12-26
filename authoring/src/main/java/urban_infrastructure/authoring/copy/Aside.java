package urban_infrastructure.authoring.copy;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/// What is built in the box and is not of the bridge: a vehicle or a stack of crates on the road,
/// which rests on the surface between the edges of the deck, is too big to be a part and does not
/// run along the line, and the paving of a street below. It takes their blocks, so that they are
/// not read as members, braces or footings.
final class Aside {
  /// What [#along] is on a short bridge.
  private static final int LEAST_ALONG = 6;

  /// How far past the edges of the deck paving reaches at least, unless it runs along the line. No
  /// footing is read to reach as far past its support.
  private static final int PAST_DECK = 4;

  private Aside() {}

  /// The fewest stations of a thing on the road for it to run along the line, and so to be of the
  /// bridge.
  ///
  /// @param length the number of the line's last station
  static int along(int length) {
    return Math.max(LEAST_ALONG, (length + 1) / 5);
  }

  static List<Cell> read(Grid grid, Deck deck) {
    var over = new TreeMap<At, Cell>();
    for (Cell cell : grid.open()) {
      if (cell.at().dy() > 0 && cell.at().o() > deck.left() && cell.at().o() < deck.right()) {
        over.put(cell.at(), cell);
      }
    }
    int along = along(grid.length());

    var aside = new ArrayList<Cell>();
    while (!over.isEmpty()) {
      List<Cell> thing = Ornaments.thing(over);
      var stations = thing.stream().mapToInt(cell -> cell.at().t()).summaryStatistics();
      if (thing.stream().anyMatch(cell -> cell.at().dy() == 1)
          && !Ornaments.small(thing)
          && stations.getMax() - stations.getMin() + 1 < along) {
        thing.forEach(cell -> grid.leave(cell.at()));
        aside.addAll(thing);
      }
    }
    aside.addAll(paving(grid, deck));
    return aside;
  }

  /// The paving below a bridge: blocks below the deck that lie on the ground with nothing on them,
  /// side by side at one height, which spread well past the deck or run along half of the line.
  private static List<Cell> paving(Grid grid, Deck deck) {
    var lying = new TreeMap<At, Cell>();
    for (Cell cell : grid.open()) {
      At at = cell.at();
      if (at.dy() < 0
          && cell.grounded()
          && grid.get(at.t(), at.o(), at.dy() + 1) == null
          && grid.get(at.t(), at.o(), at.dy() - 1) == null) {
        lying.put(at, cell);
      }
    }

    var paving = new ArrayList<Cell>();
    while (!lying.isEmpty()) {
      List<Cell> thing = level(lying);
      var along = thing.stream().mapToInt(cell -> cell.at().t()).summaryStatistics();
      var across = thing.stream().mapToInt(cell -> cell.at().o()).summaryStatistics();
      if (across.getMin() < deck.left() - PAST_DECK
          || across.getMax() > deck.right() + PAST_DECK
          || (along.getMax() - along.getMin() + 1) * 2 >= grid.length() + 1) {
        thing.forEach(cell -> grid.leave(cell.at()));
        paving.addAll(thing);
      }
    }
    return paving;
  }

  /// Takes out of some blocks one and all that are joined to it side by side at its height.
  private static List<Cell> level(TreeMap<At, Cell> open) {
    var thing = new ArrayList<Cell>();
    var next = new ArrayDeque<Cell>();
    next.add(open.pollFirstEntry().getValue());
    while (!next.isEmpty()) {
      Cell cell = next.remove();
      thing.add(cell);
      At at = cell.at();
      var beside =
          List.of(
              new At(at.t() - 1, at.o(), at.dy()),
              new At(at.t() + 1, at.o(), at.dy()),
              new At(at.t(), at.o() - 1, at.dy()),
              new At(at.t(), at.o() + 1, at.dy()));
      for (At other : beside) {
        Cell found = open.remove(other);
        if (found != null) {
          next.add(found);
        }
      }
    }
    return thing;
  }
}
