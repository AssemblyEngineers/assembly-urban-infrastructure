package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.SolvedCell;

/// The straight members between guides and supports: the lines of each record, and the Engine's
/// braces that lay them.
///
/// The Engine lays a brace from every station a whole number of `every` past its `start` at which
/// both sections it names are. So each run of evenly spaced lines gets two names of its own, at its
/// own stations and nowhere else.
///
/// A record that names a joint gives its braces the Engine's joints. Their blocks are worked out
/// here by the Engine's rule, so that every check sees them, and a line saved block by block saves
/// them.
///
/// A line of a record that sets `clear_over_deck` is left out where it would leave less room than
/// that above a bridge's deck.
final class BraceLayout {
  private final Frame frame;
  private final List<GuideRun> guides;
  private final List<Leg> legs;
  private final String prefix;
  private final List<Brace> braces = new ArrayList<>();
  private final List<BraceLine> lines = new ArrayList<>();

  /// The lines in the order of `lines`, each with what an Engine brace says of it.
  private final List<Line> found = new ArrayList<>();

  /// What the two ends of each line are on, in the order of `lines`.
  private final List<Ties> ties = new ArrayList<>();

  /// Where each group of lines that one Engine brace could lay begins in `lines`.
  private final List<Integer> groups = new ArrayList<>();

  private final Set<Position> cells = new LinkedHashSet<>();
  private final Set<Position> joints = new LinkedHashSet<>();
  private final List<SolvedCell> saved = new ArrayList<>();

  /// The highest run of each column that a line ends on, as it was when first asked for.
  private final Map<Stationed, Columns.Span> highest = new HashMap<>();

  /// The top of the deck in each column that has one, once [#hangsLow] asks for it.
  private @Nullable Map<Position, Long> deckTops;

  private int names;

  /// The pairs of stations between which a line of the record being laid lost an end to a structure
  /// that this one meets.
  private final Set<List<Integer>> lost = new HashSet<>();

  /// How far an end is moved off a host's deck.
  static final int MOST_MOVED = 2;

  /// One end of a line: its structure station, its offset and its height.
  ///
  /// @param turn where the rectangle of the leg that it is on lies, or null
  private record Point(int station, long across, long height, LegShapes.@Nullable Turn turn) {}

  /// The column an end is placed from, and whether the sweep still has it.
  private record Column(long across, boolean built) {}

  /// One line to lay, and how far its ends are from the columns they are placed from.
  private record Line(BraceLine laid, Offsets offsets) {
    int station() {
      return laid.from().station();
    }
  }

  /// What the lines of one Engine brace have in common.
  private record Offsets(int step, long fromAcross, long fromUp, long toAcross, long toUp) {}

  /// A column at one station.
  private record Stationed(long column, int station) {}

  /// What one end of a line is on: a guide or a support, its side and the structure station.
  record Tie(Name on, int sign, int station) {}

  /// The two of a line.
  ///
  /// @param clearOverDeck what the line's record writes
  record Ties(Tie first, Tie last, OptionalLong clearOverDeck) {}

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

  /// The lines of every record where they are laid, in the order the Engine gets them.
  List<BraceLine> lines() {
    return lines;
  }

  /// What the ends of each line are on, in the order of [#lines].
  List<Ties> ties() {
    return ties;
  }

  /// The run of a guide that an end of a line is on, empty for one on a support.
  Optional<GuideRun> run(Tie on) {
    return run(on.on(), on.sign(), frame.first + on.station());
  }

  private Optional<GuideRun> run(Name guide, int sign, int station) {
    return guides.stream()
        .filter(run -> run.spec().name().equals(guide) && run.sign() == sign && run.runsAt(station))
        .findFirst();
  }

  /// Every block that a line takes, its joints apart.
  Set<Position> cells() {
    return cells;
  }

  /// Every block that a joint of a line can be in, none of a host's deck among them.
  Set<Position> joints() {
    return joints;
  }

  /// The blocks of the lines that the sweep does not lay, to be saved one by one, once [#save] has
  /// worked them out.
  List<SolvedCell> saved() {
    return saved;
  }

  void lay() {
    for (int i = 0; i < frame.spec.braces().size(); i++) {
      TypeSpec.Bracing record = frame.spec.braces().get(i);
      Brace.Parts parts = parts(record.brace(), PartClasses.BRACE - i);
      int rank = PartClasses.JOINT - i;
      Optional<Brace.Parts> closing = record.joint().map(joint -> parts(joint, rank));
      var kept = new LinkedHashMap<Line, Ties>();
      for (Copy copy : copies(record)) {
        for (int[] stations : stations(record, copy)) {
          var on =
              new Ties(
                  new Tie(record.from(), copy.from(), stations[0]),
                  new Tie(record.to(), copy.to(), stations[1]),
                  record.clearOverDeck());
          line(i, record, parts, closing, copy, stations[0], stations[1])
              .ifPresent(line -> kept.putIfAbsent(line, on));
        }
      }
      cut(kept);
      group(kept);
    }
    emit();
    Set<Position> held = holders(lines).keySet();
    held.stream().filter(at -> !frame.hostDeck.contains(at)).forEach(cells::add);
    lines.stream()
        .flatMap(line -> line.jointBlocks().stream())
        .filter(at -> !frame.hostDeck.contains(at))
        .forEach(joints::add);
  }

  /// Leaves out each line of a record with a block or a joint in the columns of a structure that
  /// this one meets, and the lines between the same two stations on the other sides, so that no
  /// half of a pair hangs in the air.
  private void cut(Map<Line, Ties> record) {
    var met =
        record.entrySet().stream()
            .filter(line -> reaches(line.getKey().laid()))
            .map(line -> between(line.getValue()))
            .collect(Collectors.toSet());
    met.addAll(lost);
    record.values().removeIf(on -> met.contains(between(on)));
    lost.clear();
  }

  private boolean reaches(BraceLine line) {
    return Stream.concat(line.blocks().stream(), line.jointBlocks().stream())
        .anyMatch(frame.joined::theirs);
  }

  private static List<Integer> between(Ties on) {
    return List.of(on.first().station(), on.last().station());
  }

  /// Saves block by block every line that has a joint where the sweep must lay none: in a block of
  /// a host's deck, or in one that the file saves as something other than air, which the Engine
  /// would give to the joint, since it ranks above every saved part. A line saved so has blocks of
  /// its own that can do the same to another, so this goes on until a pass changes nothing. A line
  /// is only ever added to the saved ones, so it ends. The lines are looked at in their own order.
  ///
  /// @param swept whether the sweep has a block there that a joint gives way to
  /// @param taken the cells that are saved apart from the lines
  /// @return whether any line was added, so that [#braces] has changed
  boolean yieldJoints(Predicate<Position> swept, Collection<SolvedCell> taken) {
    var forbidden = new HashSet<>(frame.hostDeck);
    forbidden.addAll(solid(taken));
    lines.stream().filter(BraceLine::saved).forEach(line -> forbid(forbidden, line));

    boolean yielded = false;
    boolean again = true;
    while (again) {
      again = false;
      // A block of a line that the sweep lays is one a joint gives way to.
      Set<Position> lined =
          lines.stream()
              .filter(line -> !line.saved())
              .flatMap(line -> line.blocks().stream())
              .collect(Collectors.toSet());
      for (int i = 0; i < lines.size(); i++) {
        BraceLine line = lines.get(i);
        boolean caught =
            !line.saved()
                && line.jointBlocks().stream()
                    .anyMatch(
                        at -> forbidden.contains(at) && !lined.contains(at) && !swept.test(at));
        if (caught) {
          lines.set(i, line.asSaved());
          forbid(forbidden, line);
          again = true;
          yielded = true;
        }
      }
    }
    if (yielded) {
      emit();
    }
    return yielded;
  }

  /// The places of the cells that a joint gives way to, which are all but those of air.
  private static List<Position> solid(Collection<SolvedCell> cells) {
    return cells.stream()
        .filter(cell -> !Closing.air(requireNonNull(cell.part())))
        .map(SolvedCell::at)
        .toList();
  }

  /// Whether a joint may stand at a place and no block of a line does, so that air which is saved
  /// there gives way to the joint.
  boolean jointAlone(Position at) {
    return joints.contains(at) && !cells.contains(at);
  }

  private static void forbid(Set<Position> forbidden, BraceLine line) {
    forbidden.addAll(line.blocks());
    forbidden.addAll(line.jointBlocks());
  }

  /// Works out the cells of the saved lines: their blocks, then their joints where nothing else of
  /// the structure or of a host is, by the same rules as the sweep's.
  ///
  /// @param swept whether the sweep has a block there that a joint gives way to
  /// @param taken the cells that are saved apart from the lines
  void save(Predicate<Position> swept, Collection<SolvedCell> taken) {
    Map<Position, BraceLine> holders = holders(lines);
    holders.keySet().removeIf(frame.hostDeck::contains);
    List<BraceLine> kept = lines.stream().filter(BraceLine::saved).toList();
    Map<Position, Part> parts = LineBlocks.lower(frame, kept);
    holders.forEach((at, line) -> {
      if (line.saved()) {
        saved.add(new SolvedCell(at, null, parts.get(at)));
      }
    });

    var others = lines.stream().flatMap(line -> line.blocks().stream()).collect(Collectors.toSet());
    others.addAll(solid(taken));
    LineBlocks.joints(frame, kept)
        .forEach((at, part) -> {
          if (joints.contains(at) && !others.contains(at) && !swept.test(at)) {
            saved.add(new SolvedCell(at, null, part));
          }
        });
  }

  /// The line that has each block of some lines, as between braces of one sweep: where two reach a
  /// block, the record written first has it, and within a record the later line.
  ///
  /// @param lines the lines of the records in the order of `braces`
  static Map<Position, BraceLine> holders(List<BraceLine> lines) {
    var holders = new LinkedHashMap<Position, BraceLine>();
    for (BraceLine line : lines) {
      for (Position at : line.blocks()) {
        holders.merge(at, line, (held, next) -> held.row() == next.row() ? next : held);
      }
    }
    return holders;
  }

  /// The parts of a brace entry of the kit at a rank.
  private Brace.Parts parts(Name entry, int rank) {
    Kit kit = frame.request.kit();
    return kit.brace(
        entry, (_, state) -> Optional.of(frame.part(PartClasses.Kind.STRUCTURE, rank, state)));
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

  /// The blocks of the lines whose two ends are both on guides, where the guides stand as given,
  /// with no support placed. No end is moved off a host's deck and nothing is refused.
  List<List<Position>> betweenGuides() {
    var found = new ArrayList<List<Position>>();
    for (TypeSpec.Bracing record : frame.spec.braces()) {
      if (frame.spec.guide(record.from()).isPresent()
          && frame.spec.guide(record.to()).isPresent()) {
        for (Copy copy : copies(record)) {
          for (int[] stations : stations(record, copy)) {
            between(record, copy, stations).ifPresent(found::add);
          }
        }
      }
    }
    return found;
  }

  private Optional<List<Position>> between(TypeSpec.Bracing record, Copy copy, int[] stations) {
    Optional<Point> from =
        point(
            record.from(),
            copy.from(),
            copy.mirrored(),
            record.fromAcross(),
            record.fromUp(),
            stations[0]);
    Optional<Point> to =
        point(
            record.to(), copy.to(), copy.mirrored(), record.toAcross(), record.toUp(), stations[1]);
    if (from.isEmpty() || to.isEmpty() || !kept(record.where(), from.get(), to.get())) {
      return Optional.empty();
    }
    Position first = block(from.get().across(), from.get());
    Position last = block(to.get().across(), to.get());
    return hangsLow(record, first, last) ? Optional.empty() : Optional.of(segment(first, last));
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
      return run(name, sign, station)
          .map(run ->
              new Point(
                  k,
                  outward(run.across(station), sign, move),
                  run.height(station) + movedUp,
                  null));
    }
    int entry = entry(name);
    return legs.stream()
        .filter(leg -> leg.place().entry() == entry && leg.sign() == sign && leg.runsAt(k))
        .findFirst()
        .map(leg ->
            new Point(k, outward(leg.column(), sign, move), leg.top() + movedUp, leg.turn()));
  }

  /// Moves an offset outward on the left or the right, and to the right at the center.
  private static long outward(long across, int sign, long move) {
    return sign < 0 ? across - move : across + move;
  }

  private Optional<Line> line(
      int row,
      TypeSpec.Bracing record,
      Brace.Parts parts,
      Optional<Brace.Parts> closing,
      Copy copy,
      int fromStation,
      int toStation) {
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

    Optional<List<Column>> placed = columns(row, from.get(), to.get());
    if (placed.isEmpty()) {
      return Optional.empty();
    }
    Column fromColumn = placed.get().getFirst();
    Column toColumn = placed.get().getLast();
    Point start = from.get();
    Point end = to.get();
    if (from.get().across() != 0
        && to.get().across() != 0
        && sameColumn(block(fromColumn.across(), start), block(toColumn.across(), end))) {
      int move = 0;
      while (move < MOST_MOVED
          && (hosted(block(fromColumn.across(), out(start, move)))
              || hosted(block(toColumn.across(), out(end, move))))) {
        move++;
      }
      start = out(start, move);
      end = out(end, move);
    } else {
      start = cleared(fromColumn.across(), start);
      end = cleared(toColumn.across(), end);
    }

    BraceLine.End first = end(fromColumn, from.get(), start);
    BraceLine.End second = end(toColumn, to.get(), end);
    if (hangsLow(record, first.at(), second.at())) {
      return Optional.empty();
    }
    boolean cut = cut(row, first.at(), second.at());
    if (closing.isPresent()) {
      requireJoints(row, first.at(), second.at());
    }
    boolean saved = cut || unlaid(fromColumn, start) || unlaid(toColumn, end);
    var offsets =
        offsets(
            new Stationed(fromColumn.across(), fromStation),
            start,
            new Stationed(toColumn.across(), toStation),
            end,
            saved);
    var laid = new BraceLine(row, parts, closing, first, second, saved);
    return Optional.of(new Line(laid, offsets));
  }

  /// Whether the sweep cannot lay a line with this end: it has no section to place it from, or
  /// would put it elsewhere than the rectangle of its leg does.
  private boolean unlaid(Column column, Point point) {
    return !column.built() || apart(column.across(), point);
  }

  /// How far the ends of a line are from the columns they are placed from. A line that is saved
  /// block by block is placed from none, and a rectangle may leave it none to measure from.
  private Offsets offsets(Stationed from, Point start, Stationed to, Point end, boolean saved) {
    int step = to.station() - from.station();
    if (saved && (start.turn() != null || end.turn() != null)) {
      return new Offsets(step, 0, 0, 0, 0);
    }
    return new Offsets(
        step,
        start.across() - from.column(),
        start.height() - top(from.column(), from.station()),
        end.across() - to.column(),
        end.height() - top(to.column(), to.station()));
  }

  /// One end of a line, at `laid`, which is `point` unless it was moved off a host's deck.
  private BraceLine.End end(Column column, Point point, Point laid) {
    return new BraceLine.End(
        block(column.across(), laid),
        frame.first + laid.station(),
        column.across(),
        laid.across(),
        laid.across() != point.across());
  }

  // Lines that would hang low over the deck

  /// Whether a line would leave fewer clear blocks above a bridge's deck than its record asks: a
  /// block of it or of its joints stands above the top of the deck in its column with less room
  /// between them. What is in the deck or under it is not above it.
  private boolean hangsLow(TypeSpec.Bracing record, Position from, Position to) {
    if (record.clearOverDeck().isEmpty()) {
      return false;
    }
    long clear = record.clearOverDeck().getAsLong();
    var blocks = new ArrayList<>(segment(from, to));
    if (record.joint().isPresent()) {
      blocks.addAll(joints(from, to));
    }
    if (deckTops == null) {
      deckTops = deckTops();
    }
    Map<Position, Long> tops = deckTops;
    return blocks.stream()
        .anyMatch(at -> {
          Long top = tops.get(new Position(at.x(), 0, at.z()));
          return top != null && at.y() > top && at.y() - top <= clear;
        });
  }

  /// The top of the deck in each column that it covers, by the column at height 0: a host's deck as
  /// it is, or the bridge's own at the height of the line at each station.
  private Map<Position, Long> deckTops() {
    var tops = new HashMap<Position, Long>();
    if (frame.request.deck() instanceof TypeDeck.Carried) {
      frame.hostDeck.forEach(at -> tops.merge(new Position(at.x(), 0, at.z()), at.y(), Math::max));
      return tops;
    }
    for (long across = frame.left; across <= frame.right; across++) {
      for (int station = frame.first; station <= frame.last(); station++) {
        long top = frame.world(frame.line(station));
        for (Position at : frame.walk.stretch(across, station)) {
          if (!frame.gapped(at)) {
            tops.merge(new Position(at.x(), 0, at.z()), top, Math::max);
          }
        }
      }
    }
    return tops;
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
    return new Point(point.station(), across, point.height(), point.turn());
  }

  private boolean hosted(Position at) {
    return frame.hostColumns.containsKey(new Position(at.x(), 0, at.z()));
  }

  private static boolean sameColumn(Position one, Position other) {
    return one.x() == other.x() && one.z() == other.z();
  }

  private long top(long column, int k) {
    return frame.columns.topBeforeDeck(column, frame.first + k);
  }

  private static boolean kept(TypeSpec.Where where, Point from, Point to) {
    return switch (where) {
      case ANY -> true;
      case ABOVE -> from.height() > to.height();
      case BELOW -> from.height() < to.height();
    };
  }

  /// The columns that the two ends of a line are placed from, or empty for a line that is left out,
  /// as one is at a station where nothing is built because rock carries a host's deck.
  private Optional<List<Column>> columns(int row, Point from, Point to) {
    Optional<Column> first = column(from);
    Optional<Column> second = column(to);
    if (given(from, first) || given(to, second)) {
      lost.add(List.of(from.station(), to.station()));
      return Optional.empty();
    }
    if (first.isPresent() && second.isPresent()) {
      return Optional.of(List.of(first.get(), second.get()));
    }
    if (onRock(from, to)) {
      return Optional.empty();
    }
    int station = frame.first + (first.isEmpty() ? from : to).station();
    throw frame.stop(
        "braces",
        row,
        "from",
        "a line has no built section at station " + station + " to be placed from");
  }

  /// Whether the column of an end went to a structure that this one meets, so that the end has no
  /// place of its own and would be placed from another column.
  private boolean given(Point point, Optional<Column> placed) {
    return placed.map(column -> column.across() != point.across()).orElse(true)
        && frame.walk.stretch(point.across(), frame.first + point.station()).stream()
            .anyMatch(frame.joined::theirs);
  }

  /// The column an end is placed from: the built one, or, when a host's deck took every one that it
  /// could be, the one it would be placed from had the deck taken nothing. The sweep cannot lay a
  /// line from such a column. Empty when there was none to begin with.
  private Optional<Column> column(Point point) {
    int station = frame.first + point.station();
    Optional<Long> built = frame.columns.placing(point.across(), List.of(station));
    return built
        .map(across -> new Column(across, true))
        .or(() ->
            frame
                .columns
                .placingBeforeDeck(point.across(), station)
                .map(across -> new Column(across, false)))
        // The rectangle of a leg says where its end is by itself.
        .or(() -> Optional.ofNullable(point.turn()).map(_ -> new Column(point.across(), false)));
  }

  /// Whether bearing rock reaches the height of a line in some block from one end across to the
  /// other, so that rock carries the deck there.
  private boolean onRock(Point from, Point to) {
    return Stream.of(from, to)
        .anyMatch(end ->
            LongStream.rangeClosed(
                    Math.min(from.across(), to.across()), Math.max(from.across(), to.across()))
                .boxed()
                .flatMap(across -> frame.walk.stretch(across, frame.first + end.station()).stream())
                .anyMatch(at -> {
                  OptionalLong bearing = frame.request.ground().bearing(at.x(), at.z());
                  return bearing.isPresent() && bearing.getAsLong() >= frame.world(end.height());
                }));
  }

  /// Whether a host's deck takes a part of a line. It can when the blocks of both ends are clear of
  /// the deck's columns, as the deck of a bridge's own does: the line stays where it is without
  /// those blocks. Refuses any other line that would take a block of the deck, and every line that
  /// would take one of the clear space.
  private boolean cut(int row, Position from, Position to) {
    boolean clear = !hosted(from) && !hosted(to);
    boolean cut = false;
    for (Position at : segment(from, to)) {
      if (clear && frame.hostDeck.contains(at)) {
        cut = true;
      } else if (frame.reserved.contains(at)) {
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
    }
    return cut;
  }

  /// Refuses a line one of whose joints would take a block of the clear space. A joint in a block
  /// of a host's deck is left out instead, and the deck's block holds what the joint would have.
  private void requireJoints(int row, Position from, Position to) {
    for (Position at : joints(from, to)) {
      if (frame.reserved.contains(at) && !frame.hostDeck.contains(at)) {
        throw frame.stop(
            "braces",
            row,
            "joint",
            "a joint would take the block at "
                + at.x()
                + ", "
                + at.y()
                + ", "
                + at.z()
                + ", which is the clear space");
      }
    }
  }

  /// The block of an end of a line: of the walk's cells beside the column it is placed from, or of
  /// the grid of the rectangle that it is on.
  private Position block(long column, Point point) {
    int station = frame.first + point.station();
    Position at =
        point.turn() == null
            ? frame.walk.beside(column, point.across() - column, station)
            : point.turn().column(point.across(), point.station());
    return new Position(at.x(), frame.world(point.height()), at.z());
  }

  /// Whether the Engine, which lays along the walk, would put an end elsewhere than [#block] does.
  private boolean apart(long column, Point point) {
    if (point.turn() == null) {
      return false;
    }
    Position walked =
        frame.walk.beside(column, point.across() - column, frame.first + point.station());
    return !sameColumn(walked, block(column, point));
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

  /// The blocks in which the Engine lays the joints of a segment: wherever two blocks in a row
  /// share no face, the blocks of a walk between them that moves along the longer of the segment's
  /// two level runs, X when they are equal, then along the other, then up. The segment is followed
  /// from its lower end, and from `from` when both are at one height, so a joint is never above the
  /// lower of the two blocks it closes.
  static List<Position> joints(Position from, Position to) {
    Position low = to.y() < from.y() ? to : from;
    Position high = to.y() < from.y() ? from : to;
    boolean alongX = Math.abs(high.x() - low.x()) >= Math.abs(high.z() - low.z());
    List<Position> line = segment(low, high);
    var joints = new ArrayList<Position>();
    for (int i = 0; i + 1 < line.size(); i++) {
      Position at = line.get(i);
      Position next = line.get(i + 1);
      Position first =
          alongX ? new Position(next.x(), at.y(), at.z()) : new Position(at.x(), at.y(), next.z());
      var second = new Position(next.x(), at.y(), next.z());
      if (!first.equals(at) && !first.equals(next)) {
        joints.add(first);
      }
      if (!second.equals(at) && !second.equals(next) && !second.equals(first)) {
        joints.add(second);
      }
    }
    return joints;
  }

  // The Engine's braces

  /// Takes the lines of one record in groups that one Engine brace could lay. The lines that the
  /// sweep cannot lay are grouped with those it can, so that the order of all of them is the one
  /// the braces would have.
  private void group(Map<Line, Ties> record) {
    Map<Offsets, List<Line>> alike = new LinkedHashMap<>();
    record.keySet().stream()
        .sorted(Comparator.comparingInt(Line::station))
        .forEach(line -> alike.computeIfAbsent(line.offsets(), _ -> new ArrayList<>()).add(line));
    alike
        .values()
        .forEach(group -> {
          groups.add(found.size());
          group.forEach(line -> {
            found.add(line);
            lines.add(line.laid());
            ties.add(record.get(line));
          });
        });
  }

  /// Gives the sweep one Engine brace for each run of lines that it lays, in place of any given
  /// before.
  private void emit() {
    frame.columns.dropBraceEnds();
    braces.clear();
    names = 0;
    for (int group = 0; group < groups.size(); group++) {
      int end = group + 1 < groups.size() ? groups.get(group + 1) : found.size();
      var laid = new ArrayList<Line>();
      for (int i = groups.get(group); i < end; i++) {
        if (!lines.get(i).saved()) {
          laid.add(found.get(i));
        }
      }
      runs(laid).forEach(this::brace);
    }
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

  private void brace(List<Line> run) {
    Offsets offsets = run.getFirst().offsets();
    BraceLine first = run.getFirst().laid();
    var from = prefix + "_" + names + "_from";
    var to = prefix + "_" + names + "_to";
    names++;
    for (Line line : run) {
      anchor(line.laid().from().column(), line.station(), from);
      anchor(line.laid().to().column(), line.laid().to().station(), to);
    }
    long every = run.size() == 1 ? 1 : run.get(1).station() - run.getFirst().station();
    braces.add(
        new Brace(
            new Brace.End(new Name(from), offsets.fromAcross(), offsets.fromUp()),
            new Brace.End(new Name(to), offsets.toAcross(), offsets.toUp()),
            offsets.step(),
            every,
            run.getFirst().station(),
            first.parts(),
            first.joints()));
  }

  private void anchor(long column, int station, String name) {
    Columns.Span top =
        highest.computeIfAbsent(
            new Stationed(column, station),
            at -> frame.columns.highest(at.column(), at.station()).orElseThrow());
    frame.columns.braceEnd(column, station, top, name);
  }
}
