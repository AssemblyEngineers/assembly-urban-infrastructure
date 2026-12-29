package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntPredicate;
import java.util.function.LongPredicate;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Section;
import org.jspecify.annotations.Nullable;

/// The cells of a structure by offset and station, each held by the part of the highest rank that
/// reaches it. Heights count from the height of the sweep's path.
final class Columns {
  /// A run of cells of one part.
  ///
  /// @param name the name a guide or a support gives its column, or null
  record Span(int bottom, int top, Part part, int rank, @Nullable String name) {
    Span cut(int from, int to) {
      return new Span(from, to, part, rank, name);
    }
  }

  private final NavigableMap<Long, NavigableMap<Integer, List<Span>>> columns = new TreeMap<>();

  /// The named copies that braces end on, by station.
  private final NavigableMap<Integer, List<Section>> ends = new TreeMap<>();

  /// The named copies that slots are placed from, by station.
  private final NavigableMap<Integer, List<Section>> anchors = new TreeMap<>();

  /// The highest cell that each column which gave cells to a host's deck had, by offset and
  /// station.
  private final NavigableMap<Long, NavigableMap<Integer, Integer>> yielded = new TreeMap<>();

  private record Cell(long across, int station, long height) {}

  /// The cells that columns gave up to nothing but single blocks that are set by themselves. Their
  /// other blocks are still the structure's own.
  private final Set<Cell> lent = new HashSet<>();

  /// Takes the cells of a run that no part of this rank or a higher one holds.
  void claim(
      long across, int station, int bottom, int top, Part part, int rank, @Nullable String name) {
    List<Span> spans =
        columns
            .computeIfAbsent(across, _ -> new TreeMap<>())
            .computeIfAbsent(station, _ -> new ArrayList<>());
    var won = new ArrayList<Span>(List.of(new Span(bottom, top, part, rank, name)));
    var kept = new ArrayList<Span>();
    for (Span old : spans) {
      if (old.top() < bottom || old.bottom() > top) {
        kept.add(old);
      } else if (old.rank() >= rank) {
        kept.add(old);
        won = without(won, old.bottom(), old.top());
      } else {
        kept.addAll(without(new ArrayList<>(List.of(old)), bottom, top));
      }
    }
    kept.addAll(won);
    kept.sort(Comparator.comparingInt(Span::bottom));
    spans.clear();
    spans.addAll(kept);
  }

  private static ArrayList<Span> without(List<Span> spans, int bottom, int top) {
    var left = new ArrayList<Span>();
    for (Span span : spans) {
      if (span.top() < bottom || span.bottom() > top) {
        left.add(span);
        continue;
      }
      if (span.bottom() < bottom) {
        left.add(span.cut(span.bottom(), bottom - 1));
      }
      if (span.top() > top) {
        left.add(span.cut(top + 1, span.top()));
      }
    }
    return left;
  }

  /// Gives up every cell of a column whose height `taken` accepts, for cells that are not the
  /// structure's to set.
  ///
  /// @return the cells given up, each as a span of one block
  List<Span> release(long across, int station, IntPredicate taken) {
    var given = new ArrayList<Span>();
    List<Span> spans = new ArrayList<>(at(across, station));
    for (Span span : spans) {
      for (int height = span.bottom(); height <= span.top(); height++) {
        if (taken.test(height)) {
          List<Span> held = requireNonNull(requireNonNull(columns.get(across)).get(station));
          ArrayList<Span> left = without(held, height, height);
          held.clear();
          held.addAll(left);
          given.add(span.cut(height, height));
        }
      }
    }
    return given;
  }

  /// Records that a column gave up a cell to nothing but single blocks.
  void lend(long across, int station, long height) {
    lent.add(new Cell(across, station, height));
  }

  /// Whether a column gave up the cell at a height to nothing but single blocks.
  boolean lent(long across, int station, long height) {
    return lent.contains(new Cell(across, station, height));
  }

  /// Records that a column gave cells to a host's deck.
  ///
  /// @param top the highest cell it had
  void yielded(long across, int station, int top) {
    yielded.computeIfAbsent(across, _ -> new TreeMap<>()).put(station, top);
  }

  List<Span> at(long across, int station) {
    NavigableMap<Integer, List<Span>> stations = columns.get(across);
    return stations == null ? List.of() : stations.getOrDefault(station, List.of());
  }

  /// The offsets that hold a cell anywhere.
  NavigableSet<Long> offsets() {
    return new TreeSet<>(columns.keySet());
  }

  /// The highest run of a column, or empty.
  Optional<Span> highest(long across, int station) {
    List<Span> spans = at(across, station);
    return spans.isEmpty() ? Optional.empty() : Optional.of(spans.getLast());
  }

  /// The rank of the cell at a height, or 0 where there is none.
  int rank(long across, int station, long height) {
    return at(across, station).stream()
        .filter(span -> span.bottom() <= height && height <= span.top())
        .mapToInt(Span::rank)
        .findFirst()
        .orElse(0);
  }

  boolean holds(long across, int station, long height) {
    return at(across, station).stream()
        .anyMatch(span -> span.bottom() <= height && height <= span.top());
  }

  /// The built column that something at an offset is placed from: the one on the same line, else
  /// the nearest inside it, else the nearest outside. Inside is on the same side of the line or at
  /// the center, and outside is farther from the line on that side, so a column is never taken from
  /// across the line. At the center the nearest on the right comes before one as near on the left.
  /// A column counts as built when it has a cell at every one of the stations.
  Optional<Long> placing(long across, List<Integer> stations) {
    return placing(
        across, offset -> stations.stream().allMatch(station -> !at(offset, station).isEmpty()));
  }

  /// The column that each station of something is placed from, where it is at its own offset at
  /// each. Where all are at one offset, that is what [#placing] gives. Otherwise the columns are
  /// each as far across from their station's offset as the others, taken in the order of
  /// [#placing]: none across first, then the nearest inside at every station, then the nearest.
  /// Empty when no one distance has a column at every station.
  Optional<List<Long>> placingEach(List<Long> offsets, List<Integer> stations) {
    long first = offsets.getFirst();
    if (offsets.stream().allMatch(offset -> offset == first)) {
      return placing(first, stations).map(column -> offsets.stream().map(_ -> column).toList());
    }
    Comparator<Long> order =
        Comparator.<Long, Boolean>comparing(apart -> apart != 0)
            .thenComparing(apart -> !inside(offsets, apart))
            .thenComparingLong(Math::abs)
            .thenComparing(Comparator.naturalOrder());
    return columns.keySet().stream()
        .filter(column -> !at(column, stations.getFirst()).isEmpty())
        .map(column -> first - column)
        .filter(apart -> everywhere(offsets, stations, apart))
        .min(order)
        .map(apart -> offsets.stream().map(offset -> offset - apart).toList());
  }

  /// Whether there is a column that far across at every station, none of them across the line.
  private boolean everywhere(List<Long> offsets, List<Integer> stations, long apart) {
    for (int i = 0; i < offsets.size(); i++) {
      long offset = offsets.get(i);
      long column = offset - apart;
      boolean across = offset > 0 && column < 0 || offset < 0 && column > 0;
      if (across || at(column, stations.get(i)).isEmpty()) {
        return false;
      }
    }
    return true;
  }

  private static boolean inside(List<Long> offsets, long apart) {
    return offsets.stream().allMatch(offset -> Math.abs(offset - apart) <= Math.abs(offset));
  }

  /// The column that [#placing] would give at a station had a host's deck taken no cell.
  Optional<Long> placingBeforeDeck(long across, int station) {
    return placing(
        across,
        offset ->
            !at(offset, station).isEmpty()
                || yielded.containsKey(offset) && yielded.get(offset).containsKey(station));
  }

  /// The highest cell of a column, or of what it had before a host's deck took all of it.
  int topBeforeDeck(long across, int station) {
    return highest(across, station)
        .map(Span::top)
        .orElseGet(() -> requireNonNull(requireNonNull(yielded.get(across)).get(station)));
  }

  private Optional<Long> placing(long across, LongPredicate counts) {
    List<Long> built = columns.keySet().stream().filter(counts::test).toList();
    if (built.contains(across)) {
      return Optional.of(across);
    }
    Comparator<Long> nearest = Comparator.comparingLong(offset -> Math.abs(offset - across));
    if (across == 0) {
      return built.stream().min(nearest.thenComparing(Comparator.reverseOrder()));
    }
    Optional<Long> inside =
        built.stream()
            .filter(offset ->
                across > 0 ? offset >= 0 && offset < across : offset <= 0 && offset > across)
            .min(nearest);
    return inside.or(() ->
        built.stream()
            .filter(offset -> across > 0 ? offset > across : offset < across)
            .min(nearest));
  }

  /// Adds a named copy of some cells of a built column, from `bottom` to `top`, which the column
  /// has to hold. The Engine lays a brace and a slot from the first section of a name.
  void anchor(long across, int station, int bottom, int top, String name) {
    Span span =
        at(across, station).stream()
            .filter(held -> held.bottom() <= top && top <= held.top())
            .findFirst()
            .orElseThrow();
    anchors
        .computeIfAbsent(station, _ -> new ArrayList<>())
        .add(
            new Section(
                across,
                Math.max(bottom, span.bottom()),
                top,
                span.part(),
                Optional.of(new Name(name))));
  }

  /// Adds a named copy of a run of cells, for a brace to end on. A copy can outlive the run.
  void braceEnd(long across, int station, Span span, String name) {
    ends.computeIfAbsent(station, _ -> new ArrayList<>())
        .add(
            new Section(
                across, span.bottom(), span.top(), span.part(), Optional.of(new Name(name))));
  }

  /// Takes away what [#braceEnd] added.
  void dropBraceEnds() {
    ends.clear();
  }

  /// Whether the highest cell that a column has under a name is at a height.
  boolean named(long across, int station, String name, long height) {
    return at(across, station).stream()
        .filter(span -> name.equals(span.name()))
        .reduce((_, later) -> later)
        .filter(span -> span.top() == height)
        .isPresent();
  }

  /// The sections of a station: each column from the lowest up, offsets from left to right, then
  /// the named copies.
  List<Section> sections(int station) {
    var sections = new ArrayList<Section>();
    for (Map.Entry<Long, NavigableMap<Integer, List<Span>>> column : columns.entrySet()) {
      List<Span> spans = column.getValue().getOrDefault(station, List.of());
      addColumn(sections, column.getKey(), spans);
    }
    sections.addAll(ends.getOrDefault(station, List.of()));
    sections.addAll(anchors.getOrDefault(station, List.of()));
    return sections;
  }

  /// Runs that touch and differ in nothing are one section. A name goes to the highest piece of
  /// what was given it.
  private static void addColumn(List<Section> sections, long across, List<Span> spans) {
    var merged = new ArrayList<Span>();
    for (Span span : spans) {
      Span last = merged.isEmpty() ? null : merged.getLast();
      if (last != null
          && last.top() + 1 == span.bottom()
          && last.part().equals(span.part())
          && java.util.Objects.equals(last.name(), span.name())) {
        merged.set(merged.size() - 1, last.cut(last.bottom(), span.top()));
      } else {
        merged.add(span);
      }
    }
    for (int i = 0; i < merged.size(); i++) {
      Span span = merged.get(i);
      String name = span.name();
      boolean higher =
          merged.subList(i + 1, merged.size()).stream()
              .anyMatch(above -> name != null && name.equals(above.name()));
      Optional<Name> named =
          name == null || higher ? Optional.empty() : Optional.of(new Name(name));
      sections.add(new Section(across, span.bottom(), span.top(), span.part(), named));
    }
  }
}
