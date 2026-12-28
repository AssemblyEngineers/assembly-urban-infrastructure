package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.assemblyengine.extension.api.space.Box;
import urban_infrastructure.authoring.BridgeTrial;

/// The shortest path through the settled surface. A point can follow another when the grade between
/// them passes through every intervening block. The trial checks the whole answer with the bridge's
/// own step placement before it draws anything.
final class DeckPath {
  private static final int MOST_POINTS = 16;

  private DeckPath() {}

  /// Keep the shortest prefix ending at each station. A shorter prefix can replace a longer one
  /// because every later grade starts at the same station and height.
  static List<Integer> of(DeckReader.Reading reading, Runnable watch) {
    Grid grid = reading.grid();
    return of(grid, watch, station -> uneven(reading, station));
  }

  /// The same grade search for a wall, with the caller's reason for a path that cannot be drawn.
  static List<Integer> of(
      Grid grid, Runnable watch, java.util.function.IntFunction<Unreadable> failure) {
    int last = grid.length();
    var counts = new int[last + 1];
    var levelEnds = new int[last + 1];
    levelEnds[last] = last;
    for (int i = last - 1; i >= 0; i--) {
      levelEnds[i] = grid.surface(i) == grid.surface(i + 1) ? levelEnds[i + 1] : i;
    }
    var before = new int[last + 1];
    var excess = new int[last + 1];
    Arrays.fill(counts, MOST_POINTS + 1);
    counts[0] = 1;
    for (int start = 0; start < last; start++) {
      watch.run();
      if (counts[start] < MOST_POINTS) {
        extend(grid, start, levelEnds[start], counts, before, excess);
      }
      if (counts[last] == 2) {
        return List.of(0, last);
      }
    }

    // A grade that reaches the end can need an extra point when cut short. Only use a
    // prefix to locate the fault once the whole deck has proved too long to describe.
    if (counts[last] > MOST_POINTS) {
      int station = 1;
      while (counts[station] <= MOST_POINTS) {
        station++;
      }
      throw failure.apply(station);
    }

    var points = new ArrayList<Integer>();
    for (int station = last; station > 0; station = before[station]) {
      points.addFirst(station);
    }
    points.addFirst(0);
    if (points.size() > 3 && 2 * points.size() > last + 1) {
      throw failure.apply(points.get(1));
    }
    return List.copyOf(points);
  }

  /// Intersect the grades that pass through the blocks seen so far. The lower face belongs to the
  /// block and the upper face to the one above it, as on the drawn grade. Compare fractions by
  /// cross multiplication so a half block is exact in either direction. The first empty interval
  /// ends the search from this start, even if a later endpoint would fit on its own.
  private static void extend(
      Grid grid, int start, int levelEnd, int[] counts, int[] before, int[] excess) {
    long low = -2;
    long high = 2;
    long lowRun = 1;
    long highRun = 1;
    int count = counts[start] + 1;
    // A start on the same level as its predecessor cannot improve the level ends unless
    // its prefix is better. Only the last block of that run constrains the next grade.
    boolean covered =
        start > 0
            && grid.surface(start - 1) == grid.surface(start)
            && (counts[start] > counts[start - 1]
                || counts[start] == counts[start - 1] && excess[start] >= excess[start - 1]);
    int first = covered ? Math.max(start + 1, levelEnd) : start + 1;
    for (int end = first; end <= grid.length(); end++) {
      long run = end - start;
      long rise = grid.surface(end) - grid.surface(start);
      // Prefer a path that the bridge can draw with its default grade when several fit.
      int steepness =
          excess[start] + Math.max(0, Math.abs((int) rise) * Summary.STEEPEST - (int) run);
      if (rise * lowRun >= low * run
          && rise * highRun < high * run
          && (count < counts[end] || count == counts[end] && steepness < excess[end])) {
        counts[end] = count;
        before[end] = start;
        excess[end] = steepness;
      }
      if ((2 * rise - 1) * lowRun > low * (2 * run)) {
        low = 2 * rise - 1;
        lowRun = 2 * run;
      }
      if ((2 * rise + 1) * highRun < high * (2 * run)) {
        high = 2 * rise + 1;
        highRun = 2 * run;
      }
      if (low * highRun >= high * lowRun) {
        break;
      }
    }
  }

  /// Mark the first station that would need too many points.
  private static Unreadable uneven(DeckReader.Reading reading, int station) {
    var at = reading.line(station);
    return new Unreadable(BridgeTrial.uneven(station), new Box(at, at));
  }
}
