package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiPredicate;
import java.util.function.IntToLongFunction;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// One thing a type draws, such as a column of a guide or of a kit section, as runs of cells for
/// each station. Heights count from the height of the sweep's path.
final class Shape {
  /// A run of cells from a bottom to a top, both included.
  record Run(int bottom, int top, Part part) {}

  private final NavigableMap<Long, NavigableMap<Integer, List<Run>>> columns = new TreeMap<>();

  void add(long across, int station, long bottom, long top, Part part) {
    if (bottom > top) {
      return;
    }
    columns
        .computeIfAbsent(across, _ -> new TreeMap<>())
        .computeIfAbsent(station, _ -> new ArrayList<>())
        .add(new Run(Math.toIntExact(bottom), Math.toIntExact(top), part));
  }

  /// Leaves out the cells of the stations of an offset that `kept` refuses.
  void keep(BiPredicate<Long, Integer> kept) {
    columns.forEach(
        (across, stations) -> stations.keySet().removeIf(station -> !kept.test(across, station)));
  }

  /// Takes a run of cells of a column at a station.
  interface Cells {
    void at(long across, int station, Run run);
  }

  /// Hands over every run of cells.
  void forEach(Cells each) {
    columns.forEach((across, stations) ->
        stations.forEach((station, runs) -> runs.forEach(run -> each.at(across, station, run))));
  }

  /// Adds the blocks of every cell, over the stations they are drawn at.
  void blocks(Frame frame, Set<Position> into) {
    blocks(frame, (_, _) -> true, into);
  }

  /// The same for the cells of the columns at the stations that `where` takes.
  void blocks(Frame frame, BiPredicate<Long, Integer> where, Set<Position> into) {
    columns.forEach((across, stations) ->
        stations.forEach((station, runs) -> {
          if (where.test(across, station)) {
            for (Run run : runs) {
              for (int height = run.bottom(); height <= run.top(); height++) {
                into.addAll(frame.blocks(across, station, height));
              }
            }
          }
        }));
  }

  /// Gives every cell to the columns, at a rank.
  ///
  /// @param name the name of the column at `named`, or null
  void claim(Columns into, int rank, @Nullable String name, long named) {
    claim(into, rank, name, _ -> named);
  }

  /// The same for a thing whose named column is not the same at every station.
  ///
  /// @param named the offset of the named column at a station
  void claim(Columns into, int rank, @Nullable String name, IntToLongFunction named) {
    columns.forEach((across, stations) ->
        stations.forEach((station, runs) -> {
          String column = across == named.applyAsLong(station) ? name : null;
          runs.forEach(run ->
              into.claim(across, station, run.bottom(), run.top(), run.part(), rank, column));
        }));
  }

  /// Adds the cells that join a climb. Where a column changes height from one station to the next,
  /// the higher of the two also fills down to the lowest cell of the other, in the part of its
  /// lowest block and only where it has no cell. Each unbroken run is joined by itself.
  void join() {
    columns.forEach((across, stations) -> joinColumn(stations));
  }

  /// The lowest height that a column may take at a station.
  interface Lowest {
    /// @param top the height of the highest cell that would be added there
    /// @param bottom that of the lowest
    long at(long across, int station, long top, long bottom);
  }

  /// Joins the climb as [#join] does, and adds the cells that the thing would have in addition if
  /// the lowest run of every column reached further down: what lies under it then steps with it.
  ///
  /// @param deep how many cells further down
  /// @param part the part of the added cells
  void joinThicker(int deep, Part part, Lowest lowest) {
    var thicker = new TreeMap<Long, NavigableMap<Integer, List<Run>>>();
    columns.forEach((across, stations) -> {
      var copy = new TreeMap<Integer, List<Run>>();
      stations.forEach((station, runs) -> {
        int bottom = unbroken(runs).getFirst().bottom();
        var deeper = new ArrayList<>(runs);
        deeper.add(new Run(bottom - deep, bottom - 1, part));
        copy.put(station, deeper);
      });
      joinColumn(copy);
      thicker.put(across, copy);
    });

    join();

    columns.forEach((across, stations) ->
        stations.forEach((station, runs) -> {
          List<Run> below =
              unbroken(requireNonNull(requireNonNull(thicker.get(across)).get(station)));
          long from =
              lowest.at(
                  across,
                  station,
                  unbroken(runs).getFirst().bottom() - 1L,
                  below.getFirst().bottom());
          var added = new ArrayList<Run>();
          for (Run run : below) {
            if (run.top() >= from) {
              int bottom = Math.toIntExact(Math.max(run.bottom(), from));
              added.addAll(empty(new Run(bottom, run.top(), part), runs));
            }
          }
          runs.addAll(added);
        }));
  }

  private static void joinColumn(NavigableMap<Integer, List<Run>> stations) {
    var fills = new ArrayList<Map.Entry<Integer, Run>>();
    for (Map.Entry<Integer, List<Run>> entry : stations.entrySet()) {
      List<Run> next = stations.get(entry.getKey() + 1);
      if (next == null) {
        continue;
      }
      List<Run> here = unbroken(entry.getValue());
      List<Run> there = unbroken(next);
      for (int i = 0; i < Math.min(here.size(), there.size()); i++) {
        Run a = here.get(i);
        Run b = there.get(i);
        boolean first = a.top() != b.top() ? a.top() > b.top() : a.bottom() > b.bottom();
        Run higher = first ? a : b;
        int lowest = Math.min(a.bottom(), b.bottom());
        if (lowest < higher.bottom()) {
          int station = first ? entry.getKey() : entry.getKey() + 1;
          fills.add(Map.entry(station, new Run(lowest, higher.bottom() - 1, higher.part())));
        }
      }
    }
    // Only into cells the column leaves empty, which every run already there has a say in.
    for (Map.Entry<Integer, Run> fill : fills) {
      List<Run> runs = requireNonNull(stations.get(fill.getKey()));
      for (Run empty : empty(fill.getValue(), runs)) {
        runs.add(empty);
      }
    }
  }

  /// The runs that touch, each as one with the part of its lowest block, from the lowest up.
  private static List<Run> unbroken(List<Run> runs) {
    var sorted = new ArrayList<>(runs);
    sorted.sort(Comparator.comparingInt(Run::bottom));
    var joined = new ArrayList<Run>();
    for (Run run : sorted) {
      Run last = joined.isEmpty() ? null : joined.getLast();
      if (last != null && run.bottom() <= last.top() + 1) {
        joined.set(
            joined.size() - 1,
            new Run(last.bottom(), Math.max(last.top(), run.top()), last.part()));
      } else {
        joined.add(run);
      }
    }
    return joined;
  }

  private static List<Run> empty(Run fill, List<Run> taken) {
    var left = new ArrayList<Run>();
    int from = fill.bottom();
    for (Run run : unbroken(taken)) {
      if (run.top() < from || run.bottom() > fill.top()) {
        continue;
      }
      if (run.bottom() > from) {
        left.add(new Run(from, run.bottom() - 1, fill.part()));
      }
      from = Math.max(from, run.top() + 1);
    }
    if (from <= fill.top()) {
      left.add(new Run(from, fill.top(), fill.part()));
    }
    return left;
  }
}
