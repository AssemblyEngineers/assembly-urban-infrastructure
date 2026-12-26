package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.TreeMap;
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
  record Reading(
      Grid grid, Deck deck, Course course, int first, boolean curved, List<Position> differing) {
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
          "The deck bends, and no straight stretch of it is "
              + Straight.LEAST_STRETCH
              + " blocks long. Put the box around a straighter part.");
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
    Grid whole = grid(scene, course, 0, surface);
    int[] columns = columns(whole, walked);
    int[] ends = ends(scene, whole, course, columns);
    if (ends[1] - ends[0] + 1 < LEAST_STATIONS) {
      throw nothing(scene, "The layer that can be walked lies on the ground, so it is no bridge.");
    }

    int[] stretch = java.util.Arrays.copyOfRange(surface, ends[0], ends[1] + 1);
    Grid grid = grid(scene, course, ends[0], stretch);
    Deck deck = section(grid, columns);
    var differing = take(grid, deck);
    return new Reading(grid, deck, course, ends[0], straight.curved(), differing);
  }

  private static Unreadable nothing(Scene scene, String reason) {
    return new Unreadable(reason, Grid.around(scene.built().keySet()));
  }

  /// The height of the surface at each station: that of most of its walked blocks, and that of the
  /// station before where it has none.
  private static int[] surface(NavigableMap<Integer, List<int[]>> walked, int length) {
    var surface = new int[length + 1];
    int last = walked.firstEntry().getValue().getFirst()[1];
    for (int station = 0; station <= length; station++) {
      List<int[]> found = walked.get(station);
      if (found != null) {
        last = Tally.most(found.stream().map(at -> at[1]).toList());
      }
      surface[station] = last;
    }
    return surface;
  }

  private static Grid grid(Scene scene, Course course, int first, int[] surface) {
    var grid = new Grid(surface);
    var grounded = scene.grounded();
    for (var entry : scene.built().entrySet()) {
      Position at = entry.getKey();
      int[] found = course.locate(at);
      int station = found == null ? -1 : found[0] - first;
      if (station < 0 || station > grid.length()) {
        grid.beyond(at);
        continue;
      }
      BlockState foundState = entry.getValue();
      var state = Turned.of(foundState, scene.usual().apply(foundState.block()), course.eastward());
      int height = Math.toIntExact(at.y()) - surface[station];
      grid.add(new Cell(new At(station, found[1], height), state, at, grounded.contains(at)));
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

  private static int outward(Grid grid, int edge, int side) {
    int column = edge;
    for (int step = 0; step < MOST_EDGE; step++) {
      if (!common(grid, column + side, 0)) {
        break;
      }
      column += side;
      if (common(grid, column, 1)) {
        break;
      }
    }
    return column;
  }

  private static boolean common(Grid grid, int o, int dy) {
    int found = 0;
    for (int station = 0; station <= grid.length(); station++) {
      found += grid.get(station, o, dy) == null ? 0 : 1;
    }
    return found * 100 >= (grid.length() + 1) * COMMON_PERCENT;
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
    return new int[] {first, last};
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

  private static Deck section(Grid grid, int[] columns) {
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
    return new Deck(columns[0], columns[1], section, bay(grid, section));
  }

  /// The block that stands at a place at most stations.
  private static BlockState usual(Grid grid, int o, int dy) {
    var written = new ArrayList<String>();
    var states = new TreeMap<String, BlockState>();
    for (int station = 0; station <= grid.length(); station++) {
      Cell cell = grid.get(station, o, dy);
      if (cell != null) {
        written.add(Turned.written(cell.state()));
        states.put(written.getLast(), cell.state());
      }
    }
    return states.get(Tally.most(written));
  }

  /// The smallest number of stations after which nine in ten cross-sections come again.
  private static int bay(Grid grid, NavigableMap<Spot, BlockState> section) {
    var sections = new ArrayList<String>();
    for (int station = 0; station <= grid.length(); station++) {
      var text = new StringBuilder();
      for (Spot spot : section.keySet()) {
        Cell cell = grid.get(station, spot.o(), spot.dy());
        text.append(cell == null ? "." : Turned.written(cell.state())).append(' ');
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

  /// Takes every block at a place of the cross-section, and gives those that are of another block
  /// than it has there.
  private static List<Position> take(Grid grid, Deck deck) {
    var differing = new ArrayList<Position>();
    for (Cell cell : grid.open()) {
      BlockState held = deck.section().get(Spot.of(cell.at()));
      if (held != null) {
        grid.claim(cell.at());
        if (!held.equals(cell.state())) {
          differing.add(cell.where());
        }
      }
    }
    return differing;
  }
}
