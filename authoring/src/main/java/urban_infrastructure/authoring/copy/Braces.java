package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.extension.api.space.BlockState;
import org.jspecify.annotations.Nullable;

/// Finds the braces among what is left: the lines across the deck, the upright lines between two
/// things over each other, and the sloped lines of a web. It takes their blocks.
final class Braces {
  /// The fewest blocks of a line across.
  private static final int LEAST_ACROSS = 3;

  /// The farthest below or above the thing it is tied to that a crossbeam is read.
  private static final int NEAR = 1;

  private final Grid grid;
  private final Anchors anchors;

  /// The stations seen, and the lines seen, of each kind of line.
  private final Map<Kind, Held> found = new LinkedHashMap<>();

  /// What the lines that one record can lay have in common.
  private record Kind(String role, Bracing.Ends ends, int over, String block) {}

  /// The lines of one kind.
  private static final class Held {
    private final NavigableSet<Integer> stations = new TreeSet<>();
    private final List<Bracing.Seen> lines = new ArrayList<>();
    private final List<BlockState> joints = new ArrayList<>();

    /// Those of its lines that are across and that no support holds.
    private final List<Across> across = new ArrayList<>();
  }

  private Braces(Grid grid, Anchors anchors) {
    this.grid = grid;
    this.anchors = anchors;
  }

  static List<Bracing> read(Grid grid, Anchors anchors) {
    return read(grid, anchors, () -> {});
  }

  /// @param watch run at each station of the search for sloped lines, and throws to end it
  static List<Bracing> read(Grid grid, Anchors anchors, Runnable watch) {
    var braces = new Braces(grid, anchors);
    braces.across();
    braces.upright();
    new Webs(grid, anchors, braces, watch).read();
    return braces.records();
  }

  /// Notes a line of a kind that starts at a station.
  void note(
      String role,
      Bracing.Ends ends,
      int over,
      BlockState block,
      int station,
      Band band,
      List<BlockState> joints) {
    Held held = held(new Kind(role, ends, over, Turned.written(block)));
    held.stations.add(station);
    held.lines.add(new Bracing.Seen(band, block));
    held.joints.addAll(joints);
  }

  private Held held(Kind kind) {
    return found.computeIfAbsent(kind, key -> new Held());
  }

  /// A line across the deck at one station and height.
  private record Across(int station, int height, int from, int to, BlockState block) {}

  private void across() {
    var lines = new LinkedHashMap<Span, List<Across>>();
    for (Across line : rows()) {
      lines
          .computeIfAbsent(
              new Span(line.height(), line.from(), line.to(), Turned.written(line.block())),
              span -> new ArrayList<>())
          .add(line);
    }
    lines.values().forEach(this::note);
  }

  /// What the lines across that one record can lay have in common.
  private record Span(int height, int from, int to, String block) {}

  private List<Across> rows() {
    var lines = new ArrayList<Across>();
    var rows = new TreeMap<String, TreeMap<Integer, Cell>>();
    for (Cell cell : grid.open()) {
      String row = cell.at().t() + " " + cell.at().dy() + " " + Turned.written(cell.state());
      rows.computeIfAbsent(row, key -> new TreeMap<>()).put(cell.at().o(), cell);
    }
    rows.values().forEach(row -> row(row, lines));
    return lines;
  }

  /// The lines of one row: its runs of blocks side by side that reach over the middle of the deck,
  /// each carried one block on into what takes the same block.
  private void row(TreeMap<Integer, Cell> row, List<Across> lines) {
    var columns = new ArrayList<>(row.keySet());
    int start = 0;
    for (int i = 1; i <= columns.size(); i++) {
      if (i < columns.size() && columns.get(i) == columns.get(i - 1) + 1) {
        continue;
      }
      Cell first = requireNonNull(row.get(columns.get(start)));
      int from = carried(first, columns.get(start), -1);
      int to = carried(first, columns.get(i - 1), 1);
      int middle = anchors.deck().left() + anchors.deck().right();
      if (to - from + 1 >= LEAST_ACROSS && 2 * from < middle && 2 * to > middle) {
        for (int k = start; k < i; k++) {
          grid.claim(requireNonNull(row.get(columns.get(k))).at());
        }
        lines.add(new Across(first.at().t(), first.at().dy(), from, to, first.state()));
      }
      start = i;
    }
  }

  private int carried(Cell like, int column, int side) {
    Cell next = grid.get(like.at().t(), column + side, like.at().dy());
    return next != null && next.state().equals(like.state()) ? column + side : column;
  }

  /// Notes the lines of one span: those at all the stations of a support they lie between are laid
  /// at each of them, and the others between members or between lines of the deck.
  private void note(List<Across> lines) {
    var rest = new TreeMap<Integer, Across>();
    lines.forEach(line -> rest.put(line.station(), line));
    for (int i = 0; i < anchors.supports().size(); i++) {
      var support = new Anchor.OnSupport(i);
      List<Integer> stations = anchors.supports().get(i).stations();
      if (rest.keySet().containsAll(stations)
          && stations.stream()
              .allMatch(station -> between(requireNonNull(rest.get(station)), support))) {
        for (int station : stations) {
          Across line = requireNonNull(rest.remove(station));
          // A support has a height at each of its own stations.
          int up = line.height() - requireNonNull(anchors.height(support, station));
          note(line, new Bracing.Ends(support, line.from(), up, support, line.to(), up, "any"));
        }
      }
    }
    rest.values()
        .forEach(line -> {
          Bracing.Ends ends = ends(line);
          note(line, ends);
          held(new Kind("crossbeam", ends, 0, Turned.written(line.block()))).across.add(line);
        });
  }

  private void note(Across line, Bracing.Ends ends) {
    note("crossbeam", ends, 0, line.block(), line.station(), Band.FLAT, List.of());
  }

  private boolean between(Across line, Anchor.OnSupport support) {
    return support.equals(beside(line, line.from())) && support.equals(beside(line, line.to()));
  }

  /// What a line across that no support holds is tied to: a member on each side, else two lines of
  /// the deck that build nothing.
  private Bracing.Ends ends(Across line) {
    var from = member(line, line.from());
    var to = member(line, line.to());
    if (from != null && to != null) {
      // Only a member that runs at the station is found.
      int fromUp = line.height() - requireNonNull(anchors.height(from, line.station()));
      int toUp = line.height() - requireNonNull(anchors.height(to, line.station()));
      if (fromUp == toUp) {
        return new Bracing.Ends(from, line.from(), fromUp, to, line.to(), toUp, "any");
      }
    }
    return new Bracing.Ends(
        new Anchor.OnDeck(line.from(), line.height()),
        line.from(),
        0,
        new Anchor.OnDeck(line.to(), line.height()),
        line.to(),
        0,
        "any");
  }

  private Anchor.@Nullable OnSupport beside(Across line, int column) {
    for (int o : new int[] {column, column < 0 ? column - 1 : column + 1}) {
      var found = anchors.support(new At(line.station(), o, line.height()));
      if (found != null) {
        return found;
      }
    }
    return null;
  }

  private Anchor.@Nullable OnMember member(Across line, int column) {
    Anchor.OnMember best = null;
    int off = NEAR + 1;
    int outward = column < 0 ? column - 1 : column + 1;
    for (int i = 0; i < anchors.members().size(); i++) {
      Member member = anchors.members().get(i);
      boolean here = column >= member.o() && column <= member.to();
      boolean there = outward >= member.o() && outward <= member.to();
      if ((here || there) && member.runsAt(line.station())) {
        int away = Math.abs(line.height() - member.topAt(line.station()));
        if (away < off) {
          off = away;
          best = new Anchor.OnMember(i);
        }
      }
    }
    return best;
  }

  /// The upright lines: a run of one block in one column at one station, with none beside it along
  /// the line, between something over it and something under it.
  private void upright() {
    for (Cell cell : grid.open()) {
      At at = cell.at();
      if (grid.open(at.t(), at.o(), at.dy() - 1) != null && like(cell, 0, -1)) {
        continue;
      }
      int high = at.dy();
      while (like(cell, 0, high + 1 - at.dy())) {
        high++;
      }
      if (alone(cell, high)) {
        upright(cell, high);
      }
    }
  }

  private boolean like(Cell cell, int along, int up) {
    At at = cell.at();
    Cell other = grid.open(at.t() + along, at.o(), at.dy() + up);
    return other != null && other.state().equals(cell.state());
  }

  private boolean alone(Cell cell, int high) {
    for (int height = cell.at().dy(); height <= high; height++) {
      for (int up = -1; up <= 1; up++) {
        int rise = height - cell.at().dy() + up;
        if (like(cell, -1, rise) || like(cell, 1, rise)) {
          return false;
        }
      }
    }
    return true;
  }

  private void upright(Cell cell, int high) {
    At at = cell.at();
    Anchor over = anchors.at(new At(at.t(), at.o(), high + 1));
    Anchor under = under(new At(at.t(), at.o(), at.dy() - 1));
    if (over == null || under == null || over.equals(under) || over instanceof Anchor.OnDeck) {
      return;
    }
    for (int height = at.dy(); height <= high; height++) {
      grid.claim(new At(at.t(), at.o(), height));
    }
    String role = at.dy() > 0 ? "hanger" : "post";
    var ends = new Bracing.Ends(over, at.o(), 0, under, at.o(), 0, "above");
    note(role, ends, 0, cell.state(), at.t(), Band.STEEP, List.of());
  }

  /// What an upright line stands on. One that runs into a support goes on to the member behind it,
  /// where there is one.
  private @Nullable Anchor under(At at) {
    Anchor first = anchors.at(at);
    if (first instanceof Anchor.OnSupport) {
      for (int height = at.dy() - 1; grid.get(at.t(), at.o(), height) != null; height--) {
        if (anchors.at(new At(at.t(), at.o(), height)) instanceof Anchor.OnMember member) {
          return member;
        }
      }
    }
    return first;
  }

  /// One record for each kind of line, or one for each of its places where no spacing lays them.
  private List<Bracing> records() {
    var records = new ArrayList<Bracing>();
    found.forEach((kind, held) -> {
      int length = grid.length();
      int[] from = anchors.stretch(kind.ends().from(), length);
      int[] to = anchors.stretch(kind.ends().to(), length);
      int[] stretch = {Math.max(from[0], to[0]), Math.min(from[1], to[1])};
      BlockState joint = held.joints.isEmpty() ? null : usual(held.joints);
      Bracing.Crosshead crosshead = crosshead(held);
      for (Bracing.Places places : places(kind, held, stretch)) {
        records.add(new Bracing(kind.role(), kind.ends(), places, held.lines, joint, crosshead));
      }
    });
    return records;
  }

  /// The lines of a kind as a crosshead: across with no support holding them, level, at every
  /// station of a support and at no other. Null for other kinds.
  private Bracing.@Nullable Crosshead crosshead(Held held) {
    if (held.across.isEmpty()) {
      return null;
    }
    // The columns are those of the kind's ends. The height can differ where a member climbs.
    Across first = held.across.getFirst();
    boolean level = held.across.stream().allMatch(line -> line.height() == first.height());
    var stations = List.copyOf(held.stations);
    for (int i = 0; level && i < anchors.supports().size(); i++) {
      if (anchors.supports().get(i).stations().equals(stations)) {
        return new Bracing.Crosshead(i, first.from(), first.to(), first.height(), first.block());
      }
    }
    return null;
  }

  private List<Bracing.Places> places(Kind kind, Held held, int[] stretch) {
    if (kind.ends().from() instanceof Anchor.OnSupport on
        && on.equals(kind.ends().to())
        && held.stations.containsAll(anchors.supports().get(on.support()).stations())) {
      return List.of(new Bracing.Places.Along());
    }
    return Fit.of(
        held.stations,
        stretch,
        kind.over(),
        grid.length(),
        (from, to) -> hidden(kind.ends(), from, to));
  }

  /// Whether every block of a line between two ends is already there, or it has none.
  private boolean hidden(Bracing.Ends ends, int from, int to) {
    Integer start = anchors.height(ends.from(), from);
    Integer end = anchors.height(ends.to(), to);
    if (start == null || end == null) {
      return true;
    }
    int high = start + ends.fromUp();
    int low = end + ends.toUp();
    if (ends.where().equals("above") && high <= low
        || ends.where().equals("below") && high >= low) {
      return true;
    }
    if (ends.fromColumn() != ends.toColumn()) {
      for (int across = ends.fromColumn(); across <= ends.toColumn(); across++) {
        if (grid.get(from, across, high) == null) {
          return false;
        }
      }
      return true;
    }
    int rise = low - high;
    int steps = Math.max(Math.abs(rise), Math.abs(to - from));
    for (int i = 1; i < steps; i++) {
      int station = from + Math.floorDiv(2 * (to - from) * i + steps, 2 * steps);
      int height = high + Math.floorDiv(2 * rise * i + steps, 2 * steps);
      if (grid.get(station, ends.fromColumn(), height) == null) {
        return false;
      }
    }
    return true;
  }

  private static BlockState usual(List<BlockState> states) {
    var written = new ArrayList<String>();
    var held = new TreeMap<String, BlockState>();
    for (BlockState state : states) {
      written.add(Turned.written(state));
      held.put(written.getLast(), state);
    }
    return requireNonNull(held.get(Tally.most(written)));
  }
}
