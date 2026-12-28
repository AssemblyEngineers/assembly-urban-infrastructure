package urban_infrastructure.studio;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.function.IntPredicate;

/// What a solved file gives Studio to draw, which `docs/formats.md` calls its drawing section. Only
/// the kinds that this module draws are kept.
///
/// @param first the structure's first station
/// @param stations the column of each station from the first to the last
/// @param tracks the height at each station, by the kind of the track
/// @param marks the supports, one for each leg
/// @param bands the roads and water below the structure
/// @param lines the lines of the kinds that this module draws, in world coordinates
record Drawing(
    int first,
    List<Column> stations,
    Map<String, List<OptionalInt>> tracks,
    List<Mark> marks,
    List<Band> bands,
    List<Line> lines) {
  /// The column of a station.
  record Column(int x, int z) {}

  /// A corner of a block.
  record Position(int x, int y, int z) {}

  /// A line of one of the kinds, whose positions are corners of blocks or blocks as
  /// `docs/formats.md` says for the kind.
  record Line(String kind, List<Position> positions) {
    Line {
      positions = List.copyOf(positions);
    }
  }

  /// One leg of a support.
  ///
  /// @param reason why it was moved or left out, empty when it was neither
  /// @param lowest the height of its lowest block, 0 for one that was left out
  /// @param highest the height of its highest block, 0 for one that was left out
  /// @param told the sentence that the review says of this leg, empty when it says none
  record Mark(
      int station,
      int planned,
      int x,
      int z,
      int side,
      int outcome,
      String reason,
      int lowest,
      int highest,
      String told) {
    static final int LEFT = 1;
    static final int RIGHT = 2;
    static final int MOVED = 1;
    static final int SKIPPED = 2;

    /// A mark as the drawing has it, of which nothing has been told yet.
    Mark(
        int station,
        int planned,
        int x,
        int z,
        int side,
        int outcome,
        String reason,
        int lowest,
        int highest) {
      this(station, planned, x, z, side, outcome, reason, lowest, highest, "");
    }

    boolean moved() {
      return outcome == MOVED;
    }

    boolean skipped() {
      return outcome == SKIPPED;
    }
  }

  /// A road or water below the structure.
  ///
  /// @param name the road's element, empty for water
  /// @param surface the height of its surface block where the clear height is least
  /// @param asked the clear height that the solve asked for
  /// @param found the clear height that the solve found
  record Band(String kind, String name, int first, int last, int surface, int asked, int found) {
    boolean water() {
      return kind.equals("water");
    }
  }

  Drawing {
    stations = List.copyOf(stations);
    tracks = Map.copyOf(tracks);
    marks = List.copyOf(marks);
    bands = List.copyOf(bands);
    lines = List.copyOf(lines);
  }

  /// The positions of each line of one kind.
  List<List<Position>> lines(String kind) {
    return lines.stream().filter(line -> line.kind().equals(kind)).map(Line::positions).toList();
  }

  int last() {
    return first + stations.size() - 1;
  }

  Column column(int station) {
    return stations.get(station - first);
  }

  /// The height of a track at a station, empty where it is not known or there is no such track.
  OptionalInt height(String track, int station) {
    List<OptionalInt> heights = tracks.get(track);
    return heights == null ? OptionalInt.empty() : heights.get(station - first);
  }

  /// The height of a track at the station nearest to this one that has one, the earlier of two that
  /// are as near. A gap in a deck has none at its own stations.
  OptionalInt nearestHeight(String track, int station) {
    for (int away = 0; away < stations.size(); away++) {
      for (int at : new int[] {station - away, station + away}) {
        if (at >= first && at <= last() && height(track, at).isPresent()) {
          return height(track, at);
        }
      }
    }
    return OptionalInt.empty();
  }

  /// The first and last station of each run of stations that have something.
  List<int[]> runs(IntPredicate present) {
    var runs = new ArrayList<int[]>();
    int[] run = null;
    for (int station = first; station <= last(); station++) {
      if (!present.test(station)) {
        run = null;
      } else if (run == null) {
        run = new int[] {station, station};
        runs.add(run);
      } else {
        run[1] = station;
      }
    }
    return runs;
  }

  /// The blocks of ground over the lining at a station of a tunnel or conduit.
  OptionalInt cover(int station) {
    OptionalInt ground = height("cover", station);
    OptionalInt roof = height("roof", station);
    return ground.isPresent() && roof.isPresent()
        ? OptionalInt.of(ground.getAsInt() - roof.getAsInt())
        : OptionalInt.empty();
  }

  /// Whether the ground over the lining has no block to spare at a station.
  boolean thin(int station) {
    OptionalInt ground = height("cover", station);
    OptionalInt needed = height("cover_needed", station);
    return ground.isPresent() && needed.isPresent() && ground.getAsInt() <= needed.getAsInt();
  }

  /// The station whose column is nearest to a block's, the earlier of two that are as near.
  int nearestStation(Position at) {
    int nearest = first;
    long least = Long.MAX_VALUE;
    for (int station = first; station <= last(); station++) {
      long x = column(station).x() - (long) at.x();
      long z = column(station).z() - (long) at.z();
      if (x * x + z * z < least) {
        least = x * x + z * z;
        nearest = station;
      }
    }
    return nearest;
  }
}
