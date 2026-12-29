package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// The built blocks in the coordinates of the line, and which of them no reader has taken yet. Each
/// reader takes the blocks it explains, so what is left at the end is what nothing placed.
final class Grid {
  private final int length;
  private final int[] surface;
  private final TreeMap<At, Cell> all = new TreeMap<>();
  private final TreeMap<At, Cell> open = new TreeMap<>();

  /// The blocks that a reader has taken and that the type does not draw.
  private final Set<At> left = new HashSet<>();

  /// The blocks of the boxes that lie beyond either end of the line.
  private final List<Position> beyond = new ArrayList<>();

  /// @param surface the height of the deck's surface by station
  Grid(int[] surface) {
    this.length = surface.length - 1;
    this.surface = surface.clone();
  }

  void add(Cell cell) {
    all.put(cell.at(), cell);
    open.put(cell.at(), cell);
  }

  void beyond(Position at) {
    beyond.add(at);
  }

  List<Position> beyond() {
    return beyond;
  }

  /// The number of the last station.
  int length() {
    return length;
  }

  /// The height of the deck's surface at a station.
  int surface(int station) {
    return surface[station];
  }

  /// Whether the deck steps down from this station to a neighbor.
  boolean stepsDown(int station) {
    int height = surface[station];
    return station > 0 && surface[station - 1] < height
        || station < length && surface[station + 1] < height;
  }

  /// The block at a place, taken or not, or null.
  @Nullable Cell get(int t, int o, int dy) {
    return all.get(new At(t, o, dy));
  }

  /// The block at a place that no reader has taken, or null.
  @Nullable Cell open(int t, int o, int dy) {
    return open.get(new At(t, o, dy));
  }

  void claim(At at) {
    open.remove(at);
  }

  /// Takes a block that is explained and that the type does not draw, as one of a part.
  void leave(At at) {
    open.remove(at);
    left.add(at);
  }

  /// Whether the type draws the block at a place: a reader has taken it and not left it.
  boolean drawn(At at) {
    return !open.containsKey(at) && !left.contains(at);
  }

  /// Every block that no reader has taken, in order.
  List<Cell> open() {
    return new ArrayList<>(open.values());
  }

  /// Every block, in order.
  Iterable<Cell> all() {
    return all.values();
  }

  /// The box around some cells.
  static Box around(Iterable<Position> cells) {
    Position min = null;
    Position max = null;
    for (Position at : cells) {
      min =
          min == null
              ? at
              : new Position(
                  Math.min(min.x(), at.x()), Math.min(min.y(), at.y()), Math.min(min.z(), at.z()));
      max =
          max == null
              ? at
              : new Position(
                  Math.max(max.x(), at.x()), Math.max(max.y(), at.y()), Math.max(max.z(), at.z()));
    }
    return new Box(requireNonNull(min), requireNonNull(max));
  }
}
