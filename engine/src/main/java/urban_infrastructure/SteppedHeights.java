package urban_infrastructure;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// The heights of a line's stations where its deck has to climb in small steps. A road places its
/// steps with it, and a structure that carries the road reads the road's line with the same call,
/// so both have the same heights.
///
/// A [Deck] says which station each column of a deck takes its height from, and the rule holds two
/// columns that share a side to the largest step. Beside a curve or a sharp corner the columns of
/// stations some way apart share a side, and the even grade can step too far between them.
///
/// Where the even grade, rounded, already keeps the largest step, those are the heights. Otherwise
/// each station is as close to the even grade as the rule lets it be. Every condition says that one
/// station is at most some blocks above another, so the highest heights at or below the grade and
/// the lowest at or above it both keep all of them, and so does their mean, which is rounded once
/// with halves going up and held to what the two ends leave. A run that rises does not fall on the
/// way and one that falls does not rise. The two ends of the line keep their written heights.
///
/// Columns whose stations are at most twice the deck's width apart are on one pass of the line.
/// Columns farther apart are too when the line turns at one corner at most between them, as inside
/// a sharp turn, and are then held if heights allow it. No condition joins other columns. A caller
/// that refuses a line that passes over itself has to look for that itself.
///
/// Where a line only climbs, or only falls, its level legs are held not to turn back either, if
/// heights allow it.
///
/// A deck laid cell by cell, each column at the height of its nearest station:
///
/// ```java
/// var deck = SteppedHeights.Deck.nearest(walk, path.band(-4, 4));
/// long[] heights = SteppedHeights.place(walk, corners, cornerStations, List.of(deck), 1);
/// if (heights == null) {
///   // Refuse the line: no heights keep the largest step.
/// }
/// ```
///
/// This class is in the Engine part, so that a lowerer can call it as well as a solver.
public final class SteppedHeights {
  private SteppedHeights() {}

  /// A station is at most `most` blocks above another.
  private static final class Limit {
    private final int station;
    private final int other;
    private final long most;

    private Limit(int station, int other, long most) {
      this.station = station;
      this.other = other;
      this.most = most;
    }
  }

  /// Exact heights, one for each station: `over[i] / under[i]`, with `under[i]` above 0.
  private static final class Exact {
    private final long[] over;
    private final long[] under;

    private Exact(int stations) {
      over = new long[stations];
      under = new long[stations];
    }
  }

  /// A station for each column of some, by x and then by z. Of the maps the loader allows an Engine
  /// part a tree map alone.
  private static final class ByColumn {
    private final TreeMap<Long, TreeMap<Long, Long>> stations =
        new TreeMap<Long, TreeMap<Long, Long>>();

    private void put(Position column, long station) {
      TreeMap<Long, Long> along = stations.get(column.x());
      if (along == null) {
        along = new TreeMap<Long, Long>();
        stations.put(column.x(), along);
      }
      along.put(column.z(), station);
    }

    /// The station of the column at x and z, or null.
    private @Nullable Long get(long x, long z) {
      TreeMap<Long, Long> along = stations.get(x);
      return along == null ? null : along.get(z);
    }
  }

  /// The columns under a deck and the station that each takes its height from.
  public static final class Deck {
    private final List<Position> columns;
    private final int[] stations;
    private final long width;

    /// @param columns the columns, of which x and z are read, each once
    /// @param stations the station of each
    /// @param width how many blocks wide the deck is
    public Deck(List<Position> columns, int[] stations, long width) {
      this.columns = columns;
      this.stations = stations;
      this.width = width;
    }

    /// A deck in which each column takes the station nearest to it in plan, the earlier one when
    /// two are as near.
    ///
    /// @param walk the cell of each station of the line
    /// @param band the columns under the deck, as `Path.band` gives them
    public static Deck nearest(List<Position> walk, List<Path.BandCell> band) {
      var columns = new ArrayList<Position>();
      long left = 0;
      long right = 0;
      for (int i = 0; i < band.size(); i++) {
        columns.add(band.get(i).at());
        left = StrictMath.min(left, band.get(i).across());
        right = StrictMath.max(right, band.get(i).across());
      }
      return new Deck(columns, stationsOf(walk, columns), right - left + 1);
    }
  }

  /// The height of every station.
  ///
  /// @param walk the cell of each station, of which x and z are read
  /// @param corners the written corners, with their heights. The grade between two of them is even
  /// @param at the station of each corner, rising from 0 to the last station
  /// @param decks the decks that have to keep the largest step, each by its own columns
  /// @param step the most by which two columns that share a side may differ, 1 or more
  /// @return the heights, or null when no heights keep the largest step
  public static long @Nullable [] place(
      List<Position> walk, List<Position> corners, int[] at, List<Deck> decks, long step) {
    // Stations side by side are at most one step apart, so no steeper run can be stepped. This also
    // bounds every number below by the length of the line.
    for (int i = 1; i < at.length; i++) {
      long from = corners.get(i - 1).y();
      long to = corners.get(i).y();
      long rise = StrictMath.max(from, to) - StrictMath.min(from, to);
      // A rise past the largest long comes out below 0.
      if (rise < 0 || rise > step * (at[i] - at[i - 1])) {
        return null;
      }
    }

    // Heights count from that of station 0.
    Exact grade = grade(walk.size(), corners, at);
    long[] drawn = rounded(grade, grade, corners.get(0).y());
    var onePass = new ArrayList<int[]>();
    var roundOneTurn = new ArrayList<int[]>();
    int[] turns = turnsUpTo(walk.size(), corners, at);
    for (int i = 0; i < decks.size(); i++) {
      addPairs(onePass, roundOneTurn, decks.get(i), turns);
    }

    // Columns far apart along the line, in one sharp turn, are held where heights allow it.
    if (roundOneTurn.size() > 0) {
      var all = new ArrayList<int[]>();
      for (int i = 0; i < onePass.size(); i++) {
        all.add(onePass.get(i));
      }
      for (int i = 0; i < roundOneTurn.size(); i++) {
        all.add(roundOneTurn.get(i));
      }
      long[] heights = placed(corners, at, grade, drawn, all, step);
      if (heights != null) {
        return heights;
      }
    }
    return placed(corners, at, grade, drawn, onePass, step);
  }

  /// The heights that hold each pair of stations to the largest step, or null when none do. Where
  /// the line only climbs, or only falls, its level legs are held not to turn back if heights allow
  /// that as well.
  private static long @Nullable [] placed(
      List<Position> corners, int[] at, Exact grade, long[] drawn, List<int[]> pairs, long step) {
    if (keeps(drawn, pairs, step)) {
      return drawn;
    }

    int stations = drawn.length;
    long[] heights =
        closest(corners, at, grade, limits(stations, at, onward(corners), pairs, step));
    return heights != null
        ? heights
        : closest(corners, at, grade, limits(stations, at, climbs(corners), pairs, step));
  }

  /// The heights closest to the grade that keep every limit and both ends, or null when none do.
  private static long @Nullable [] closest(
      List<Position> corners, int[] at, Exact grade, List<Limit> limits) {
    int stations = grade.over.length;
    long base = corners.get(0).y();
    long end = corners.get(at.length - 1).y() - base;
    long[] highest = pinned(stations, end, limits, 1);
    long[] lowest = pinned(stations, end, limits, -1);
    for (int station = 0; station < stations; station++) {
      if (lowest[station] > highest[station]) {
        return null;
      }
    }

    Exact below = copy(grade);
    Exact above = copy(grade);
    lower(below, limits);
    raise(above, limits);
    // The mean keeps every limit and may leave an end. So do the bounds from the two ends, and the
    // higher or the lower of two sets of heights that keep the limits keeps them too.
    long[] heights = rounded(below, above, base);
    for (int station = 0; station < stations; station++) {
      heights[station] =
          StrictMath.max(
              base + lowest[station], StrictMath.min(base + highest[station], heights[station]));
    }
    return heights;
  }

  /// The station of each column: the nearest in plan, the earlier one when two are as near.
  ///
  /// @param walk the cell of each station of the line
  /// @param columns the columns, of which x and z are read
  public static int[] stationsOf(List<Position> walk, List<Position> columns) {
    var first = new ByColumn();
    for (int station = 0; station < walk.size(); station++) {
      Position at = walk.get(station);
      if (first.get(at.x(), at.z()) == null) {
        first.put(at, station);
      }
    }

    var stations = new int[columns.size()];
    for (int i = 0; i < stations.length; i++) {
      stations[i] = nearest(columns.get(i), first);
    }
    return stations;
  }

  /// The station of a corner that the line rounds, and so does not pass through: the nearest to it
  /// in plan, the earlier one when two are as near. Only the arc of the corner and the legs beside
  /// it are looked at, since a later pass of the line may come nearer to the corner than the arc
  /// does.
  ///
  /// @param walk the cell of each station of the line that `Path` walks on these corners and radii
  /// @param corners the corners, of which x and z are read
  /// @param radii the radius at each corner
  /// @param corner the index of the rounded corner
  /// @param from the station of the corner before it
  public static int cornerStation(
      List<Position> walk, List<Position> corners, List<Long> radii, int corner, int from) {
    Position at = corners.get(corner);
    int to = besideEnd(walk, corners, radii, corner + 1);
    long best = Long.MAX_VALUE;
    int nearest = from;
    for (int station = from; station <= to; station++) {
      long dx = walk.get(station).x() - at.x();
      long dz = walk.get(station).z() - at.z();
      if (dx * dx + dz * dz < best) {
        best = dx * dx + dz * dz;
        nearest = station;
      }
    }
    return nearest;
  }

  /// The last station of the legs beside the corner before `next`: where the walk stops agreeing
  /// with the walk of the line that ends at corner `next`. That is the end of the line, or where
  /// the arc at `next` turns off the leg that leads to it.
  private static int besideEnd(
      List<Position> walk, List<Position> corners, List<Long> radii, int next) {
    if (next == corners.size() - 1) {
      return walk.size() - 1;
    }

    var plan = new ArrayList<Position>();
    var rounded = new ArrayList<Long>();
    for (int i = 0; i <= next; i++) {
      plan.add(new Position(corners.get(i).x(), walk.get(0).y(), corners.get(i).z()));
      rounded.add(i == next ? 0L : radii.get(i));
    }
    List<Path.Cell> prefix = new Path(plan, rounded, Path.Laying.WALKED).cells(0);

    int shared = StrictMath.min(walk.size(), prefix.size());
    int station = 0;
    while (station + 1 < shared
        && walk.get(station + 1).x() == prefix.get(station + 1).at().x()
        && walk.get(station + 1).z() == prefix.get(station + 1).at().z()) {
      station++;
    }
    return station;
  }

  /// Looks at the square rings around a column, nearest first, until no farther ring can hold a
  /// station as near.
  private static int nearest(Position column, ByColumn first) {
    long best = Long.MAX_VALUE;
    long nearest = -1;
    for (long ring = 0; ring * ring <= best; ring++) {
      for (long dx = -ring; dx <= ring; dx++) {
        long step = dx == ring || dx == -ring ? 1 : 2 * ring;
        for (long dz = -ring; dz <= ring; dz += step) {
          Long station = first.get(column.x() + dx, column.z() + dz);
          if (station == null) {
            continue;
          }

          long distance = dx * dx + dz * dz;
          if (distance < best || (distance == best && station < nearest)) {
            best = distance;
            nearest = station;
          }
        }
      }
    }
    return (int) nearest;
  }

  /// For each station, how many corners the line has turned at up to it and at it.
  private static int[] turnsUpTo(int stations, List<Position> corners, int[] at) {
    var turns = new int[stations];
    for (int i = 1; i < at.length - 1; i++) {
      Position before = corners.get(i - 1);
      Position corner = corners.get(i);
      Position after = corners.get(i + 1);
      if ((corner.x() - before.x()) * (after.z() - corner.z())
          != (corner.z() - before.z()) * (after.x() - corner.x())) {
        turns[at[i]]++;
      }
    }
    for (int station = 1; station < stations; station++) {
      turns[station] += turns[station - 1];
    }
    return turns;
  }

  /// Adds the pairs of stations whose columns share a side in a deck, each with the lower station
  /// first. Stations no more than twice the deck's width apart are on one pass of the line, and
  /// those farther apart with at most one turn between them are too.
  private static void addPairs(
      List<int[]> onePass, List<int[]> roundOneTurn, Deck deck, int[] turns) {
    var columns = new ByColumn();
    for (int i = 0; i < deck.stations.length; i++) {
      columns.put(deck.columns.get(i), deck.stations[i]);
    }

    for (int i = 0; i < deck.stations.length; i++) {
      Position column = deck.columns.get(i);
      Long[] beside = {
        columns.get(column.x() + 1, column.z()), columns.get(column.x(), column.z() + 1)
      };
      for (Long other : beside) {
        if (other == null || other == deck.stations[i]) {
          continue;
        }
        int low = (int) StrictMath.min(deck.stations[i], other);
        int high = (int) StrictMath.max(deck.stations[i], other);
        if (high - low <= 2 * deck.width) {
          onePass.add(new int[] {low, high});
        } else if (turns[high - 1] - turns[low] <= 1) {
          roundOneTurn.add(new int[] {low, high});
        }
      }
    }
  }

  private static boolean keeps(long[] heights, List<int[]> pairs, long step) {
    for (int i = 0; i < pairs.size(); i++) {
      long rise = heights[pairs.get(i)[1]] - heights[pairs.get(i)[0]];
      if (rise > step || rise < -step) {
        return false;
      }
    }
    return true;
  }

  /// Which way each leg climbs, by the corner that ends it: 1 up, -1 down, 0 level.
  private static int[] climbs(List<Position> corners) {
    var climbs = new int[corners.size()];
    for (int leg = 1; leg < climbs.length; leg++) {
      long from = corners.get(leg - 1).y();
      long to = corners.get(leg).y();
      climbs[leg] = to > from ? 1 : to < from ? -1 : 0;
    }
    return climbs;
  }

  /// Which way each leg may not turn back from. A level leg takes the way of the legs around it
  /// that climb or fall, when the last one before it and the first one after it agree or there is
  /// only one of them.
  private static int[] onward(List<Position> corners) {
    int[] climbs = climbs(corners);
    var onward = new int[climbs.length];
    int before = 0;
    int next = 1;
    int after = 0;
    for (int leg = 1; leg < climbs.length; leg++) {
      if (climbs[leg] != 0) {
        before = climbs[leg];
        onward[leg] = before;
        continue;
      }

      if (next <= leg) {
        next = leg + 1;
        while (next < climbs.length && climbs[next] == 0) {
          next++;
        }
        after = next < climbs.length ? climbs[next] : 0;
      }
      if (before == 0) {
        onward[leg] = after;
      } else if (after == 0 || after == before) {
        onward[leg] = before;
      }
    }
    return onward;
  }

  /// Every condition on the heights, in order of the station it holds down.
  private static List<Limit> limits(
      int stations, int[] at, int[] ways, List<int[]> pairs, long step) {
    var byStation = new ArrayList<List<Limit>>();
    for (int station = 0; station < stations; station++) {
      byStation.add(new ArrayList<Limit>());
    }
    for (int i = 0; i < pairs.size(); i++) {
      int low = pairs.get(i)[0];
      int high = pairs.get(i)[1];
      hold(byStation, high, low, step);
      hold(byStation, low, high, step);
    }

    for (int leg = 1; leg < at.length; leg++) {
      for (int station = at[leg - 1]; station < at[leg]; station++) {
        // Stations side by side, one of which may have no column of its own.
        hold(byStation, station, station + 1, step);
        hold(byStation, station + 1, station, step);
        if (ways[leg] > 0) {
          hold(byStation, station, station + 1, 0);
        } else if (ways[leg] < 0) {
          hold(byStation, station + 1, station, 0);
        }
      }
    }

    var limits = new ArrayList<Limit>();
    for (int station = 0; station < stations; station++) {
      for (Limit limit : byStation.get(station)) {
        limits.add(limit);
      }
    }
    return limits;
  }

  private static void hold(List<List<Limit>> byStation, int station, int other, long most) {
    byStation.get(station).add(new Limit(station, other, most));
  }

  /// The highest height that the two ends leave each station for `sign` 1, and the lowest for -1.
  /// Station 0 is at 0 and the last one at `end`.
  private static long[] pinned(int stations, long end, List<Limit> limits, int sign) {
    var exact = new Exact(stations);
    // Farther than any station can be from either end.
    long far = 1L << 40;
    for (int station = 0; station < stations; station++) {
      exact.over[station] = sign * far;
      exact.under[station] = 1;
    }
    exact.over[0] = 0;
    exact.over[stations - 1] = end;
    if (sign > 0) {
      lower(exact, limits);
    } else {
      raise(exact, limits);
    }

    // An end that moved cannot be reached from the other end in steps.
    boolean kept = exact.over[0] == 0 && exact.over[stations - 1] == end;
    if (!kept) {
      // Crossed bounds, which give no heights.
      exact.over[0] = -sign * far;
    }
    return exact.over;
  }

  /// Lowers heights until every condition holds, which gives the highest ones at or below them. It
  /// goes through the conditions forward and back until one pass changes nothing.
  private static void lower(Exact heights, List<Limit> limits) {
    boolean changed = true;
    for (int pass = 0; changed; pass++) {
      changed = false;
      for (int i = 0; i < limits.size(); i++) {
        Limit limit = limits.get(pass % 2 == 0 ? i : limits.size() - 1 - i);
        long under = heights.under[limit.other];
        long most = heights.over[limit.other] + limit.most * under;
        if (heights.over[limit.station] * under > most * heights.under[limit.station]) {
          heights.over[limit.station] = most;
          heights.under[limit.station] = under;
          changed = true;
        }
      }
    }
  }

  /// Raises heights until every condition holds, which gives the lowest ones at or above them.
  private static void raise(Exact heights, List<Limit> limits) {
    boolean changed = true;
    for (int pass = 0; changed; pass++) {
      changed = false;
      for (int i = 0; i < limits.size(); i++) {
        Limit limit = limits.get(pass % 2 == 0 ? limits.size() - 1 - i : i);
        long under = heights.under[limit.station];
        long least = heights.over[limit.station] - limit.most * under;
        if (heights.over[limit.other] * under < least * heights.under[limit.other]) {
          heights.over[limit.other] = least;
          heights.under[limit.other] = under;
          changed = true;
        }
      }
    }
  }

  /// The even grade between the written heights, from that of station 0.
  private static Exact grade(int stations, List<Position> corners, int[] at) {
    long base = corners.get(0).y();
    var grade = new Exact(stations);
    grade.under[0] = 1;
    for (int leg = 1; leg < at.length; leg++) {
      long from = corners.get(leg - 1).y();
      long to = corners.get(leg).y();
      long run = at[leg] - at[leg - 1];
      for (int station = at[leg - 1]; station <= at[leg]; station++) {
        grade.over[station] = (from - base) * run + (to - from) * (station - at[leg - 1]);
        grade.under[station] = run;
      }
    }
    return grade;
  }

  private static Exact copy(Exact heights) {
    var copy = new Exact(heights.over.length);
    for (int i = 0; i < heights.over.length; i++) {
      copy.over[i] = heights.over[i];
      copy.under[i] = heights.under[i];
    }
    return copy;
  }

  /// The mean of two heights for each station, rounded to a whole block with halves going up, as a
  /// world height.
  private static long[] rounded(Exact one, Exact other, long base) {
    var heights = new long[one.over.length];
    for (int i = 0; i < heights.length; i++) {
      long under = one.under[i] * other.under[i];
      long sum = one.over[i] * other.under[i] + other.over[i] * one.under[i];
      heights[i] = base + StrictMath.floorDiv(sum + under, 2 * under);
    }
    return heights;
  }
}
