package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.space.Position;

/// The straight members between guides and supports: the lines of each record, and the Engine's
/// braces that lay them.
///
/// The Engine lays a brace from every station a whole number of `every` past its `start` at which
/// both sections it names are. So each run of evenly spaced lines gets two names of its own, at its
/// own stations and nowhere else.
final class BraceLayout {
  private final Frame frame;
  private final List<GuideRun> guides;
  private final List<Leg> legs;
  private final String prefix;
  private final List<Brace> braces = new ArrayList<>();
  private final Set<Position> cells = new LinkedHashSet<>();
  private int names;

  /// How far an end is moved off a host's deck.
  private static final int MOST_MOVED = 2;

  /// One end of a line: its structure station, its offset and its height.
  private record Point(int station, long across, long height) {}

  /// One line to lay, by the columns it is placed from and how far its ends are from them.
  private record Line(
      int station,
      int step,
      long fromColumn,
      long toColumn,
      long fromAcross,
      long fromUp,
      long toAcross,
      long toUp) {}

  /// What the lines of one Engine brace have in common.
  private record Offsets(int step, long fromAcross, long fromUp, long toAcross, long toUp) {}

  /// The sides of one copy of a record: of its two ends, and the side it is mirrored to.
  private record Copy(int from, int to) {
    int mirrored() {
      return from != 0 && to != 0 ? from : from + to;
    }
  }

  BraceLayout(Frame frame, List<GuideRun> guides, List<Leg> legs) {
    this.frame = frame;
    this.guides = guides;
    this.legs = legs;
    this.prefix = prefix(frame.spec);
  }

  /// A beginning for names that no guide or support of the type starts with.
  static String prefix(TypeSpec spec) {
    var taken = new ArrayList<String>();
    spec.guides().forEach(guide -> taken.add(guide.name().text()));
    spec.supports().forEach(support -> support.name().ifPresent(n -> taken.add(n.text())));
    String prefix = "place";
    while (startsOne(taken, prefix)) {
      prefix = prefix + "d";
    }
    return prefix;
  }

  private static boolean startsOne(List<String> names, String prefix) {
    return names.stream().anyMatch(name -> name.startsWith(prefix + "_"));
  }

  List<Brace> braces() {
    return braces;
  }

  /// Every block that a brace takes.
  Set<Position> cells() {
    return cells;
  }

  void lay() {
    for (int i = 0; i < frame.spec.braces().size(); i++) {
      TypeSpec.Bracing record = frame.spec.braces().get(i);
      Brace.Parts parts = parts(i, record);
      var lines = new LinkedHashSet<Line>();
      for (Copy copy : copies(record)) {
        for (int[] stations : stations(record, copy)) {
          line(i, record, copy, stations[0], stations[1]).ifPresent(lines::add);
        }
      }
      emit(record, parts, List.copyOf(lines));
    }
  }

  private Brace.Parts parts(int row, TypeSpec.Bracing record) {
    Kit kit = frame.request.kit();
    if (!kit.hasBrace(record.brace())) {
      throw frame.lacks("brace", record.brace(), "braces", row, "brace");
    }
    int rank = PartClasses.BRACE - row;
    return kit.brace(
        record.brace(),
        (_, state) -> Optional.of(frame.part(PartClasses.Kind.STRUCTURE, rank, state)));
  }

  private List<Copy> copies(TypeSpec.Bracing record) {
    if (record.opposite()) {
      return List.of(new Copy(-1, 1));
    }
    List<Integer> from = Frame.signs(frame.spec.sideOf(record.from()));
    List<Integer> to = Frame.signs(frame.spec.sideOf(record.to()));
    if (from.size() == 2 && to.size() == 2) {
      return List.of(new Copy(-1, -1), new Copy(1, 1));
    }
    var copies = new ArrayList<Copy>();
    for (int f : from) {
      for (int t : to) {
        copies.add(new Copy(f, t));
      }
    }
    return copies;
  }

  // The stations of the lines

  /// The structure stations of the two ends of each line of one copy of a record.
  private List<int[]> stations(TypeSpec.Bracing record, Copy copy) {
    var support = frame.spec.support(record.from()).isPresent();
    if (support && record.from().equals(record.to())) {
      return across(record);
    }
    if (record.every() > 0) {
      var lines = new ArrayList<int[]>();
      for (long[] stretch : stretches(record, copy)) {
        spaced(lines, record, stretch[0], stretch[1]);
      }
      return lines;
    }
    if (record.at() != null) {
      long from = Places.block(record.at().times(frame.length), frame.length, 1);
      return within(from, from + reach(record));
    }
    return fromSupports(record, copy, support);
  }

  /// At each station of a support, from one leg to the other.
  private List<int[]> across(TypeSpec.Bracing record) {
    var lines = new ArrayList<int[]>();
    int entry = entry(record.from());
    for (Leg leg : legs) {
      if (leg.place().entry() == entry && leg.sign() < 0) {
        for (int k = leg.place().from(); k <= leg.place().to(); k++) {
          lines.add(new int[] {k, k});
        }
      }
    }
    return lines;
  }

  private int entry(Name support) {
    return frame.spec.supports().indexOf(frame.spec.support(support).orElseThrow());
  }

  /// The reach in stations, a half going toward 0.
  private long reach(TypeSpec.Bracing record) {
    Ratio length = record.reach().times(frame.length);
    return length.compareTo(Ratio.ZERO) < 0
        ? -Ratio.ZERO.minus(length).halfDown()
        : length.halfDown();
  }

  private List<int[]> within(long from, long to) {
    if (from < 0 || from > frame.length || to < 0 || to > frame.length) {
      return List.of();
    }
    return List.of(new int[] {(int) from, (int) to});
  }

  /// Lines from each support of the entry that one end names.
  private List<int[]> fromSupports(TypeSpec.Bracing record, Copy copy, boolean fromSupport) {
    int entry = entry(fromSupport ? record.from() : record.to());
    int sign = fromSupport ? copy.from() : copy.to();
    long reach = reach(record);
    var lines = new ArrayList<int[]>();
    for (Leg leg : legs) {
      if (leg.place().entry() != entry || leg.sign() != sign) {
        continue;
      }
      if (reach == 0) {
        for (int k = leg.place().from(); k <= leg.place().to(); k++) {
          lines.add(new int[] {k, k});
        }
        continue;
      }
      long own = reach > 0 ? leg.place().to() : leg.place().from();
      long other = own + reach;
      lines.addAll(fromSupport ? within(own, other) : within(other, own));
    }
    return lines;
  }

  /// The stretches, as structure stations, where both ends of a record run. A support does not
  /// divide the structure into stretches: a line is left out where it does not stand.
  private List<long[]> stretches(TypeSpec.Bracing record, Copy copy) {
    var stretches = new ArrayList<long[]>();
    for (long[] from : runs(record.from(), copy.from())) {
      for (long[] to : runs(record.to(), copy.to())) {
        long start = Math.max(from[0], to[0]);
        long end = Math.min(from[1], to[1]);
        if (start <= end) {
          stretches.add(new long[] {start, end});
        }
      }
    }
    return stretches;
  }

  private List<long[]> runs(Name name, int sign) {
    if (frame.spec.guide(name).isEmpty()) {
      return List.of(new long[] {0, frame.length});
    }
    return guides.stream()
        .filter(run -> run.spec().name().equals(name) && run.sign() == sign)
        .map(run -> new long[] {run.from() - frame.first, run.to() - frame.first})
        .toList();
  }

  /// The lines of a repeated brace over one stretch.
  private void spaced(List<int[]> lines, TypeSpec.Bracing record, long start, long end) {
    long length = end - start;
    long every = record.every();
    long bays = record.fixed() ? length / every : Places.bays(length, every, 1);
    Ratio bay = record.fixed() ? Ratio.of(every) : Ratio.of(length, bays);
    long last = record.fixed() ? bays : bays - record.start();
    for (long k = record.start(); k <= last; k++) {
      long from = Places.block(bay.times(k), length, 1);
      Ratio to = Ratio.of(k).plus(record.step()).times(bay);
      if (to.compareTo(Ratio.ZERO) < 0 || to.compareTo(Ratio.of(length)) > 0) {
        continue;
      }
      // At the exact middle of an odd length, the station nearer to where the line starts.
      Ratio middle = Ratio.of(length, 2);
      long other = to.halfToward(middle, Ratio.of(from).compareTo(middle) > 0);
      lines.add(new int[] {(int) (start + from), (int) (start + other)});
    }
  }

  // One line

  /// The point of one end at a structure station, or empty when what it is on is not there.
  private Optional<Point> point(
      Name name, int sign, int mirrored, long movedAcross, long movedUp, int k) {
    long move = (sign != 0 ? sign : mirrored) < 0 && sign == 0 ? -movedAcross : movedAcross;
    int station = frame.first + k;
    if (frame.spec.guide(name).isPresent()) {
      return guides.stream()
          .filter(
              run -> run.spec().name().equals(name) && run.sign() == sign && run.runsAt(station))
          .findFirst()
          .map(run ->
              new Point(k, outward(run.across(), sign, move), run.height(station) + movedUp));
    }
    int entry = entry(name);
    return legs.stream()
        .filter(leg -> leg.place().entry() == entry && leg.sign() == sign && leg.runsAt(k))
        .findFirst()
        .map(leg -> new Point(k, outward(leg.column(), sign, move), leg.top() + movedUp));
  }

  /// Moves an offset outward on the left or the right, and to the right at the center.
  private static long outward(long across, int sign, long move) {
    return sign < 0 ? across - move : across + move;
  }

  private Optional<Line> line(
      int row, TypeSpec.Bracing record, Copy copy, int fromStation, int toStation) {
    Optional<Point> from =
        point(
            record.from(),
            copy.from(),
            copy.mirrored(),
            record.fromAcross(),
            record.fromUp(),
            fromStation);
    Optional<Point> to =
        point(record.to(), copy.to(), copy.mirrored(), record.toAcross(), record.toUp(), toStation);
    if (from.isEmpty() || to.isEmpty() || !kept(record.where(), from.get(), to.get())) {
      return Optional.empty();
    }

    long fromColumn = column(row, from.get());
    long toColumn = column(row, to.get());
    Point start = from.get();
    Point end = to.get();
    if (from.get().across() != 0
        && to.get().across() != 0
        && sameColumn(block(fromColumn, start), block(toColumn, end))) {
      int move = 0;
      while (move < MOST_MOVED
          && (hosted(block(fromColumn, out(start, move)))
              || hosted(block(toColumn, out(end, move))))) {
        move++;
      }
      start = out(start, move);
      end = out(end, move);
    } else {
      start = cleared(fromColumn, start);
      end = cleared(toColumn, end);
    }

    requireFree(row, fromColumn, start, toColumn, end);
    return Optional.of(
        new Line(
            frame.first + fromStation,
            toStation - fromStation,
            fromColumn,
            toColumn,
            start.across() - fromColumn,
            start.height() - top(fromColumn, fromStation),
            end.across() - toColumn,
            end.height() - top(toColumn, toStation)));
  }

  // Ends beside a host's deck

  /// An end that is a block of a host's deck, or stands over or under one, moves outward from the
  /// line a block at a time until it does not, at most [#MOST_MOVED] blocks. An end at the center
  /// has no way out and stays. An end keeps the column it is placed from, so each move is one block
  /// across. The two ends of a line that stands in one column move together, so that a hanger stays
  /// upright, unless one of them is at the center: then the other moves by itself and the line can
  /// lean.
  private Point cleared(long column, Point point) {
    int move = 0;
    while (move < MOST_MOVED && hosted(block(column, out(point, move)))) {
      move++;
    }
    return out(point, move);
  }

  /// A point a number of blocks farther from the line.
  private static Point out(Point point, int blocks) {
    long across = point.across() + (long) Long.signum(point.across()) * blocks;
    return new Point(point.station(), across, point.height());
  }

  private boolean hosted(Position at) {
    return frame.hostColumns.containsKey(new Position(at.x(), 0, at.z()));
  }

  private static boolean sameColumn(Position one, Position other) {
    return one.x() == other.x() && one.z() == other.z();
  }

  private long top(long column, int k) {
    return frame.columns.highest(column, frame.first + k).orElseThrow().top();
  }

  private static boolean kept(TypeSpec.Where where, Point from, Point to) {
    return switch (where) {
      case ANY -> true;
      case ABOVE -> from.height() > to.height();
      case BELOW -> from.height() < to.height();
    };
  }

  private long column(int row, Point point) {
    int station = frame.first + point.station();
    return frame
        .columns
        .placing(point.across(), List.of(station))
        .orElseThrow(() ->
            frame.stop(
                "braces",
                row,
                "from",
                "a line has no built section at station " + station + " to be placed from"));
  }

  /// Refuses a line that would take a block of a host's deck or of the clear space, and remembers
  /// the blocks it does take.
  private void requireFree(int row, long fromColumn, Point from, long toColumn, Point to) {
    for (Position at : segment(block(fromColumn, from), block(toColumn, to))) {
      if (frame.reserved.contains(at)) {
        throw frame.stop(
            "braces",
            row,
            "from",
            "a line would take the block at "
                + at.x()
                + ", "
                + at.y()
                + ", "
                + at.z()
                + ", which is the deck of the host or the clear space");
      }
      cells.add(at);
    }
  }

  private Position block(long column, Point point) {
    int station = frame.first + point.station();
    Position at = frame.walk.beside(column, point.across() - column, station);
    return new Position(at.x(), frame.world(point.height()), at.z());
  }

  /// The blocks the Engine lays for a brace, one for each step of its longest side.
  static List<Position> segment(Position from, Position to) {
    long dx = to.x() - from.x();
    long dy = to.y() - from.y();
    long dz = to.z() - from.z();
    long n = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
    var blocks = new ArrayList<Position>();
    blocks.add(from);
    for (long i = 1; i <= n; i++) {
      blocks.add(
          new Position(
              from.x() + Math.floorDiv(2 * i * dx + n, 2 * n),
              from.y() + Math.floorDiv(2 * i * dy + n, 2 * n),
              from.z() + Math.floorDiv(2 * i * dz + n, 2 * n)));
    }
    return blocks;
  }

  // The Engine's braces

  private void emit(TypeSpec.Bracing record, Brace.Parts parts, List<Line> lines) {
    Map<Offsets, List<Line>> groups = new LinkedHashMap<>();
    lines.stream()
        .sorted(Comparator.comparingInt(Line::station))
        .forEach(line ->
            groups
                .computeIfAbsent(
                    new Offsets(
                        line.step(),
                        line.fromAcross(),
                        line.fromUp(),
                        line.toAcross(),
                        line.toUp()),
                    _ -> new ArrayList<>())
                .add(line));
    groups.forEach((offsets, group) -> {
      for (List<Line> run : runs(group)) {
        brace(parts, offsets, run);
      }
    });
  }

  /// Splits lines in station order into runs whose stations are evenly spaced.
  private static List<List<Line>> runs(List<Line> lines) {
    var runs = new ArrayList<List<Line>>();
    for (Line line : lines) {
      List<Line> run = runs.isEmpty() ? null : runs.getLast();
      if (run != null && follows(run, line.station())) {
        run.add(line);
      } else {
        runs.add(new ArrayList<>(List.of(line)));
      }
    }
    return runs;
  }

  private static boolean follows(List<Line> run, int station) {
    int gap = station - run.getLast().station();
    return gap > 0
        && (run.size() == 1 || gap == run.getLast().station() - run.get(run.size() - 2).station());
  }

  private void brace(Brace.Parts parts, Offsets offsets, List<Line> run) {
    var from = prefix + "_" + names + "_from";
    var to = prefix + "_" + names + "_to";
    names++;
    for (Line line : run) {
      anchor(line.fromColumn(), line.station(), from);
      anchor(line.toColumn(), line.station() + line.step(), to);
    }
    long every = run.size() == 1 ? 1 : run.get(1).station() - run.getFirst().station();
    braces.add(
        new Brace(
            new Brace.End(new Name(from), offsets.fromAcross(), offsets.fromUp()),
            new Brace.End(new Name(to), offsets.toAcross(), offsets.toUp()),
            offsets.step(),
            every,
            run.getFirst().station(),
            parts));
  }

  private void anchor(long column, int station, String name) {
    var highest = frame.columns.highest(column, station).orElseThrow();
    frame.columns.anchor(column, station, highest.bottom(), highest.top(), name);
  }
}
