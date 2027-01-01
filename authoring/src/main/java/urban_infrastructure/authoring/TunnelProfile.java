package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// The ground over a tunnel's lining along its line, one entry for each station of the stretch, for
/// the solve's summary and for whatever draws the line. A station that no column of the tunnel
/// belongs to has no entry, which is a `cover` of [#NONE].
///
/// @param cover the first unbroken run of at least `min_cover` solid blocks over the lining, or the
///   longest run where none is that long. Of a covered station it is the run from the roof up once
///   its earthwork has run
/// @param at the highest cell of the tunnel in the column that has that least, or null
/// @param under what lies over that run there: a block, [#CAVE] or [#SKY], or null where it is a
///   road's surface or the top of the assembly
record TunnelProfile(long[] cover, @Nullable Position[] at, @Nullable String[] under) {
  static final long NONE = Long.MAX_VALUE;

  static final String CAVE = "a cave";

  static final String SKY = "open sky";

  /// The first station, counted from the first, with less than `least` blocks, or -1.
  int firstBelow(long least) {
    for (int station = 0; station < cover.length; station++) {
      if (cover[station] < least) {
        return station;
      }
    }
    return -1;
  }

  /// The first of the stations with the least cover.
  int thinnest() {
    int thinnest = 0;
    for (int station = 1; station < cover.length; station++) {
      if (cover[station] < cover[thinnest]) {
        thinnest = station;
      }
    }
    return thinnest;
  }

  /// The highest cell of the tunnel at a station that has a cover.
  Position roof(int station) {
    return requireNonNull(at[station]);
  }

  /// The profile as runs of stations with one cover, such as `0 to 3: 4, 4: 6`.
  String told() {
    var told = new StringBuilder();
    int from = 0;
    for (int station = 1; station <= cover.length; station++) {
      if (station < cover.length && cover[station] == cover[from]) {
        continue;
      }
      if (cover[from] != NONE) {
        told.append(told.isEmpty() ? "" : ", ").append(from);
        if (station - 1 > from) {
          told.append(" to ").append(station - 1);
        }
        told.append(": ").append(cover[from]);
      }
      from = station;
    }
    return told.toString();
  }
}
