package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// Finds the deck of a bridge and the line in its middle, and takes the deck's cross-section out of
/// the grid. What it takes is what stands at the same place at most stations: the surface across
/// the deck's width, the full rows under it and what stands on it.
final class DeckReader {
  /// The fewest blocks of a layer that reads as a deck, and the fewest stations of one.
  private static final int LEAST_STATIONS = 8;

  /// The share of the stations that has to have a block at a place for it to be of the deck.
  private static final int COMMON_PERCENT = 60;

  /// The share of the deck's width that a row under the surface has to fill to be of the deck.
  private static final int ROW_PERCENT = 80;

  /// The share of the stations at which something stands on a parapet's column.
  private static final int PARAPET_PERCENT = 80;

  /// The most columns that the deck takes beyond the ones that can be walked, on each side.
  private static final int MOST_EDGE = 16;

  /// The most a cross-section reaches over and under the surface.
  private static final int OVER = 16;

  private static final int UNDER = 16;

  /// The longest repeat that is looked for.
  private static final int MOST_BAY = 32;

  /// The deck, the line and the blocks in the line's coordinates.
  ///
  /// @param grid every built block between the ends of the line, the deck's taken
  /// @param deck the deck's cross-section
  /// @param course the lanes of the line
  /// @param first the station of the course where the structure begins
  /// @param curved whether part of the deck was left out because the line bends
  /// @param differing the blocks of the deck that are not the ones of its cross-section
  /// @param steps the stations where an edge steps inward
  record Reading(
      Grid grid,
      Deck deck,
      Course course,
      int first,
      boolean curved,
      List<Position> differing,
      List<Integer> steps) {
    /// The block of the line at a station of the structure, at the height of the deck there.
    Position line(int station) {
      Position at = course.centre(first + station);
      return new Position(at.x(), grid.surface(station), at.z());
    }
  }

  private DeckReader() {}

  static Reading read(Scene scene) {
    NavigableSet<Position> layer = Walkable.deck(scene);
    if (layer.size() < LEAST_STATIONS) {
      throw nothing(scene, "Nothing built here can be walked as the deck of a bridge.");
    }
    Straight straight = Straight.of(layer);
    if (straight == null) {
      throw nothing(
          scene,
          "Copy style reads bridges along x or z so far, and no stretch of this deck that runs so"
              + " is "
              + Straight.LEAST_STRETCH
              + " blocks long. It leaves such a line on a slant or a bend.");
    }
    Course course = Course.of(straight);
    if (course.length() + 1 < LEAST_STATIONS) {
      throw nothing(
          scene,
          "The widest layer that can be walked is shorter than "
              + LEAST_STATIONS
              + " blocks, too short to read as a bridge.");
    }

    var walked = new TreeMap<Integer, List<int[]>>();
    for (Position at : layer) {
      int[] found = course.locate(at);
      if (found != null) {
        walked
            .computeIfAbsent(found[0], station -> new ArrayList<>())
            .add(new int[] {found[1], Math.toIntExact(at.y())});
      }
    }
    int[] surface = surface(walked, course.length());
    settle(surface, grid(scene, course, 0, new int[surface.length]), walked);
    Grid whole = grid(scene, course, 0, surface);
    int[] columns = columns(whole, walked);
    int[] ends = ends(scene, whole, course, columns);
    if (ends[1] - ends[0] + 1 < LEAST_STATIONS) {
      throw nothing(scene, "The layer that can be walked lies on the ground, so it is no bridge.");
    }

    int[] stretch = java.util.Arrays.copyOfRange(surface, ends[0], ends[1] + 1);
    Grid grid = grid(scene, course, ends[0], stretch);
    var section = section(grid, columns);
    // A column can be walked at the ends, as on the walls under them, and hold nothing of the
    // section: the width that a bridge writes is that of what the section draws.
    // An empty section has no edge keys. Let the bridge check report the discontinuous deck.
    var across = section.keySet().stream().mapToInt(Spot::o).summaryStatistics();
    int left = across.getMin();
    int right = across.getMax();
    var differing = take(grid, section);
    var steps = steps(grid, section, left, right);
    Deck deck = new Deck(left, right, section, bay(grid, section, steps));
    return new Reading(
        grid,
        deck,
        course,
        ends[0],
        straight.curved(),
        differing,
        steps.stream().map(At::t).distinct().toList());
  }

  /// An inward step stands only where the original edge is empty at that height. Check the whole
  /// row against the original blocks, including those already taken by the section, before leaving
  /// any of it out of the copy. Even one overlap keeps the whole row for the other readers.
  private static NavigableSet<At> steps(
      Grid grid, NavigableMap<Spot, BlockState> section, int left, int right) {
    var rows = new TreeMap<Spot, List<Cell>>();
    for (Cell cell : grid.open()) {
      Spot spot = Spot.of(cell.at());
      if (spot.dy() > 0 && spot.o() > left && spot.o() < right) {
        rows.computeIfAbsent(spot, key -> new ArrayList<>()).add(cell);
      }
    }

    var filled = new TreeSet<At>();
    rows.forEach((spot, row) -> {
      // A middle row can be within reach of both edges. Keep it if either has a second row.
      var edges = new ArrayList<Integer>();
      for (int edge : new int[] {left, right}) {
        if (Math.abs(spot.o() - edge) <= 2 && section.containsKey(new Spot(edge, spot.dy()))) {
          if (row.stream().anyMatch(cell -> grid.get(cell.at().t(), edge, spot.dy()) != null)) {
            return;
          }
          edges.add(edge);
        }
      }
      for (int edge : edges) {
        for (Cell cell : row) {
          grid.leave(cell.at());
          filled.add(new At(cell.at().t(), edge, spot.dy()));
        }
      }
    });
    return filled;
  }

  private static Unreadable nothing(Scene scene, String reason) {
    return new Unreadable(reason, Grid.around(scene.built().keySet()));
  }

  /// The height of the surface at each station, followed from the one before: that of most walked
  /// blocks near the line within one block of it, and that of the station before where there are
  /// none. A rib or a cable that can be walked too is so not taken for the deck.
  private static int[] surface(NavigableMap<Integer, List<int[]>> walked, int length) {
    var surface = new int[length + 1];
    int last = level(walked.firstEntry().getValue());
    for (int station = 0; station <= length; station++) {
      int before = last;
      List<int[]> near =
          walked.getOrDefault(station, List.of()).stream()
              .filter(at -> Math.abs(at[1] - before) <= 1)
              .toList();
      if (!near.isEmpty()) {
        last = level(near);
      }
      surface[station] = last;
    }
    return surface;
  }

  /// Takes the surface down off what stands on the road. Such a thing is a short bump of at least
  /// two blocks that comes back down to where it rose from, or runs off one end of the line, with
  /// the road still whole beneath it. A climb does not come back, and the crest of a humped deck is
  /// one block over what is beside it.
  ///
  /// @param level the built blocks at their own heights
  private static void settle(int[] surface, Grid level, NavigableMap<Integer, List<int[]>> walked) {
    var lefts = new ArrayList<Integer>();
    var rights = new ArrayList<Integer>();
    walked
        .values()
        .forEach(found -> {
          lefts.add(found.stream().mapToInt(at -> at[0]).min().orElseThrow());
          rights.add(found.stream().mapToInt(at -> at[0]).max().orElseThrow());
        });
    int left = Tally.most(lefts) + 1;
    int right = Tally.most(rights) - 1;
    int most = Aside.along(surface.length - 1);
    for (int first = 0; first < surface.length; first++) {
      int road = first == 0 ? surface[first] : surface[first - 1];
      // At the first station the road is what lies after the bump.
      for (int end = first; first == 0 && end < Math.min(most, surface.length); end++) {
        road = Math.min(road, surface[end]);
      }
      int last = bump(surface, first, road);
      if (last >= first
          && last - first < most
          && whole(surface, level, first, last, road, left, right)) {
        java.util.Arrays.fill(surface, first, last + 1, road);
      }
    }
  }

  /// The last station of the run over a height that starts at a station, or one before it where the
  /// station is not over the height.
  private static int bump(int[] surface, int first, int road) {
    int last = first - 1;
    while (last + 1 < surface.length && surface[last + 1] > road) {
      last++;
    }
    return last;
  }

  /// Whether a run rises two blocks or more, comes back down to the road where the line goes on,
  /// and has the road whole beneath it at every station.
  private static boolean whole(
      int[] surface, Grid level, int first, int last, int road, int left, int right) {
    boolean back = last + 1 == surface.length || surface[last + 1] == road;
    int highest = 0;
    for (int station = first; station <= last; station++) {
      highest = Math.max(highest, surface[station] - road);
      back &= across(level, station, road, left, right);
    }
    return back && highest >= 2;
  }

  /// Whether a station has a block in every column from one to another at a height.
  private static boolean across(Grid level, int station, int height, int left, int right) {
    for (int o = left; o <= right; o++) {
      if (level.get(station, o, height) == null) {
        return false;
      }
    }
    return left <= right;
  }

  /// The height of most of a station's walked blocks, of those next to the line where it has any.
  private static int level(List<int[]> walked) {
    List<int[]> middle = walked.stream().filter(at -> Math.abs(at[0]) <= 1).toList();
    return Tally.most((middle.isEmpty() ? walked : middle).stream().map(at -> at[1]).toList());
  }

  private static Grid grid(Scene scene, Course course, int first, int[] surface) {
    var grid = new Grid(surface);
    var grounded = scene.grounded();
    for (var entry : scene.built().entrySet()) {
      Position at = entry.getKey();
      int[] found = course.locate(at);
      int station = found == null ? -1 : found[0] - first;
      if (found == null || station < 0 || station > grid.length()) {
        grid.beyond(at);
        continue;
      }
      BlockState foundState = entry.getValue();
      BlockState usual = scene.usual().apply(foundState.block());
      var state = Turned.of(foundState, usual, course.eastward());
      var kept = Turned.of(foundState, usual, true);
      int height = Math.toIntExact(at.y()) - surface[station];
      grid.add(new Cell(new At(station, found[1], height), state, kept, at, grounded.contains(at)));
    }
    return grid;
  }

  /// The outermost columns of the deck: those that can be walked at most stations, and beside them
  /// the columns at the deck's height up to the first that something stands on.
  private static int[] columns(Grid grid, NavigableMap<Integer, List<int[]>> walked) {
    var lefts = new ArrayList<Integer>();
    var rights = new ArrayList<Integer>();
    walked
        .values()
        .forEach(found -> {
          lefts.add(found.stream().mapToInt(at -> at[0]).min().orElseThrow());
          rights.add(found.stream().mapToInt(at -> at[0]).max().orElseThrow());
        });
    return new int[] {outward(grid, Tally.most(lefts), -1), outward(grid, Tally.most(rights), 1)};
  }

  /// The outermost column of the deck on one side: the outermost column farther than one from the
  /// line on which something stands at nearly every station, as a parapet does, reached over
  /// columns at the deck's height. Where the side has none, the columns at the deck's height.
  private static int outward(Grid grid, int edge, int side) {
    int parapet = 0;
    for (int away = 1; away <= MOST_EDGE && common(grid, side * away, 0); away++) {
      if (away > 1 && seen(grid, side * away, 1) * 100 >= (grid.length() + 1) * PARAPET_PERCENT) {
        parapet = side * away;
      }
    }
    if (parapet != 0) {
      return parapet;
    }
    int column = edge;
    for (int step = 0; step < MOST_EDGE && common(grid, column + side, 0); step++) {
      column += side;
    }
    return column;
  }

  private static boolean common(Grid grid, int o, int dy) {
    return seen(grid, o, dy) * 100 >= (grid.length() + 1) * COMMON_PERCENT;
  }

  /// The number of stations with a block at a place of the cross-section.
  private static int seen(Grid grid, int o, int dy) {
    int found = 0;
    for (int station = 0; station <= grid.length(); station++) {
      found += grid.get(station, o, dy) == null ? 0 : 1;
    }
    return found;
  }

  /// The first and last station of the structure: the line's, without the ends where the whole deck
  /// lies on natural ground, as a road does before it reaches a bridge.
  private static int[] ends(Scene scene, Grid grid, Course course, int[] columns) {
    int first = 0;
    int last = course.length();
    while (first < last && lies(scene, grid, first, columns)) {
      first++;
    }
    while (last > first && lies(scene, grid, last, columns)) {
      last--;
    }
    // A deck between two banks that nothing stands under is held by them, so a station of it on
    // each stays.
    if (first > 0 && last < course.length() && !stoodUnder(grid, first, last)) {
      first--;
      last++;
    }
    return new int[] {first, last};
  }

  private static boolean stoodUnder(Grid grid, int first, int last) {
    return grid.open().stream()
        .anyMatch(cell ->
            cell.grounded()
                && cell.at().dy() < 0
                && cell.at().t() >= first
                && cell.at().t() <= last);
  }

  private static boolean lies(Scene scene, Grid grid, int station, int[] columns) {
    for (int across = columns[0]; across <= columns[1]; across++) {
      Cell cell = grid.get(station, across, 0);
      if (cell == null) {
        continue;
      }
      Position under = new Position(cell.where().x(), cell.where().y() - 1, cell.where().z());
      Ground ground = scene.world().apply(under);
      if (ground != Ground.ROCK && ground != Ground.SOIL) {
        return false;
      }
    }
    return true;
  }

  private static NavigableMap<Spot, BlockState> section(Grid grid, int[] columns) {
    var section = new TreeMap<Spot, BlockState>();
    int width = columns[1] - columns[0] + 1;
    for (int dy = 0; dy >= -UNDER; dy--) {
      var row = new TreeMap<Spot, BlockState>();
      for (int across = columns[0]; across <= columns[1]; across++) {
        if (common(grid, across, dy)) {
          row.put(new Spot(across, dy), usual(grid, across, dy));
        }
      }
      if (dy < 0 && row.size() * 100 < width * ROW_PERCENT) {
        break;
      }
      section.putAll(row);
    }
    for (int across = columns[0]; across <= columns[1]; across++) {
      for (int dy = 1; dy <= OVER && common(grid, across, dy); dy++) {
        section.put(new Spot(across, dy), usual(grid, across, dy));
      }
    }
    return section;
  }

  /// The block that stands at a place at most stations. Count a supported double with the matching
  /// top slabs seen at this place, even where the supports outnumber the open spans.
  private static BlockState usual(Grid grid, int o, int dy) {
    var cells = new ArrayList<Cell>();
    var states = new TreeMap<String, BlockState>();
    for (int station = 0; station <= grid.length(); station++) {
      Cell cell = grid.get(station, o, dy);
      if (cell != null) {
        cells.add(cell);
        states.put(Turned.written(cell.state()), cell.state());
      }
    }

    var written = new ArrayList<String>();
    for (Cell cell : cells) {
      String candidate = Turned.written(asTop(grid, cell));
      written.add(states.containsKey(candidate) ? candidate : Turned.written(cell.state()));
    }
    return requireNonNull(states.get(Tally.most(written)));
  }

  /// The smallest number of stations after which nine in ten cross-sections come again. Only for
  /// this comparison, fill the edge at a step with the block the copy draws there.
  private static int bay(
      Grid grid, NavigableMap<Spot, BlockState> section, NavigableSet<At> filled) {
    var sections = new ArrayList<String>();
    for (int station = 0; station <= grid.length(); station++) {
      var text = new StringBuilder();
      for (Spot spot : section.keySet()) {
        Cell cell = grid.get(station, spot.o(), spot.dy());
        BlockState state = cell == null ? null : sectionState(grid, cell, section.get(spot));
        if (cell == null && filled.contains(new At(station, spot.o(), spot.dy()))) {
          state = section.get(spot);
        }
        text.append(state == null ? "." : Turned.written(state)).append(' ');
      }
      sections.add(text.toString());
    }
    for (int bay = 1; bay <= MOST_BAY && bay < sections.size(); bay++) {
      int alike = 0;
      for (int station = bay; station < sections.size(); station++) {
        alike += sections.get(station).equals(sections.get(station - bay)) ? 1 : 0;
      }
      if (alike * 10 >= (sections.size() - bay) * 9) {
        return bay;
      }
    }
    return 1;
  }

  /// Only a matching top slab in the section explains the double. A deck of doubles keeps them.
  static BlockState sectionState(Grid grid, Cell cell, BlockState usual) {
    return usual.equals(asTop(grid, cell)) ? usual : cell.state();
  }

  /// The top slab that could have made this double at a contact. Keep the other properties and
  /// leave a double with nothing under it alone.
  private static BlockState asTop(Grid grid, Cell cell) {
    BlockState found = cell.state();
    At at = cell.at();
    if (!found.property("type", "").equals("double")
        || grid.get(at.t(), at.o(), at.dy() - 1) == null) {
      return found;
    }
    var properties = new TreeMap<>(found.properties());
    properties.put("type", "top");
    return new BlockState(found.block(), properties);
  }

  /// Takes every block at a place of the cross-section, and gives those that are of another block
  /// than it has there.
  private static List<Position> take(Grid grid, NavigableMap<Spot, BlockState> section) {
    var differing = new ArrayList<Position>();
    for (Cell cell : grid.open()) {
      BlockState held = section.get(Spot.of(cell.at()));
      if (held != null) {
        grid.claim(cell.at());
        if (!held.equals(sectionState(grid, cell, held))) {
          differing.add(cell.where());
        }
      }
    }
    return differing;
  }
}
