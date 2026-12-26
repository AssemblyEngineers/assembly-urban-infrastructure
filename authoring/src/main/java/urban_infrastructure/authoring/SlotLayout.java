package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.stream.Stream;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.Position;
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
  private record Spot(int station, long height, long column, LegShapes.Turn turn) {}

  /// Where one station of a slot is placed from: the column, the cell of it that is named, and how
  /// far the place is from them.
  ///
  /// @param turn that of the [Spot] it is the place of, whose columns it counts from instead of the
  ///   walk's
  private record Placed(
      int station, long column, long cell, long across, long up, LegShapes.Turn turn) {}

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
    if (spots.isEmpty()) {
      return;
    }

    if (guide.isPresent() && row.across() == 0) {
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

    addFromColumns(index, row, name, move, spots);
  }

  /// Adds a slot whose places are each named from a column of the sweep, or are on turned legs.
  private void addFromColumns(
      int index, TypeSpec.Row row, String name, long move, List<Spot> spots) {
    // The columns of a turned leg are in no sweep, so what its places are counted from says nothing
    // of where they are. Where the slot has other places to be named from, these need no column.
    List<Spot> straight = spots.stream().filter(spot -> spot.turn() == null).toList();
    List<Placed> named = place(row, move, straight.isEmpty() ? spots : straight);
    if (named.isEmpty()) {
      return;
    }
    Placed one = named.getFirst();
    if (!straight.isEmpty()
        && named.stream().anyMatch(p -> p.across() != one.across() || p.up() != one.up())) {
      throw frame.stop(
          "slots",
          index,
          "follows",
          "its places are not at one distance from the cells they can be placed from, which one"
              + " slot cannot say");
    }
    String follows = prefix + "_" + slots.size();
    for (Placed p : named) {
      if (p.across() == one.across() && p.up() == one.up()) {
        int cell = Math.toIntExact(p.cell());
        frame.columns.anchor(p.column(), p.station(), cell, cell, follows);
      }
    }
    add(row, name, follows, one, straight.isEmpty() ? named : withTurned(row, move, named, spots));
  }

  /// The places of a slot in the order of their stations: those named from a column, and those on
  /// turned legs.
  private static List<Placed> withTurned(
      TypeSpec.Row row, long move, List<Placed> named, List<Spot> spots) {
    Stream<Placed> turned =
        spots.stream()
            .filter(spot -> spot.turn() != null)
            .map(spot ->
                new Placed(
                    spot.station(), spot.column() + move, spot.height(), 0, row.up(), spot.turn()));
    return Stream.concat(named.stream(), turned)
        .sorted(Comparator.comparingInt(Placed::station))
        .toList();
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

  /// One Engine slot has one distance from the section it follows. So the columns it is placed from
  /// are as far across from what it follows at all its stations where some are built so, and the
  /// cell of each that is named is the same distance from the guide in height.
  ///
  /// @param move how far right of what it follows its places are
  private List<Placed> place(TypeSpec.Row row, long move, List<Spot> spots) {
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
      if (p.station() % row.every() == 0) {
        Position at =
            p.turn() == null
                ? frame.walk.beside(p.column(), p.across(), p.station())
                : p.turn().column(p.column() + p.across(), p.station() - frame.first);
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
