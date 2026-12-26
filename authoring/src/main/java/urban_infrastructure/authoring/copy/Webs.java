package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.BlockState;

/// The sloped lines of a web: straight lines of blocks in one column from something under them to
/// something over them. The lines that are filled best are taken first, and a block beside a line
/// that is taken is one of its joints.
final class Webs {
  /// The share of a line's places that has to have its block.
  private static final int FILLED_PERCENT = 75;

  /// The share of a line's blocks that no line taken before may have.
  private static final int OWN_PERCENT = 60;

  /// The farthest along the line that a sloped line ends.
  private static final int MOST_OVER = 32;

  private final Grid grid;
  private final Anchors anchors;
  private final Braces braces;

  Webs(Grid grid, Anchors anchors, Braces braces) {
    this.grid = grid;
    this.anchors = anchors;
    this.braces = braces;
  }

  /// A line that could be one: its ends, its places between them, and the blocks of it that are
  /// there.
  private record Line(
      Bracing.Ends ends,
      int station,
      int over,
      int rise,
      List<At> path,
      List<At> blocks,
      int places) {
    int filled() {
      return blocks.size() * 1000 / places;
    }
  }

  void read() {
    var open = new TreeMap<Integer, List<Cell>>();
    grid.open()
        .forEach(
            cell -> open.computeIfAbsent(cell.at().o(), column -> new ArrayList<>()).add(cell));
    open.forEach(this::column);
  }

  private void column(int column, List<Cell> cells) {
    var lines = new ArrayList<Line>();
    List<Anchor> anchorable = anchorable(column);
    for (Anchor low : anchorable) {
      for (Anchor high : anchorable) {
        if (!low.equals(high)) {
          lines(column, low, high, lines);
        }
      }
    }
    lines.sort(
        Comparator.comparingInt(Line::filled)
            .reversed()
            .thenComparing(Comparator.comparingInt((Line line) -> line.blocks().size()).reversed())
            .thenComparingInt(line -> Math.abs(line.over()))
            .thenComparingInt(Line::station));
    var taken = new HashSet<At>();
    var chosen = new ArrayList<Line>();
    for (Line line : lines) {
      long own = line.blocks().stream().filter(at -> !taken.contains(at)).count();
      if (own * 100 >= (long) line.blocks().size() * OWN_PERCENT) {
        taken.addAll(line.blocks());
        chosen.add(line);
      }
    }
    var joints = joints(cells, chosen, taken);
    for (int i = 0; i < chosen.size(); i++) {
      note(chosen.get(i), joints.get(i));
    }
  }

  private List<Anchor> anchorable(int column) {
    var found = new ArrayList<Anchor>();
    for (int i = 0; i < anchors.members().size(); i++) {
      Member member = anchors.members().get(i);
      if (column >= member.o() && column <= member.to()) {
        found.add(new Anchor.OnMember(i));
      }
    }
    anchors.deck().section().keySet().stream()
        .filter(spot -> spot.o() == column)
        .mapToInt(Spot::dy)
        .max()
        .ifPresent(height -> found.add(new Anchor.OnDeck(column, height)));
    return found;
  }

  private void lines(int column, Anchor low, Anchor high, List<Line> lines) {
    for (int station = 0; station <= grid.length(); station++) {
      Integer from = anchors.height(low, station);
      if (from == null) {
        continue;
      }
      for (int over = -MOST_OVER; over <= MOST_OVER; over++) {
        Integer to = anchors.height(high, station + over);
        if (over != 0 && to != null && to - from > 1) {
          var ends = new Bracing.Ends(low, column, 0, high, column, 0, "any");
          line(ends, station, over, from, to - from, column, lines);
        }
      }
    }
  }

  /// Adds a line where enough of its places between the two ends have a block that is still free.
  private void line(
      Bracing.Ends ends, int station, int over, int from, int rise, int column, List<Line> lines) {
    int steps = Math.max(rise, Math.abs(over));
    var path = new ArrayList<At>();
    var blocks = new ArrayList<At>();
    int places = 0;
    for (int i = 1; i < steps; i++) {
      int along = station + Math.floorDiv(2 * over * i + steps, 2 * steps);
      int height = from + Math.floorDiv(2 * rise * i + steps, 2 * steps);
      path.add(new At(along, column, height));
      if (grid.get(along, column, height) != null && grid.open(along, column, height) == null) {
        continue;
      }
      places++;
      if (grid.open(along, column, height) != null) {
        blocks.add(new At(along, column, height));
      }
      if ((places - blocks.size()) * 100 > steps * (100 - FILLED_PERCENT)) {
        return;
      }
    }
    if (places >= 2 && blocks.size() * 100 >= places * FILLED_PERCENT) {
      lines.add(new Line(ends, station, over, rise, path, blocks, places));
    }
  }

  /// The blocks of a column that are of no line but stand beside one, along the line.
  private List<List<BlockState>> joints(List<Cell> cells, List<Line> chosen, Set<At> taken) {
    var joints = new ArrayList<List<BlockState>>();
    chosen.forEach(line -> joints.add(new ArrayList<>()));
    for (Cell cell : cells) {
      At at = cell.at();
      if (taken.contains(at)) {
        continue;
      }
      for (int i = 0; i < chosen.size(); i++) {
        List<At> path = chosen.get(i).path();
        if (path.contains(new At(at.t() - 1, at.o(), at.dy()))
            || path.contains(new At(at.t() + 1, at.o(), at.dy()))) {
          joints.get(i).add(cell.state());
          grid.claim(at);
          break;
        }
      }
    }
    return joints;
  }

  private void note(Line line, List<BlockState> joints) {
    var states = new ArrayList<String>();
    var held = new TreeMap<String, BlockState>();
    for (At at : line.blocks()) {
      BlockState state = grid.get(at.t(), at.o(), at.dy()).state();
      states.add(Turned.written(state));
      held.put(states.getLast(), state);
    }
    line.blocks().forEach(grid::claim);
    BlockState seen = held.get(Tally.most(states));
    braces.note(
        "web",
        line.ends(),
        line.over(),
        // A kit writes a sloped block as it climbs eastward, and a line that falls turns it.
        line.over() < 0 ? Turned.back(seen) : seen,
        line.station(),
        Band.of(line.rise(), line.over()),
        joints);
  }
}
