package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// What stands on the ground under or beside the deck: the walls under its ends, the legs of its
/// supports with their caps and footings. It takes their blocks.
final class Standing {
  /// The most that the height of one support changes between two of its stations.
  private static final int STEP = 2;

  /// The most blocks high that something on the ground which holds nothing can be without being
  /// read as a support: a slab or a kerb lies there.
  private static final int MOST_LYING = 2;

  /// The most columns that a footing is read to reach past its leg.
  private static final int MOST_FOOTING_OUT = 4;

  private final Grid grid;
  private final Deck deck;
  private final Scene scene;
  private final List<Leg> legs = new ArrayList<>();
  private final List<Abutment> abutments = new ArrayList<>();

  /// The blocks of the legs that are not the block their leg is written with there.
  private final List<Cell> others = new ArrayList<>();

  /// The wall under one end of the deck.
  ///
  /// @param start whether it is at the first station
  /// @param rock whether it stands on rock
  record Abutment(boolean start, BlockState block, int thick, boolean rock) {}

  /// @param legs the legs, station by station and left to right
  /// @param abutments the walls under the ends of the deck
  /// @param others the blocks of the legs that are not the block their leg is written with there
  record Found(List<Leg> legs, List<Abutment> abutments, List<Cell> others) {}

  private Standing(Grid grid, Deck deck, Scene scene) {
    this.grid = grid;
    this.deck = deck;
    this.scene = scene;
  }

  static Found read(Grid grid, Deck deck, Scene scene) {
    var standing = new Standing(grid, deck, scene);
    standing.abutment(true);
    standing.abutment(false);
    for (int[] stretch : standing.stretches()) {
      standing.support(stretch[0], stretch[1]);
    }
    return new Found(standing.legs, standing.abutments, standing.others);
  }

  /// The runs of stations at which something stands on the ground, cut where its height changes by
  /// more than a step, as where a tower stands against an anchorage.
  private List<int[]> stretches() {
    var tops = new TreeMap<Integer, Integer>();
    for (Cell cell : grid.open()) {
      if (cell.grounded()) {
        tops.merge(cell.at().t(), cell.at().dy(), Math::max);
      }
    }
    var stretches = new ArrayList<int[]>();
    tops.forEach((station, top) -> {
      if (stretches.isEmpty()
          || stretches.getLast()[1] < station - 1
          || Math.abs(top - requireNonNull(tops.get(station - 1))) > STEP) {
        stretches.add(new int[] {station, station, top});
      } else {
        stretches.getLast()[1] = station;
        stretches.getLast()[2] = Math.max(stretches.getLast()[2], top);
      }
    });
    return joined(stretches);
  }

  /// A short and low stretch is the footing that reaches out past a support, and goes with it.
  private static List<int[]> joined(List<int[]> stretches) {
    var joined = new ArrayList<int[]>();
    for (int[] stretch : stretches) {
      int[] before = joined.isEmpty() ? null : joined.getLast();
      if (before != null
          && before[1] == stretch[0] - 1
          && (footing(before, stretch) || footing(stretch, before))) {
        before[1] = stretch[1];
        before[2] = Math.max(before[2], stretch[2]);
      } else {
        joined.add(stretch.clone());
      }
    }
    return joined;
  }

  private static boolean footing(int[] low, int[] high) {
    return low[2] < high[2] && low[1] - low[0] < MOST_FOOTING_OUT;
  }

  /// Takes the wall under one end: the stations from that end at which every column of the deck is
  /// filled directly under it. It is taken before the supports are read.
  private void abutment(boolean start) {
    int under = deck.soffit() - 1;
    var stations = new ArrayList<Integer>();
    for (int k = 0; k <= grid.length(); k++) {
      int station = start ? k : grid.length() - k;
      if (!filled(station, under)) {
        break;
      }
      stations.add(station);
    }
    var cells = new ArrayList<Cell>();
    for (Cell cell : grid.open()) {
      if (stations.contains(cell.at().t())
          && cell.at().o() >= deck.left()
          && cell.at().o() <= deck.right()
          && cell.at().dy() <= under) {
        cells.add(cell);
      }
    }
    if (cells.isEmpty()) {
      return;
    }
    BlockState block = usual(cells);
    cells.stream()
        .filter(cell -> cell.block().equals(block.block()))
        .forEach(cell -> grid.claim(cell.at()));
    abutments.add(new Abutment(start, block, stations.size(), rock(cells)));
  }

  /// Whether a station is filled across the deck at a height, and stands on the ground under most
  /// of it: a girder that rests on the wall is not itself on the ground.
  private boolean filled(int station, int height) {
    int grounded = 0;
    for (int across = deck.left(); across <= deck.right(); across++) {
      Cell cell = grid.get(station, across, height);
      if (cell == null) {
        return false;
      }
      grounded += cell.grounded() ? 1 : 0;
    }
    return grounded * 2 >= deck.width();
  }

  private void support(int first, int last) {
    Leg.Cap cap = cap(first, last);
    var lanes = new TreeMap<Integer, List<Cell>>();
    for (Cell cell : grid.open()) {
      if (cell.grounded() && cell.at().t() >= first && cell.at().t() <= last) {
        lanes.computeIfAbsent(cell.at().o(), across -> new ArrayList<>()).add(cell);
      }
    }
    for (List<List<Cell>> range : ranges(lanes)) {
      leg(range, cap);
    }
  }

  /// The beam across the deck that the legs of a support hold: the full rows of one block directly
  /// under the deck at the support's middle station, over rows that are narrower. A row of two
  /// blocks is the legs running up with something beside them, which a cap cannot say.
  private Leg.@Nullable Cap cap(int first, int last) {
    int middle = (first + last) / 2;
    int under = deck.soffit() - 1;
    int deep = 0;
    Cell beam = grid.open(middle, deck.left(), under);
    while (beam != null && full(middle, under - deep, beam.block())) {
      deep++;
    }
    if (deep == 0 || !anyUnder(middle, under - deep)) {
      return null;
    }
    var cells = new ArrayList<Cell>();
    for (Cell cell : grid.open()) {
      if (cell.at().t() >= first
          && cell.at().t() <= last
          && cell.at().dy() <= under
          && cell.at().dy() > under - deep) {
        cells.add(cell);
      }
    }
    BlockState block = usual(cells);
    int out = 0;
    for (Cell cell : cells) {
      if (cell.block().equals(block.block())) {
        out = Math.max(out, Math.max(deck.left() - cell.at().o(), cell.at().o() - deck.right()));
        grid.claim(cell.at());
      }
    }
    return new Leg.Cap(block, deep, out);
  }

  private boolean full(int station, int height, String block) {
    for (int across = deck.left(); across <= deck.right(); across++) {
      Cell cell = grid.open(station, across, height);
      if (cell == null || !cell.block().equals(block)) {
        return false;
      }
    }
    return true;
  }

  private boolean anyUnder(int station, int height) {
    for (int across = deck.left(); across <= deck.right(); across++) {
      if (grid.open(station, across, height) != null) {
        return true;
      }
    }
    return false;
  }

  /// The lanes of each leg of a support. A column at least half as high as the highest is a leg's,
  /// legs are columns side by side, and a lower column belongs to the nearest leg within a
  /// footing's reach.
  private static List<List<List<Cell>>> ranges(TreeMap<Integer, List<Cell>> lanes) {
    int highest = lanes.values().stream().mapToInt(List::size).max().orElse(0);
    var ranges = new ArrayList<List<List<Cell>>>();
    var spans = new ArrayList<int[]>();
    lanes.forEach((across, cells) -> {
      if (cells.size() * 2 < highest) {
        return;
      }
      if (spans.isEmpty() || spans.getLast()[1] < across - 1) {
        spans.add(new int[] {across, across});
        ranges.add(new ArrayList<>());
      }
      spans.getLast()[1] = across;
      ranges.getLast().add(cells);
    });
    lanes.forEach((across, cells) -> {
      if (cells.size() * 2 >= highest) {
        return;
      }
      int nearest = -1;
      int best = MOST_FOOTING_OUT + 1;
      for (int i = 0; i < spans.size(); i++) {
        int away = Math.max(spans.get(i)[0] - across, across - spans.get(i)[1]);
        if (away < best) {
          best = away;
          nearest = i;
        }
      }
      if (nearest >= 0) {
        ranges.get(nearest).add(cells);
      }
    });
    return ranges;
  }

  /// Reads one leg from its lanes: its shaft is what most of its rows have, and the rows at its
  /// foot that reach farther are its footing.
  private void leg(List<List<Cell>> lanes, Leg.@Nullable Cap cap) {
    var rows = new TreeMap<Integer, List<Cell>>();
    lanes.forEach(cells ->
        cells.forEach(
            cell -> rows.computeIfAbsent(cell.at().dy(), height -> new ArrayList<>()).add(cell)));
    var shape = new Shape(rows);
    List<Cell> footed = footed(shape, rows);
    var shaft = new ArrayList<Cell>();
    rows.values().forEach(row -> row.stream().filter(shape::inside).forEach(shaft::add));
    if (shaft.isEmpty()) {
      return;
    }
    List<Cell> above = shaft.stream().filter(cell -> !footed.contains(cell)).toList();
    Leg.Lower lower = lower(above);
    List<Cell> plain = above.isEmpty() ? shaft : above;
    BlockState block =
        usual(
            lower == null
                ? plain
                : above.stream().filter(cell -> cell.at().dy() > lower.top()).toList());
    // Banded or mixed, a leg ends with whichever of its blocks is the highest.
    int top = shaft.stream().mapToInt(cell -> cell.at().dy()).max().orElseThrow();
    if (top - rows.firstKey() < MOST_LYING && !holds(shape, top)) {
      return;
    }
    Leg.Footing footing = footing(shape, footed);
    claim(shape, rows.values(), footed, block, lower, footing);
    // What is of its block above something that lies on it is the support's too.
    for (Cell cell : grid.open()) {
      At at = cell.at();
      if (shape.inside(cell) && at.dy() <= top && cell.block().equals(block.block())) {
        grid.claim(at);
      }
    }
    legs.add(
        new Leg(
            shape.left,
            shape.right - shape.left + 1,
            shape.first,
            shape.last,
            top,
            block,
            lower,
            cap,
            footing,
            rock(shaft)));
  }

  /// The blocks of the rows at the foot of a leg that reach past its shaft.
  private static List<Cell> footed(Shape shape, TreeMap<Integer, List<Cell>> rows) {
    var footed = new ArrayList<Cell>();
    for (var row : rows.values()) {
      if (shape.reach(row) == 0) {
        break;
      }
      footed.addAll(row);
    }
    return footed;
  }

  private Leg.@Nullable Footing footing(Shape shape, List<Cell> footed) {
    if (footed.isEmpty()) {
      return null;
    }
    List<Cell> ring = footed.stream().filter(cell -> !shape.inside(cell)).toList();
    return new Leg.Footing(usual(ring), shape.out(ring), depth(ring));
  }

  /// Takes the blocks of a leg's footing and shaft, and notes those that it is not written with.
  /// What stands beside the shaft above its footing is not the leg's, and is left to be read.
  private void claim(
      Shape shape,
      Collection<List<Cell>> rows,
      List<Cell> footed,
      BlockState block,
      Leg.@Nullable Lower lower,
      Leg.@Nullable Footing footing) {
    for (var row : rows) {
      for (Cell cell : row) {
        if (footed.contains(cell) || shape.inside(cell)) {
          grid.claim(cell.at());
          BlockState drawn =
              footed.contains(cell)
                  ? requireNonNull(footing).block() // A footed leg has a footing.
                  : lower != null && cell.at().dy() <= lower.top() ? lower.block() : block;
          if (!cell.block().equals(drawn.block())) {
            others.add(cell);
          }
        }
      }
    }
  }

  /// The lower part of a leg whose material changes once with the height: every row below one
  /// height is nearly all of one block, and every row from there up of another. Null for a leg of
  /// one block, or of blocks that are mixed some other way.
  private static Leg.@Nullable Lower lower(List<Cell> cells) {
    var rows = new TreeMap<Integer, List<Cell>>();
    cells.forEach(
        cell -> rows.computeIfAbsent(cell.at().dy(), height -> new ArrayList<>()).add(cell));
    var below = new ArrayList<Cell>();
    int changes = 0;
    int top = 0;
    String last = null;
    for (var row : rows.entrySet()) {
      BlockState most = usual(row.getValue());
      long alike =
          row.getValue().stream().filter(cell -> cell.block().equals(most.block())).count();
      if (alike * 10 < row.getValue().size() * 9L) {
        return null;
      }
      if (last != null && !last.equals(most.block())) {
        changes++;
      }
      if (changes == 0) {
        below.addAll(row.getValue());
        top = row.getKey();
      }
      last = most.block();
    }
    return changes == 1 ? new Leg.Lower(usual(below), top) : null;
  }

  /// How deep a footing is: the number of its cells in most columns round the leg. Where the ground
  /// falls away a column reaches farther down to stand on it, which says nothing of the footing.
  private static int depth(List<Cell> ring) {
    var columns = new java.util.LinkedHashMap<List<Integer>, Integer>();
    ring.forEach(cell -> columns.merge(List.of(cell.at().o(), cell.at().t()), 1, Integer::sum));
    return Tally.most(new ArrayList<>(columns.values()));
  }

  /// Whether anything built lies directly on a leg.
  private boolean holds(Shape shape, int top) {
    for (int station = shape.first; station <= shape.last; station++) {
      for (int across = shape.left; across <= shape.right; across++) {
        if (grid.get(station, across, top + 1) != null) {
          return true;
        }
      }
    }
    return false;
  }

  /// The columns and stations of a leg's shaft: what most of its rows cover.
  private static final class Shape {
    private final int left;
    private final int right;
    private final int first;
    private final int last;

    private Shape(TreeMap<Integer, List<Cell>> rows) {
      var lefts = new ArrayList<Integer>();
      var rights = new ArrayList<Integer>();
      var firsts = new ArrayList<Integer>();
      var lasts = new ArrayList<Integer>();
      for (List<Cell> row : rows.values()) {
        lefts.add(row.stream().mapToInt(cell -> cell.at().o()).min().orElseThrow());
        rights.add(row.stream().mapToInt(cell -> cell.at().o()).max().orElseThrow());
        firsts.add(row.stream().mapToInt(cell -> cell.at().t()).min().orElseThrow());
        lasts.add(row.stream().mapToInt(cell -> cell.at().t()).max().orElseThrow());
      }
      this.left = Tally.most(lefts);
      this.right = Tally.most(rights);
      this.first = Tally.most(firsts);
      this.last = Tally.most(lasts);
    }

    private boolean inside(Cell cell) {
      return cell.at().o() >= left
          && cell.at().o() <= right
          && cell.at().t() >= first
          && cell.at().t() <= last;
    }

    /// How far a footing reaches past the shaft: what most of its four sides reach, since another
    /// footing can stand against one of them.
    private int out(List<Cell> ring) {
      var sides = new int[4];
      for (Cell cell : ring) {
        sides[0] = Math.max(sides[0], left - cell.at().o());
        sides[1] = Math.max(sides[1], cell.at().o() - right);
        sides[2] = Math.max(sides[2], first - cell.at().t());
        sides[3] = Math.max(sides[3], cell.at().t() - last);
      }
      return Tally.most(java.util.Arrays.stream(sides).filter(side -> side > 0).boxed().toList());
    }

    /// How far a row reaches past the shaft.
    private int reach(List<Cell> row) {
      int reach = 0;
      for (Cell cell : row) {
        int across = Math.max(left - cell.at().o(), cell.at().o() - right);
        int along = Math.max(first - cell.at().t(), cell.at().t() - last);
        reach = Math.max(reach, Math.max(across, along));
      }
      return reach;
    }
  }

  private boolean rock(List<Cell> cells) {
    Cell lowest = cells.getFirst();
    for (Cell cell : cells) {
      if (cell.at().dy() < lowest.at().dy()) {
        lowest = cell;
      }
    }
    Position at = lowest.where();
    return scene.world().apply(new Position(at.x(), at.y() - 1, at.z())) != Ground.SOIL;
  }

  /// The most frequent block of some cells, with its states as they stood.
  private static BlockState usual(List<Cell> cells) {
    var written = new ArrayList<String>();
    var states = new TreeMap<String, BlockState>();
    for (Cell cell : cells) {
      written.add(Turned.written(cell.kept()));
      states.put(written.getLast(), cell.kept());
    }
    return requireNonNull(states.get(Tally.most(written)));
  }
}
