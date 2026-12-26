package urban_infrastructure.authoring.copy;

import org.assemblyengine.extension.api.space.BlockState;

/// Something that runs along the line at a height that changes smoothly, such as a chord, a girder,
/// a rib or a cable.
///
/// @param state the block it is built of
/// @param o its leftmost column, as an offset to the right of the line
/// @param wide the number of columns
/// @param first the first station it runs at
/// @param top the height of its highest cell over the deck's surface, by station from `first`
/// @param deep the number of blocks down from there
record Member(BlockState state, int o, int wide, int first, int[] top, int deep) {
  int last() {
    return first + top.length - 1;
  }

  /// Whether it runs at a station.
  boolean runsAt(int station) {
    return station >= first && station <= last();
  }

  /// The height of its highest cell at a station it runs at.
  int topAt(int station) {
    return top[station - first];
  }

  /// The rightmost column.
  int to() {
    return o + wide - 1;
  }

  /// The least of its heights.
  int lowest() {
    int lowest = top[0];
    for (int height : top) {
      lowest = Math.min(lowest, height);
    }
    return lowest;
  }

  /// The greatest of its heights.
  int highest() {
    int highest = top[0];
    for (int height : top) {
      highest = Math.max(highest, height);
    }
    return highest;
  }

  /// Whether it stays at one height.
  boolean level() {
    return lowest() == highest();
  }

  /// The height of its lowest cell at a station it runs at: its depth under the highest, and as far
  /// down as fills to a lower neighbor, as the Engine joins a climb.
  int bottomAt(int station) {
    int low = topAt(station);
    if (runsAt(station - 1)) {
      low = Math.min(low, topAt(station - 1));
    }
    if (runsAt(station + 1)) {
      low = Math.min(low, topAt(station + 1));
    }
    return low - deep + 1;
  }

  /// Whether a place is one of its blocks.
  boolean holds(At at) {
    return runsAt(at.t())
        && at.o() >= o
        && at.o() <= to()
        && at.dy() <= topAt(at.t())
        && at.dy() >= bottomAt(at.t());
  }
}
