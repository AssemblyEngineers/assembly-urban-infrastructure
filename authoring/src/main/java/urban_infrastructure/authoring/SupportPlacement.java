package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// One answer to one question, as [Supports#place] gives it: the structure's own clearance, then
/// the places each support can take, then the layout among them.
///
/// Stations here count from the start of the structure.
final class SupportPlacement {
  /// One wanted support.
  ///
  /// @param wanted its first station where the type wants it
  /// @param at what becomes of it there
  /// @param free the first stations it can stand at, with what it stands on there
  private record Wanted(
      int row, int wanted, SupportJudge.Verdict at, TreeMap<Integer, SupportJudge.Standing> free) {
    boolean leftOut() {
      return free.isEmpty();
    }
  }

  /// A cell that fails a rule of the structure itself.
  private record Fault(String reason, Optional<Name> crossed) {}

  /// The blocks that are clear between the bridge and what is below it, and how many have to be.
  /// Fewer than none are left where the bridge would take what is there.
  record Room(long left, long needed) {}

  /// What a bridge knows of its world and of itself, beyond the question, that lets something built
  /// under natural ground be. A question asked of [Supports#place] comes without it, and there
  /// every built block under the structure is in its way.
  ///
  /// @param ground whether the block at a cell is natural ground itself, which buries what is under
  ///   it
  /// @param abutments the columns, at height 0, that the abutments stand in
  /// @param structures the named structures that a leg or footing must stand clear of
  /// @param otherBridges those of some cells that hold a block of another bridge, which the deck
  ///   passes over though nothing names it
  /// @param walls the full blocks of the bridges beside, which an end of the bridge can leave to
  ///   them
  /// @param passedUnder those of some cells under the deck that do not stand in the way of a
  ///   support's column: what a bridge at a crossing built, and what a bridge linked by `beside`
  ///   carries clear of the ground
  record Underground(
      Predicate<Position> ground,
      Set<Position> abutments,
      Set<Name> structures,
      Function<List<Position>, Set<Position>> otherBridges,
      Set<Position> walls,
      Function<List<Position>, Set<Position>> passedUnder) {
    static final Underground UNKNOWN =
        new Underground(_ -> false, Set.of(), Set.of(), _ -> Set.of(), Set.of(), _ -> Set.of());

    /// A road names the whole column. A structure read from its solved file names only its cells,
    /// as do the blocks that stand off a road, and a bridge beside names nothing.
    boolean namesColumn(Supports.Below below) {
      return below.kind() != Supports.Below.Kind.BESIDE
          && below.kind() != Supports.Below.Kind.BLOCKS
          && !structures.contains(below.name());
    }

    /// Of the heights of a column that hold something built, the highest first, those with no
    /// natural ground between them and the block at `low`: all of those at it or above it, and
    /// every one below it down to the highest natural ground there.
    List<Long> uncovered(Position column, long low, List<Long> built) {
      if (built.isEmpty()) {
        return built;
      }

      long cover =
          LongStream.iterate(low - 1, y -> y > built.getLast(), y -> y - 1)
              .filter(y -> ground.test(new Position(column.x(), y, column.z())))
              .findFirst()
              .orElse(Long.MIN_VALUE);
      return built.stream().filter(y -> y > cover).toList();
    }
  }

  /// One thing that stops a bridge.
  ///
  /// @param still the reason that a support kept out for water could still not stand for with
  ///   `in_water`, empty when it could, and for anything else
  /// @param obstruction the roadway or water cell that limits the clearance, a built block that
  ///   stopped the solve, or one that took a place from a layout that keeps the least distance or
  ///   `max_span`
  /// @param turned for `turns_water`, the water and the ground that it would wet
  record Stopping(
      Supports.Rejection rejection,
      String still,
      Optional<Room> room,
      Optional<Position> obstruction,
      Optional<StructureWater.Turned> turned) {
    Stopping(
        Supports.Rejection rejection,
        String still,
        Optional<Room> room,
        Optional<Position> obstruction) {
      this(rejection, still, room, obstruction, Optional.empty());
    }

    Stopping(Supports.Rejection rejection, String still) {
      this(rejection, still, Optional.empty(), Optional.empty());
    }
  }

  private final Supports.Question question;
  private final Underground underground;
  private final int length;
  private final SupportColumns columns;

  /// The columns as a support sees them that does not ask for rock.
  private final SupportColumns firm;

  private final LegShapes shapes;

  private final SupportJudge judge;

  /// Judges as the bridge would with `in_water`.
  private final SupportJudge wading;

  /// Judges a support at an end of the line, which leaves to a bridge beside its full blocks.
  private final SupportJudge sharing;

  /// What [#stops] gives, those of the supports first.
  private final List<Stopping> stops = new ArrayList<>();

  /// How many of [#stops] are of single supports, or of the structure itself.
  private int single;

  /// The lowest of the supports that water keeps out and the answer leaves out.
  private @Nullable Stopping leftOut;

  private final List<Supports.Rejection> rejections = new ArrayList<>();

  /// The stations of the places where the ground holds the deck in place of a support that is left
  /// out.
  private final BitSet rested = new BitSet();

  private final Map<Position, Long> bearings = new TreeMap<>();

  /// The built blocks that took a place from a support.
  private final Set<Position> taken = new TreeSet<>(SupportJudge.FIRST);

  /// The cells of bridges beside that took a place from a support.
  private final Set<Position> beside = new TreeSet<>(SupportJudge.FIRST);

  /// The blocks of other bridges under the deck that nothing names.
  private final Set<Position> passedOver = new TreeSet<>(SupportJudge.FIRST);

  private OptionalLong widest = OptionalLong.empty();
  private final Map<Integer, Integer> moves = new TreeMap<>();

  /// The design of each row, once it is asked.
  private @Nullable List<String> designs;

  SupportPlacement(Supports.Question question) {
    this(question, Underground.UNKNOWN);
  }

  SupportPlacement(Supports.Question question, Underground underground) {
    this.question = question;
    this.underground = underground;
    this.length = question.last() - question.first();
    this.columns = new SupportColumns(question.world());
    this.firm = new SupportColumns(question.world(), true);
    this.shapes =
        new LegShapes(question.walk(), question.first(), question.last(), question.deck());
    this.judge =
        new SupportJudge(
            question, shapes, columns, firm, question.inWater(), underground, Set.of());
    this.wading = new SupportJudge(question, shapes, columns, firm, true, underground, Set.of());
    this.sharing =
        new SupportJudge(
            question, shapes, columns, firm, question.inWater(), underground, underground.walls());
  }

  /// The length in stations of the span that was too long, once [#answer] has refused a layout for
  /// `max_span`.
  OptionalLong widest() {
    return widest;
  }

  /// The built blocks that took a place from a support, in the order in which they are told.
  List<Position> taken() {
    return List.copyOf(taken);
  }

  /// Every built cell that no name covers and that was in the way of a place which was tried.
  Set<Position> unnamed() {
    return judge.unnamed();
  }

  /// The blocks of other bridges that did not stop the look under the deck. Only once the bridge is
  /// laid does it show whether it sets anything in their cells.
  Set<Position> passedOver() {
    return Collections.unmodifiableSet(passedOver);
  }

  /// Why a bridge stops, once [#answer] has run, and empty when it does not. These are the
  /// rejections of that answer and, without `in_water`, the first support that water keeps out of
  /// those the answer leaves out. Those of single supports run from the start of the line, and what
  /// is wrong with the layout as a whole follows them.
  List<Stopping> stops() {
    var all = new ArrayList<>(stops.subList(0, single));
    if (leftOut != null) {
      all.add(leftOut);
    }
    all.sort(Comparator.comparingInt(stop -> stop.rejection().station()));
    all.addAll(stops.subList(single, stops.size()));
    return all;
  }

  /// How many stations [#answer] moves each support with `at`, by its row. A refused question has
  /// no layout, so there each is taken to go to its free place nearest to where it is wanted.
  Map<Integer, Integer> moves() {
    return moves;
  }

  /// The stop for a support with `at` that no number of answers left in one place.
  Stopping unsettled(int row) {
    Supports.Row support = question.rows().get(row);
    int from = wanted(support).getFirst().intValue();
    var rejection =
        new Supports.Rejection(
            "unsettled",
            structure(from, from + support.thick() - 1),
            question.first() + middle(support, from),
            Optional.empty());
    return new Stopping(rejection, "");
  }

  Supports.Answer answer() {
    try {
      clearance();
      if (!rejections.isEmpty()) {
        return new Supports.Answer.Refused(rejections);
      }
      List<List<Wanted>> rows = rows();
      single = stops.size();
      if (!rejections.isEmpty()) {
        return new Supports.Answer.Refused(rejections);
      }
      return layout(rows);
    } catch (SupportColumns.Uncaptured uncaptured) {
      Position at = uncaptured.at();
      reject("uncaptured", new Box(at, at), station(at), Optional.empty());
      return new Supports.Answer.Refused(rejections);
    }
  }

  private void reject(String reason, Box box, int station, Optional<Name> crossed) {
    reject(reason, box, station, crossed, Optional.empty());
  }

  private void reject(
      String reason, Box box, int station, Optional<Name> crossed, Optional<Position> obstruction) {
    reject(reason, box, station, crossed, obstruction, Optional.empty());
  }

  private void reject(
      String reason,
      Box box,
      int station,
      Optional<Name> crossed,
      Optional<Position> obstruction,
      Optional<StructureWater.Turned> turned) {
    var rejection = new Supports.Rejection(reason, box, question.first() + station, crossed);
    if (!rejections.contains(rejection)) {
      rejections.add(rejection);
      stops.add(new Stopping(rejection, "", Optional.empty(), obstruction, turned));
    }
  }

  /// The station of the line nearest to a column.
  private int station(Position at) {
    return station(question, at);
  }

  /// The station nearest to a column, counted from the first of the structure.
  static int station(Supports.Question question, Position at) {
    int length = question.last() - question.first();
    int nearest = 0;
    long best = Long.MAX_VALUE;
    for (int k = 0; k <= length; k++) {
      for (Position cell : question.walk().stretch(0, question.first() + k)) {
        long x = cell.x() - at.x();
        long z = cell.z() - at.z();
        long distance = x * x + z * z;
        if (distance < best) {
          best = distance;
          nearest = k;
        }
      }
    }
    return nearest;
  }

  /// Looks under every column of the deck and what hangs from it: it has to clear the water and the
  /// roads below, and nothing built may be in its way there that `crosses` does not name.
  private void clearance() {
    var named = new HashMap<Position, List<Supports.Below>>();
    var heights = new HashMap<Position, List<Long>>();
    for (Supports.Below below : question.below()) {
      for (Position at : below.cells()) {
        Position column = SupportJudge.column(at);
        named.computeIfAbsent(column, _ -> new ArrayList<>()).add(below);
        heights.computeIfAbsent(column, _ -> new ArrayList<>()).add(at.y());
      }
    }

    var faults = new HashMap<Fault, List<Position>>();
    var found = new ArrayList<Fault>();
    var lowest = new TreeMap<>(question.lowest());
    for (Map.Entry<Position, Long> entry : lowest.entrySet()) {
      Position column = entry.getKey();
      long low = entry.getValue();
      SupportColumns.Column read;
      try {
        read = columns.below(column.x(), column.z(), low);
        read.bearing().ifPresent(height -> bearings.put(column, height));
      } catch (SupportColumns.Uncaptured rockless) {
        // Firm ground over no rock still ends what is crossed. What needs rock reads again and
        // stops for itself.
        read = firm.under(column.x(), column.z(), low);
      }

      var here = new ArrayList<Map.Entry<Fault, Long>>();
      List<Supports.Below> there = named.getOrDefault(column, List.of());
      for (long y : read.water()) {
        if (y >= low - question.clearOverWater() && y < low) {
          here.add(Map.entry(new Fault("clearance", Optional.empty()), y));
        }
      }
      long high = requireNonNull(question.highest().get(column));
      for (int i = 0; i < there.size(); i++) {
        clears(there.get(i), requireNonNull(heights.get(column)).get(i), low, high)
            .ifPresent(here::add);
      }
      if (there.stream().noneMatch(underground::namesColumn)) {
        List<Long> namedHeights = heights.getOrDefault(column, List.of());
        inTheWay(column, low, read.built()).stream()
            .filter(y -> !namedHeights.contains(y))
            .forEach(y -> here.add(Map.entry(new Fault("unnamed", Optional.empty()), y)));
      }

      for (Map.Entry<Fault, Long> fault : here) {
        if (!faults.containsKey(fault.getKey())) {
          found.add(fault.getKey());
        }
        faults
            .computeIfAbsent(fault.getKey(), _ -> new ArrayList<>())
            .add(new Position(column.x(), fault.getValue(), column.z()));
      }
    }

    found.forEach(fault -> report(fault, requireNonNull(faults.get(fault))));
  }

  /// Rejects the bridge for one fault under its deck. A block of another bridge that nothing names
  /// is none yet.
  private void report(Fault fault, List<Position> cells) {
    if (fault.reason().equals("clearance")) {
      tooLow(fault, cells);
      return;
    }
    boolean unnamed = fault.reason().equals("unnamed");
    if (unnamed) {
      Set<Position> others = underground.otherBridges().apply(cells);
      passedOver.addAll(others);
      cells.removeAll(others);
      if (cells.isEmpty()) {
        return;
      }
    }
    reject(
        fault.reason(),
        SupportJudge.around(cells),
        station(cells.getFirst()),
        fault.crossed(),
        unnamed ? cells.stream().min(SupportJudge.FIRST) : Optional.empty());
  }

  /// The heights under the deck and what hangs from it in one column at which something built is in
  /// its way: each with no natural ground between it and them, and in a column of an abutment every
  /// one. The others are under ground that the deck leaves. A support and its cap look at their own
  /// columns, and the bridge looks at what else it lays lower once that is laid.
  ///
  /// @param low the height of the lowest block of the deck, or of what hangs from it, in the column
  /// @param built the heights of the column that hold something built, the highest first
  private List<Long> inTheWay(Position column, long low, List<Long> built) {
    List<Long> under = built.stream().filter(y -> y < low).toList();
    return underground.abutments().contains(column)
        ? under
        : underground.uncovered(column, low, under);
  }

  /// Rejects the bridge for coming too near what is below it, and tells the place where the fewest
  /// blocks are clear.
  ///
  /// @param cells the blocks of the road or water that are too near
  private void tooLow(Fault fault, List<Position> cells) {
    Position worst = cells.getFirst();
    for (Position at : cells) {
      if (clearOver(at) < clearOver(worst)) {
        worst = at;
      }
    }
    boolean road =
        fault.crossed().isPresent()
            && question.below().stream()
                .anyMatch(below ->
                    below.name().equals(fault.crossed().get())
                        && below.kind() == Supports.Below.Kind.ROADWAY);
    long needed = road ? question.clearOverRoad() : question.clearOverWater();
    var rejection =
        new Supports.Rejection(
            fault.reason(),
            SupportJudge.around(cells),
            question.first() + station(worst),
            fault.crossed());
    rejections.add(rejection);
    var room = Optional.of(new Room(clearOver(worst), needed));
    stops.add(new Stopping(rejection, "", room, Optional.of(worst)));
  }

  /// The clear blocks between a block below and the lowest block of the structure in its column,
  /// less than none for a block at that height or over it.
  private long clearOver(Position below) {
    return requireNonNull(question.lowest().get(SupportJudge.column(below))) - below.y() - 1;
  }

  /// Whether the structure takes a cell of a road or water that `crosses` names, from its lowest
  /// block in the column to its highest, or comes within the clear height over one. One above its
  /// highest block passes over it.
  private Optional<Map.Entry<Fault, Long>> clears(
      Supports.Below below, long height, long low, long high) {
    long clear =
        switch (below.kind()) {
          case ROADWAY -> question.clearOverRoad();
          case WATER -> question.clearOverWater();
          case BUILT, BESIDE, BLOCKS -> -1;
        };
    return clear >= 0 && height >= low - clear && height <= high
        ? Optional.of(Map.entry(new Fault("clearance", Optional.of(below.name())), height))
        : Optional.empty();
  }

  /// Every wanted support with the places it can take.
  private List<List<Wanted>> rows() {
    var rows = new ArrayList<List<Wanted>>();
    for (int i = 0; i < question.rows().size(); i++) {
      Supports.Row row = question.rows().get(i);
      var wanted = new ArrayList<Wanted>();
      rows.add(wanted);
      if (row.thick() > length + 1) {
        reject("long", structure(0, length), 0, Optional.empty());
        continue;
      }
      int previous = -1;
      for (long place : wanted(row)) {
        int from = (int) place;
        if (from == previous) {
          continue;
        }
        boolean together = previous >= 0 && middle(row, from) == middle(row, previous);
        previous = from;
        if (together) {
          reject("spacing", structure(from, from), middle(row, from), Optional.empty());
          continue;
        }
        wanted(i, row, from).ifPresent(wanted::add);
      }
    }
    return rows;
  }

  private int middle(Supports.Row row, int from) {
    return Places.middle(from, row.thick(), length);
  }

  /// The first station of each place the type wants a row's supports at.
  private List<Long> wanted(Supports.Row row) {
    return switch (row.spacing()) {
      case Supports.At at ->
          List.of(Places.block(Ratio.of(at.at()).times(length), length, row.thick()));
      case Supports.Every every -> repeated(row, every);
    };
  }

  /// The first station of each place of a row whose supports repeat.
  private List<Long> repeated(Supports.Row row, Supports.Every every) {
    long spacing = question.span().orElse(every.every());
    if (every.start().isPresent()) {
      return Places.fixed(length, spacing, every.start().getAsLong(), row.thick());
    }
    List<Long> places = Places.even(length, spacing, row.thick());
    // No evenly spaced support stands at an end, whether or not an abutment does.
    return places.subList(1, places.size() - 1);
  }

  /// How many stations a support of a row may stand from where it is wanted.
  private long reach(Supports.Row row) {
    return switch (row.spacing()) {
      case Supports.At at -> at.within();
      case Supports.Every every ->
          Math.max(0, question.span().orElse(every.every()) - every.least());
    };
  }

  /// One wanted support with the places it can take, or empty when the question is refused for it.
  private Optional<Wanted> wanted(int row, Supports.Row support, int from) {
    long reach = Math.min(reach(support), length);
    int first = (int) Math.max(0, from - reach);
    int last = (int) Math.min(length + 1L - support.thick(), from + reach);
    var free = new TreeMap<Integer, SupportJudge.Standing>();
    var faults = new TreeMap<Integer, SupportJudge.Barred>();
    var bars = new HashSet<String>();
    SupportJudge.Verdict here = null;
    for (int place = first; place <= last; place++) {
      SupportJudge.Verdict verdict = judge.judge(support, place);
      if (place == from) {
        here = verdict;
      }
      switch (verdict) {
        case SupportJudge.Standing standing -> free.put(place, standing);
        case SupportJudge.Barred barred -> {
          if (barred.reason().equals("unnamed")) {
            barred.obstruction().ifPresent(taken::add);
          } else if (barred.reason().equals("built")) {
            // Only a bridge beside tells a cell here. It is kept apart, since who built it is not
            // asked: the answer would change once it is built.
            barred.obstruction().ifPresent(beside::add);
          }
          if (barred.leaves()) {
            bars.add(barred.reason());
          } else {
            faults.put(place, barred);
          }
        }
      }
    }

    shareAtEnd(support, from, free, faults);

    // The places run over `from`, so the loop judged it.
    var wanted = new Wanted(row, from, requireNonNull(here), free);
    propose(row, support, from, free.navigableKeySet());
    boolean refused = free.isEmpty() && refuses(support, from, faults);
    markRested(support, free.isEmpty() && !refused, first, last);
    int told = stops.size();
    if (refused) {
      refuse(wanted, support, faults);
    }
    // Water comes before whatever else keeps a support out.
    boolean wet = bars.contains("in_water") || bars.contains("over_water");
    if (free.isEmpty() && wet && !question.inWater()) {
      Stopping water = water(wanted, support, bars.contains("in_water"), first, last);
      if (refused) {
        stops.subList(told, stops.size()).clear();
        stops.add(water);
      } else if (leftOut == null || water.rejection().station() < leftOut.rejection().station()) {
        leftOut = water;
      }
    }
    return refused ? Optional.empty() : Optional.of(wanted);
  }

  /// An end of the line is where it is. Where no place in reach is free, a support there stands at
  /// its own and leaves to a bridge beside the full blocks of that bridge. Where it can't, `faults`
  /// takes what bars it even so, since a block it could have left is not what stops it.
  private void shareAtEnd(
      Supports.Row support,
      int from,
      TreeMap<Integer, SupportJudge.Standing> free,
      TreeMap<Integer, SupportJudge.Barred> faults) {
    if (!free.isEmpty()
        || !(support.spacing() instanceof Supports.At at)
        || !Places.atEnd(Ratio.of(at.at()))) {
      return;
    }
    switch (sharing.judge(support, from)) {
      case SupportJudge.Standing standing -> free.put(from, standing);
      case SupportJudge.Barred barred -> faults.replace(from, barred);
    }
  }

  /// Marks where the ground holds the deck in the place of a support that is left out.
  private void markRested(Supports.Row support, boolean omitted, int first, int last) {
    if (omitted) {
      IntStream.rangeClosed(first, last)
          .filter(place -> rests(place, support))
          .forEach(place -> rested.set(place, place + support.thick()));
    }
  }

  /// Whether a support with no free place is a fault. A fixed one always is. A repeated one is
  /// where something that would fail bars it, unless it is wanted where the deck lies on the ground
  /// and so is not needed, or all that bars it is that the ground takes it where the deck lies.
  private boolean refuses(
      Supports.Row support, int wanted, TreeMap<Integer, SupportJudge.Barred> faults) {
    if (support.spacing() instanceof Supports.At) {
      return true;
    }
    return !faults.isEmpty()
        && !lies(wanted, support)
        && !faults.entrySet().stream()
            .allMatch(
                at -> at.getValue().reason().equals("on_ground") && lies(at.getKey(), support));
  }

  /// Whether the ground holds the deck where a support would stand at a place: the deck lies on it
  /// at every station of the support, or it is under every column of the support's own legs.
  private boolean lies(int from, Supports.Row support) {
    return IntStream.range(from, from + support.thick()).allMatch(question.grounded()::contains)
        || rests(from, support);
  }

  /// Whether natural ground is directly under the deck in every column of a support's legs, however
  /// wide the deck is beside them.
  private boolean rests(int from, Supports.Row support) {
    Supports.Row row = support.at(from);
    return judge.shapes(row, from).stream()
        .allMatch(leg -> question.resting().containsAll(leg.stems()));
  }

  /// Takes a support at a fixed place to move to the nearest station where it is free, which a
  /// refused question tells. A layout that is found puts its own move in the place of this one.
  private void propose(int row, Supports.Row support, int from, NavigableSet<Integer> free) {
    if (support.spacing() instanceof Supports.At && !free.isEmpty()) {
      moves.put(row, nearest(from, free) - from);
    }
  }

  /// A support that water keeps out, so that `in_water` would let it stand, or would have the
  /// bridge stop for what else is wrong there. Its box is that of the support where it is wanted.
  ///
  /// @param leg whether a leg or a footing would stand in water, and not a cap only too low over it
  private Stopping water(Wanted wanted, Supports.Row support, boolean leg, int first, int last) {
    Box box = ((SupportJudge.Barred) wanted.at()).box();
    int station = question.first() + middle(support, wanted.wanted());
    var rejection =
        new Supports.Rejection(leg ? "in_water" : "over_water", box, station, Optional.empty());

    var faults = new TreeMap<Integer, SupportJudge.Barred>();
    for (int place = first; place <= last && leg; place++) {
      switch (wading.judge(support, place)) {
        case SupportJudge.Standing _ -> {
          return new Stopping(rejection, "");
        }
        case SupportJudge.Barred barred -> {
          if (!barred.leaves()) {
            faults.put(place, barred);
          }
        }
      }
    }
    String still =
        faults.isEmpty()
            ? ""
            : requireNonNull(faults.get(nearest(wanted.wanted(), faults.navigableKeySet())))
                .reason();
    return new Stopping(rejection, still);
  }

  /// The station nearest to `from`, the earlier of two as near.
  private static int nearest(int from, NavigableSet<Integer> stations) {
    Integer before = stations.floor(from);
    Integer after = stations.ceiling(from);
    boolean earlier = after == null || before != null && from - before <= after - from;
    return earlier ? before : after;
  }

  /// Refuses a support that can stand nowhere and may not be left out, for the fault nearest to
  /// where it is wanted, or else for what bars it there.
  private void refuse(
      Wanted wanted, Supports.Row support, TreeMap<Integer, SupportJudge.Barred> faults) {
    int from = wanted.wanted();
    SupportJudge.Barred barred =
        faults.isEmpty()
            ? (SupportJudge.Barred) wanted.at()
            : requireNonNull(faults.get(nearest(from, faults.navigableKeySet())));
    // Something unnamed is reported where it is, which may be beside the support's own station.
    int station =
        barred.reason().equals("unnamed") ? station(barred.box().min()) : middle(support, from);
    reject(
        barred.reason(),
        barred.box(),
        station,
        barred.crossed(),
        barred.obstruction(),
        barred.turned());
  }

  private Supports.Answer layout(List<List<Wanted>> rows) {
    OptionalLong max = question.maxSpan();
    Optional<List<List<Integer>>> found = search(rows, max);
    if (found.isEmpty()) {
      refuseLayout(rows);
      return new Supports.Answer.Refused(rejections);
    }

    // Where the layout without max_span differs, max_span is what moved a support.
    List<List<Integer>> loose =
        max.isEmpty() ? found.get() : search(rows, OptionalLong.empty()).orElseThrow();
    var places = new ArrayList<Supports.Place>();
    var held = new ArrayList<int[]>();
    var rock = new TreeMap<>(bearings);
    var ground = new TreeMap<Position, Long>();
    for (int i = 0; i < rows.size(); i++) {
      Supports.Row support = question.rows().get(i);
      int standing = 0;
      for (Wanted wanted : rows.get(i)) {
        if (wanted.leftOut()) {
          places.add(leftOut(wanted, support));
          continue;
        }
        int from = found.get().get(i).get(standing);
        boolean spanned = loose.get(i).get(standing) == wanted.wanted();
        standing++;
        SupportJudge.Standing stands = requireNonNull(wanted.free().get(from));
        if (support.spacing() instanceof Supports.At) {
          moves.put(i, from - wanted.wanted());
        }
        places.add(standing(wanted, support, from, spanned));
        held.add(new int[] {from, from + support.thick() - 1});
        (support.bearing() == Supports.Bearing.ROCK ? rock : ground).putAll(stands.bearings());
      }
    }
    Set<Integer> freed = rested.stream().boxed().collect(Collectors.toSet());
    return new Supports.Answer.Placed(places, longestSpan(held), rock, ground, freed);
  }

  private Supports.Place leftOut(Wanted wanted, Supports.Row support) {
    var barred = (SupportJudge.Barred) wanted.at();
    int station = question.first() + middle(support, wanted.wanted());
    return new Supports.Place(
        wanted.row(),
        station,
        station,
        0,
        List.of(),
        barred.reason(),
        barred.crossed(),
        true,
        List.of());
  }

  private Supports.Place standing(Wanted wanted, Supports.Row support, int from, boolean spanned) {
    SupportJudge.Standing stands = requireNonNull(wanted.free().get(from));
    String reason = "";
    Optional<Name> crossed = Optional.empty();
    if (from != wanted.wanted()) {
      if (wanted.at() instanceof SupportJudge.Barred barred) {
        reason = barred.reason();
        crossed = barred.crossed();
      } else {
        reason = spanned ? "max_span" : "spacing";
      }
    }
    return new Supports.Place(
        wanted.row(),
        question.first() + middle(support, wanted.wanted()),
        question.first() + middle(support, from),
        from - wanted.wanted(),
        stands.footings(),
        reason,
        crossed,
        false,
        stands.trees());
  }

  /// The first stations of the standing supports of each row. The rows are searched apart, and all
  /// of them together only when that breaks the span.
  private Optional<List<List<Integer>>> search(List<List<Wanted>> rows, OptionalLong span) {
    SupportSearch search = search(span);
    List<List<SupportSearch.Slot>> slots = slots(rows);
    if (rows.size() == 1) {
      return search.layout(slots).map(SupportPlacement::lists);
    }

    Optional<List<List<Integer>>> apart = apart(slots);
    if (apart.isEmpty() || holds(apart.get(), span)) {
      return apart;
    }
    return search.layout(slots).map(SupportPlacement::lists);
  }

  /// The best layout of the rows with no span. Where the whole question is mirrored and has a
  /// mirrored layout, each row is searched with the one that mirrors it, and otherwise by itself.
  private Optional<List<List<Integer>>> apart(List<List<SupportSearch.Slot>> slots) {
    SupportSearch search = search(OptionalLong.empty());
    Optional<int[]> partners = search.partners(slots);
    if (partners.isPresent()) {
      var each = new ArrayList<List<Integer>>(Collections.nCopies(slots.size(), List.of()));
      boolean all = true;
      for (int row = 0; row < slots.size() && all; row++) {
        int other = partners.get()[row];
        if (other >= row) {
          var group = other == row ? List.of(row) : List.of(row, other);
          var found = search.mirrored(group.stream().map(slots::get).toList());
          all = found.isPresent();
          for (int i = 0; all && i < group.size(); i++) {
            each.set(group.get(i), lists(found.orElseThrow()).get(i));
          }
        }
      }
      if (all) {
        return Optional.of(each);
      }
    }

    var each = new ArrayList<List<Integer>>();
    for (List<SupportSearch.Slot> row : slots) {
      var found = search.plain(List.of(row));
      if (found.isEmpty()) {
        return Optional.empty();
      }
      each.add(lists(found.get()).getFirst());
    }
    return Optional.of(each);
  }

  /// Whether no span of a layout is longer than the most there may be.
  private boolean holds(List<List<Integer>> layout, OptionalLong span) {
    return span.isEmpty() || longestSpan(held(layout)) <= span.getAsLong();
  }

  /// The first and last station of each support of a layout.
  private List<int[]> held(List<List<Integer>> layout) {
    var held = new ArrayList<int[]>();
    for (int i = 0; i < layout.size(); i++) {
      int thick = question.rows().get(i).thick();
      layout.get(i).forEach(from -> held.add(new int[] {from, from + thick - 1}));
    }
    return held;
  }

  /// Some layout with no span longer than `span`, or empty when there is none. It is one run of the
  /// search, for a refusal, which only has to know whether there is one.
  private Optional<List<List<Integer>>> any(List<List<Wanted>> rows, long span) {
    List<List<SupportSearch.Slot>> slots = slots(rows);
    SupportSearch search = search(OptionalLong.of(span));
    return search.any(slots).map(SupportPlacement::lists);
  }

  /// The search among the places. An end without an abutment has no length to it.
  private SupportSearch search(OptionalLong span) {
    return new SupportSearch(
        length,
        Math.min(question.startAbutment(), length + 1),
        Math.min(question.endAbutment(), length + 1),
        span,
        lies());
  }

  /// The stations at which the ground holds the deck, from the structure's first.
  private BitSet lies() {
    var lies = (BitSet) rested.clone();
    question.grounded().forEach(lies::set);
    return lies;
  }

  private static List<List<Integer>> lists(List<int[]> rows) {
    return rows.stream().map(row -> java.util.Arrays.stream(row).boxed().toList()).toList();
  }

  private List<List<SupportSearch.Slot>> slots(List<List<Wanted>> rows) {
    var slots = new ArrayList<List<SupportSearch.Slot>>();
    for (int i = 0; i < rows.size(); i++) {
      Supports.Row support = question.rows().get(i);
      long least = support.spacing() instanceof Supports.Every every ? every.least() : 0;
      int kind = kind(i);
      slots.add(
          rows.get(i).stream()
              .filter(wanted -> !wanted.leftOut())
              .map(wanted ->
                  new SupportSearch.Slot(
                      wanted.wanted(),
                      support.thick(),
                      least,
                      List.copyOf(wanted.free().keySet()),
                      kind))
              .toList());
    }
    return slots;
  }

  /// The same number for two rows that are built alike: the same legs at every station, footings,
  /// thickness and cap. It does not depend on the order of the rows.
  private int kind(int row) {
    if (designs == null) {
      designs = question.rows().stream().map(this::design).toList();
    }
    String mine = designs.get(row);
    return (int) designs.stream().distinct().filter(other -> other.compareTo(mine) < 0).count();
  }

  private String design(Supports.Row row) {
    String cap = row.cap().map(one -> one.columns() + " " + one.deep()).orElse("");
    List<List<Supports.Across>> moved =
        IntStream.rangeClosed(0, length + 1 - row.thick())
            .mapToObj(from -> row.at(from).legs())
            .toList();
    String legs =
        moved.stream().allMatch(row.legs()::equals) ? row.legs().toString() : moved.toString();
    return String.join(
        " ",
        legs,
        String.valueOf(row.footingOut()),
        String.valueOf(row.footingDeep()),
        String.valueOf(row.thick()),
        cap,
        row.holds().toString() + (row.heads().isEmpty() ? "" : row.heads()));
  }

  /// The most stations between two neighbors among the abutments and the supports. What lies past
  /// the last of these at an end without an abutment is between no two.
  private long longestSpan(List<int[]> supports) {
    long longest = 0;
    for (long[] gap : gaps(supports)) {
      longest = Math.max(longest, gap[1] - gap[0] + 1);
    }
    return longest;
  }

  /// The first and last station of each stretch that no abutment or support holds, nor the ground
  /// under the deck.
  private List<long[]> gaps(List<int[]> supports) {
    BitSet held = lies();
    for (int[] support : supports) {
      held.set(support[0], support[1] + 1);
    }
    if (question.startAbutment() > 0) {
      held.set(0, Math.min(question.startAbutment(), length + 1));
    }
    if (question.endAbutment() > 0) {
      held.set(Math.max(0, length + 1 - question.endAbutment()), length + 1);
    }
    return Places.unheld(held);
  }

  /// Says why there is no layout: the span that no layout does better than, or `least`.
  private void refuseLayout(List<List<Wanted>> rows) {
    Optional<List<List<Integer>>> loose = search(rows, OptionalLong.empty());
    if (loose.isEmpty()) {
      Wanted first =
          rows.stream()
              .flatMap(List::stream)
              .filter(wanted -> !wanted.leftOut())
              .findFirst()
              .orElseThrow();
      int station = middle(question.rows().get(first.row()), first.wanted());
      reject("spacing", structure(0, length), station, Optional.empty(), takenNear(station));
      return;
    }

    // A stretch that no support can reach is in every layout. Where no one stretch is at fault, and
    // the supports only cannot close them all at once, the widest gap of the layout with the
    // shortest longest span stands for them.
    long[] gap = outOfReach(rows).orElseGet(() -> widestOfShortest(rows, loose.get()));
    widest = OptionalLong.of(gap[1] - gap[0] + 1);
    int station = (int) gap[0];
    reject(
        "max_span",
        structure(station, (int) gap[1]),
        station,
        Optional.empty(),
        takenNear(station));
  }

  /// The built block nearest along the line to a station among those that took a place from a
  /// support, which a stop for the whole layout names.
  private Optional<Position> takenNear(int station) {
    return Stream.concat(taken.stream(), beside.stream())
        .min(Comparator.comparingInt(at -> Math.abs(station(at) - station)));
  }

  /// The first stretch longer than max_span that no support can stand or reach into, from any of
  /// its places.
  private Optional<long[]> outOfReach(List<List<Wanted>> rows) {
    var reached = new ArrayList<List<Integer>>();
    for (List<Wanted> row : rows) {
      reached.add(row.stream().flatMap(wanted -> wanted.free().keySet().stream()).toList());
    }
    long max = question.maxSpan().orElseThrow();
    return gaps(held(reached)).stream().filter(gap -> gap[1] - gap[0] + 1 > max).findFirst();
  }

  private long[] widestOfShortest(List<List<Wanted>> rows, List<List<Integer>> loose) {
    long low = question.maxSpan().orElseThrow() + 1;
    long high = longestSpan(held(loose));
    List<List<Integer>> best = loose;
    while (low < high) {
      long middle = low + (high - low) / 2;
      Optional<List<List<Integer>>> found = any(rows, middle);
      if (found.isPresent()) {
        best = found.get();
        high = longestSpan(held(best));
      } else {
        low = middle + 1;
      }
    }
    return gaps(held(best)).stream()
        .max(Comparator.comparingLong(gap -> gap[1] - gap[0]))
        .orElseThrow();
  }

  /// The box under the structure along some stations: across every leg, from the lowest bearing
  /// there to the structure.
  private Box structure(int from, int to) {
    long left = 0;
    long right = 0;
    for (Supports.Row row : question.rows()) {
      for (int k = from; k <= to; k++) {
        for (Supports.Across leg : row.at(k).legs()) {
          left = Math.min(left, leg.from());
          right = Math.max(right, leg.to());
        }
      }
    }
    var cells = new ArrayList<Position>();
    long top = question.lowest().values().stream().mapToLong(Long::longValue).max().orElseThrow();
    for (long across = left; across <= right; across++) {
      for (int k = from; k <= to; k++) {
        for (Position at : question.walk().stretch(across, question.first() + k)) {
          Position column = SupportJudge.column(at);
          long high = question.lowest().getOrDefault(column, top) - 1;
          cells.add(new Position(at.x(), high, at.z()));
          Long bearing = bearings.get(column);
          if (bearing != null) {
            cells.add(new Position(at.x(), Math.min(high, bearing + 1), at.z()));
          }
        }
      }
    }
    return SupportJudge.around(cells);
  }
}
