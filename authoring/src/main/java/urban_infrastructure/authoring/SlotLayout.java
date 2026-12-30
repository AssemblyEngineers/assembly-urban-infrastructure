package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.SolvedSlotPoint;

/// The rows of places along a structure that something else can stand at.
final class SlotLayout {
  private final Frame frame;
  private final List<GuideRun> guides;
  private final List<Leg> legs;
  private final String prefix;
  private final List<Slot> slots = new ArrayList<>();
  private final List<List<SolvedSlotPoint>> points = new ArrayList<>();

  /// The guide or support that a slot follows, at one line station: its height and its column's
  /// offset there.
  ///
  /// @param turn where the columns of a leg lie that no sweep can set, or null
  private record Spot(int station, long height, long column, LegShapes.@Nullable Turn turn) {}

  /// Where one station of a slot is placed from: the column, the cell of it that is named, and how
  /// far the place is from them.
  ///
  /// @param turn that of the [Spot] it is the place of, whose columns it counts from instead of the
  ///   walk's
  private record Placed(
      int station, long column, long cell, long across, long up, LegShapes.@Nullable Turn turn) {}

  /// How many offsets to each side of a place a cell to lay a slot from is looked for.
  private static final long BESIDE = 6;

  SlotLayout(Frame frame, List<GuideRun> guides, List<Leg> legs) {
    this.frame = frame;
    this.guides = guides;
    this.legs = legs;
    this.prefix = BraceLayout.prefix(frame.spec) + "_slot";
  }

  List<Slot> slots() {
    return slots;
  }

  /// The places of each slot, in the order of [#slots].
  List<List<SolvedSlotPoint>> points() {
    return points;
  }

  void lay() {
    for (int i = 0; i < frame.spec.slots().size(); i++) {
      TypeSpec.Row row = frame.spec.slots().get(i);
      TypeSpec.Aside side = frame.spec.sideOf(row.follows());
      for (int sign : Frame.signs(side)) {
        lay(i, row, Frame.sided(row.name(), side, sign), sign);
      }
    }
  }

  private void lay(int index, TypeSpec.Row row, String name, int sign) {
    Optional<TypeSpec.Guide> guide = frame.spec.guide(row.follows());
    long move = sign < 0 ? -row.across() : row.across();
    List<Spot> spots = guide.isPresent() ? along(guide.get(), sign) : upon(row.follows(), sign);
    if (row.spaced()) {
      spots = atPlaces(row, spots);
    }
    if (spots.isEmpty()) {
      return;
    }

    // A slot that is laid out over the structure names the cells of its places and no others.
    if (guide.isPresent() && row.across() == 0 && !row.spaced()) {
      String own = Frame.sided(guide.get().name(), guide.get().side(), sign);
      boolean built =
          guide.get().part().isPresent()
              && spots.stream()
                  .allMatch(spot ->
                      frame.columns.named(spot.column(), spot.station(), own, spot.height()));
      if (built) {
        var placed =
            spots.stream()
                .map(spot ->
                    new Placed(spot.station(), spot.column(), spot.height(), 0, row.up(), null))
                .toList();
        add(row, name, own, placed.getFirst(), placed);
        return;
      }
    }

    addFromColumns(index, row.spaced() ? row.atEach() : row, name, move, spots);
  }

  /// Those of the stations that a section with the same spacing would be drawn at.
  private List<Spot> atPlaces(TypeSpec.Row row, List<Spot> spots) {
    var places =
        new HashSet<>(Places.spaced(frame.length, row.every(), row.fixed(), row.start(), 1));
    return spots.stream()
        .filter(spot -> places.contains((long) spot.station() - frame.first))
        .toList();
  }

  /// Adds a slot whose places are each named from a column of the sweep.
  private void addFromColumns(
      int index, TypeSpec.Row row, String name, long move, List<Spot> spots) {
    // A leg that stands turned takes its cells out of the sweep, its own and those of what it cuts.
    if (legs.stream().anyMatch(leg -> leg.turn() != null)) {
      addBesideTurned(index, row, name, move, spots);
      return;
    }
    List<Placed> named = place(row, move, spots);
    if (named.isEmpty()) {
      return;
    }
    Placed one = named.getFirst();
    if (named.stream().anyMatch(p -> p.across() != one.across() || p.up() != one.up())) {
      throw frame.stop(
          "slots",
          index,
          "follows",
          "its places are not at one distance from the cells they can be placed from, which one"
              + " slot cannot say");
    }
    add(row, name, mark(named, one), one, named);
  }

  /// Adds a slot of a structure with turned legs. Those are in no sweep, and take cells of what
  /// they cut out of it too, so every place is listed where it lies, and no place over a turned leg
  /// is left out for want of a column. The Engine's slot holds one distance from the cells it is
  /// laid from, so it gives only those of the places that a cell of their station is that far from.
  private void addBesideTurned(
      int index, TypeSpec.Row row, String name, long move, List<Spot> spots) {
    List<Spot> straight = spots.stream().filter(spot -> spot.turn() == null).toList();
    List<Placed> named = straight.isEmpty() ? List.of() : place(row, move, straight);
    Set<Integer> done = named.stream().map(Placed::station).collect(Collectors.toSet());
    var placed = new ArrayList<>(named);
    for (Spot spot : spots) {
      if (spot.turn() != null || !done.contains(spot.station()) && turnedAt(spot.station())) {
        long column = spot.column() + move;
        placed.add(new Placed(spot.station(), column, spot.height(), 0, row.up(), spot.turn()));
      }
    }
    if (placed.isEmpty()) {
      return;
    }
    placed.sort(Comparator.comparingInt(Placed::station));

    Placed one =
        named.stream()
            .filter(place -> place.station() % row.every() == 0)
            .findFirst()
            .orElseGet(() -> from(index, row, placed));
    add(row, name, mark(given(row, one, named, placed), one), one, placed);
  }

  /// Whether a turned leg or its footing stands at a line station, where a leg along the line would
  /// have given the sweep a column.
  private boolean turnedAt(int station) {
    int at = station - frame.first;
    return legs.stream()
        .filter(leg -> leg.turn() != null)
        .anyMatch(leg -> {
          TypeSpec.Support support = frame.spec.supports().get(leg.place().entry());
          long footing = support.footing().isPresent() ? support.footingOut() : 0;
          long out =
              support.heads().stream().mapToLong(TypeSpec.Head::along).reduce(footing, Math::max);
          return at >= leg.place().from() - out && at <= leg.place().to() + out;
        });
  }

  /// The places that the Engine's slot can give where it is laid as `one` is.
  private List<Placed> given(
      TypeSpec.Row row, Placed one, List<Placed> named, List<Placed> placed) {
    var given =
        new ArrayList<>(
            named.stream()
                .filter(place -> place.across() == one.across() && place.up() == one.up())
                .filter(place -> place.station() != one.station())
                .toList());
    given.add(one);
    Set<Integer> laid = given.stream().map(Placed::station).collect(Collectors.toSet());
    for (Placed place : placed) {
      if (place.station() % row.every() == 0 && !laid.contains(place.station())) {
        fromItsStation(place, Optional.of(one)).ifPresent(given::add);
      }
    }
    return given;
  }

  /// Marks the cells that the Engine lays a slot from: those of each place that is as far from its
  /// column as `one` is.
  ///
  /// @return the name that the slot follows
  private String mark(List<Placed> named, Placed one) {
    String follows = prefix + "_" + slots.size();
    for (Placed p : named) {
      if (p.across() == one.across() && p.up() == one.up() && !frame.joined.theirs(at(p))) {
        int cell = Math.toIntExact(p.cell());
        frame.columns.anchor(p.column(), p.station(), cell, cell, follows);
      }
    }
    return follows;
  }

  /// A place to lay a slot from where none that the spacing divides is named from a column: the
  /// first of those that a cell of its own station can give the Engine. Where the spacing divides
  /// the station of no place, the slot has none, and any place will do.
  private Placed from(int index, TypeSpec.Row row, List<Placed> places) {
    List<Placed> divided =
        places.stream().filter(place -> place.station() % row.every() == 0).toList();
    for (Placed place : divided.isEmpty() ? places : divided) {
      Optional<Placed> from = fromItsStation(place, Optional.empty());
      if (from.isPresent()) {
        return from.get();
      }
    }
    throw frame.stop(
        "slots", index, "follows", "no column can be laid for the Engine to place the slot from");
  }

  /// A place named from a cell of its own station, so that the Engine's slot lies on it: a cell of
  /// a built column, or else one of a turned leg, which the sweep then sets in the leg's stead.
  ///
  /// @param like a place that the cell has to be as far across and up from as its own, or empty
  private Optional<Placed> fromItsStation(Placed place, Optional<Placed> like) {
    int station = place.station();
    long wanted = like.map(one -> place.cell() + place.up() - one.up()).orElse(place.cell());
    List<Long> built =
        frame.columns.offsets().stream()
            .filter(column -> frame.columns.highest(column, station).isPresent())
            .sorted(Comparator.comparingLong(column -> Math.abs(column - place.column())))
            .toList();
    for (long column : built) {
      OptionalLong across = acrossFrom(column, place);
      if (across.isPresent() && suits(across.getAsLong(), like)) {
        long height =
            like.isPresent() ? wanted : frame.columns.highest(column, station).orElseThrow().top();
        if (frame.columns.holds(column, station, height)) {
          return Optional.of(laidFrom(place, column, height, across.getAsLong()));
        }
      }
    }
    // A cell as far across as the one asked for is about that far from the place.
    long about = place.column() - like.map(Placed::across).orElse(0L);
    List<Long> heights = like.isPresent() ? List.of(wanted) : borrowable(place);
    for (long aside = 0; aside <= BESIDE; aside++) {
      for (long column : new long[] {about - aside, about + aside}) {
        if (!laid(column)) {
          continue;
        }
        OptionalLong across = acrossFrom(column, place);
        if (across.isEmpty() || !suits(across.getAsLong(), like)) {
          continue;
        }
        for (long height : heights) {
          if (borrow(column, station, Math.toIntExact(height))) {
            return Optional.of(laidFrom(place, column, height, across.getAsLong()));
          }
        }
      }
    }
    return Optional.empty();
  }

  /// Whether the line of an offset can be laid, past its bends and inside the site.
  private boolean laid(long column) {
    try {
      frame.walk.stretch(column, frame.first);
      return true;
    } catch (Refusal unlaid) {
      return false;
    }
  }

  /// The heights to look for a cell of a turned leg at where any will do: that of the place, and
  /// the top of each such leg at its station, as a guide's place may be over every leg.
  private List<Long> borrowable(Placed place) {
    Stream<Long> tops =
        legs.stream()
            .filter(leg -> leg.turn() != null && leg.runsAt(place.station() - frame.first))
            .map(Leg::top);
    return Stream.concat(Stream.of(place.cell()), tops).distinct().toList();
  }

  private static boolean suits(long across, Optional<Placed> like) {
    return like.isEmpty() || like.get().across() == across;
  }

  private static Placed laidFrom(Placed place, long column, long height, long across) {
    long up = place.cell() + place.up() - height;
    return new Placed(place.station(), column, height, across, up, place.turn());
  }

  /// How far across from the cell of a column the Engine has to go to reach a place from that cell,
  /// or empty where the place is not straight across from it.
  private OptionalLong acrossFrom(long column, Placed place) {
    Position at = at(place);
    Position cell = frame.walk.beside(column, 0, place.station());
    Position ahead = Walk.step(frame.walk.facing(place.station()));
    long east = at.x() - cell.x();
    long south = at.z() - cell.z();
    return east * ahead.x() + south * ahead.z() == 0
        ? OptionalLong.of(south * ahead.x() - east * ahead.z())
        : OptionalLong.empty();
  }

  /// Where a place lies along x and z.
  private Position at(Placed place) {
    return place.turn() == null
        ? frame.walk.beside(place.column(), place.across(), place.station())
        : place.turn().column(place.column() + place.across(), place.station() - frame.first);
  }

  /// Takes a cell of the walk into the sweep, where only blocks set one by one of one part are in
  /// it, as those of turned legs are.
  private boolean borrow(long column, int station, int height) {
    List<Position> blocks = frame.blocks(column, station, height);
    Spare.Held held = frame.loose.get(blocks.getFirst());
    boolean same =
        held != null
            && blocks.stream()
                .allMatch(block -> alike(held, block) && !frame.reserved.contains(block));
    if (same) {
      Spare.Held one = requireNonNull(held);
      frame.columns.claim(column, station, height, height, one.part(), one.rank(), null);
    }
    return same;
  }

  /// Whether a block is set by itself as one of a part and rank.
  private boolean alike(Spare.Held held, Position block) {
    Spare.Held other = frame.loose.get(block);
    return other != null && other.rank() == held.rank() && other.part().equals(held.part());
  }

  /// The stations of a guide's side. One that is not built has a place only where it lies on a cell
  /// of the structure's own, which a single block set by itself leaves it.
  private List<Spot> along(TypeSpec.Guide guide, int sign) {
    var spots = new ArrayList<Spot>();
    for (GuideRun run : guides) {
      if (run.spec() != guide || run.sign() != sign) {
        continue;
      }
      for (int s = run.from(); s <= run.to(); s++) {
        if (guide.part().isPresent()
            || frame.columns.holds(run.across(s), s, run.height(s))
            || frame.columns.lent(run.across(s), s, run.height(s))) {
          spots.add(new Spot(s, run.height(s), run.across(s), null));
        }
      }
    }
    return spots;
  }

  /// The stations of the legs of a support's side.
  private List<Spot> upon(Name name, int sign) {
    int entry = frame.spec.supports().indexOf(frame.spec.support(name).orElseThrow());
    var spots = new ArrayList<Spot>();
    for (Leg leg : legs) {
      if (leg.place().entry() == entry && leg.sign() == sign) {
        for (int k = leg.place().from(); k <= leg.place().to(); k++) {
          spots.add(new Spot(frame.first + k, leg.top(), leg.column(), leg.turn()));
        }
      }
    }
    return spots;
  }

  /// Whether nothing of a column is left at a station because it went to a structure that this one
  /// meets.
  private boolean gone(long column, int station) {
    return frame.columns.at(column, station).isEmpty()
        && frame.walk.stretch(column, station).stream().anyMatch(frame.joined::theirs);
  }

  /// Whether the front of a mouth stands in a station. The sweep gives the stretches it stands in
  /// up to single blocks, so a slot has no column there that is as far from what it follows as at
  /// the others.
  private boolean fronted(int station) {
    return !frame.fronted.isEmpty()
        && frame.columns.offsets().stream()
            .flatMap(column -> frame.walk.stretch(column, station).stream())
            .anyMatch(at -> frame.fronted.contains(new Position(at.x(), 0, at.z())));
  }

  /// One Engine slot has one distance from the section it follows. So the columns it is placed from
  /// are as far across from what it follows at all its stations where some are built so, and the
  /// cell of each that is named is the same distance from the guide in height.
  ///
  /// @param move how far right of what it follows its places are
  private List<Placed> place(TypeSpec.Row row, long move, List<Spot> all) {
    // A place in a column that went to a structure that this one meets is not asked for, since it
    // would be placed from another column than every other.
    List<Spot> spots =
        all.stream()
            .filter(spot -> !gone(spot.column() + move, spot.station()))
            .filter(spot -> !fronted(spot.station()))
            .toList();
    if (spots.isEmpty()) {
      return List.of();
    }
    List<Integer> stations = spots.stream().map(Spot::station).toList();
    List<Long> targets = spots.stream().map(spot -> spot.column() + move).toList();
    Optional<List<Long>> whole = frame.columns.placingEach(targets, stations);
    var columns = new ArrayList<Long>();
    var placing = new ArrayList<Spot>();
    for (int i = 0; i < spots.size(); i++) {
      int at = i;
      Spot spot = spots.get(i);
      whole
          .map(each -> each.get(at))
          .or(() -> frame.columns.placing(targets.get(at), List.of(spot.station())))
          .ifPresent(column -> {
            columns.add(column);
            placing.add(spot);
          });
    }
    OptionalLong common = common(columns, placing);

    var placed = new ArrayList<Placed>();
    for (int i = 0; i < placing.size(); i++) {
      Spot spot = placing.get(i);
      long from = columns.get(i);
      long cell =
          common.isPresent()
              ? spot.height() + common.getAsLong()
              : frame.columns.highest(from, spot.station()).orElseThrow().top();
      long up = spot.height() + row.up() - cell;
      long across = spot.column() + move - from;
      placed.add(new Placed(spot.station(), from, cell, across, up, spot.turn()));
    }
    return placed;
  }

  /// The height from the guide that every station's column has a cell at, the nearest one first, or
  /// empty when there is none.
  private OptionalLong common(List<Long> columns, List<Spot> spots) {
    if (spots.isEmpty()) {
      return OptionalLong.empty();
    }
    Spot first = spots.getFirst();
    return frame.columns.at(columns.getFirst(), first.station()).stream()
        .flatMapToLong(span -> java.util.stream.LongStream.rangeClosed(span.bottom(), span.top()))
        .map(height -> height - first.height())
        .boxed()
        .sorted(Comparator.<Long>comparingLong(Math::abs).thenComparing(Comparator.naturalOrder()))
        .filter(from ->
            java.util.stream.IntStream.range(0, spots.size())
                .allMatch(i ->
                    frame.columns.holds(
                        columns.get(i), spots.get(i).station(), spots.get(i).height() + from)))
        .map(OptionalLong::of)
        .findFirst()
        .orElse(OptionalLong.empty());
  }

  private void add(TypeSpec.Row row, String name, String follows, Placed one, List<Placed> placed) {
    slots.add(
        new Slot(
            new Name(name), one.across(), one.up(), row.every(), Optional.of(new Name(follows))));
    var places = new ArrayList<SolvedSlotPoint>();
    for (Placed p : placed) {
      // A place in a column of a structure that this one meets is that one's.
      if (p.station() % row.every() == 0 && !frame.joined.theirs(at(p))) {
        Position at = at(p);
        places.add(
            new SolvedSlotPoint(
                p.station(),
                new Position(at.x(), frame.world(p.cell() + p.up()), at.z()),
                frame.walk.station(p.station()).facing()));
      }
    }
    points.add(places);
  }
}
