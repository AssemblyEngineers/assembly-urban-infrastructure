package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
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

  /// The guide or support that a slot follows, at one line station.
  private record Spot(int station, long height) {}

  /// Where one station of a slot is placed from: the column, the cell of it that is named, and how
  /// far the place is from them.
  private record Placed(int station, long column, long cell, long across, long up) {}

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
    OptionalLong column = column(row.follows(), sign);
    if (column.isEmpty()) {
      return;
    }
    long target = column.getAsLong() + (sign < 0 ? -row.across() : row.across());
    List<Spot> spots = guide.isPresent() ? along(guide.get(), sign) : upon(row.follows(), sign);
    if (spots.isEmpty()) {
      return;
    }

    if (guide.isPresent() && row.across() == 0) {
      String own = Frame.sided(guide.get().name(), guide.get().side(), sign);
      boolean built =
          guide.get().part().isPresent()
              && spots.stream()
                  .allMatch(
                      spot -> frame.columns.named(target, spot.station(), own, spot.height()));
      if (built) {
        var placed =
            spots.stream()
                .map(spot -> new Placed(spot.station(), target, spot.height(), 0, row.up()))
                .toList();
        add(row, name, own, placed);
        return;
      }
    }

    var placed = new ArrayList<Placed>();
    for (Spot spot : spots) {
      place(row, target, spot).ifPresent(placed::add);
    }
    if (placed.isEmpty()) {
      return;
    }
    Placed one = placed.getFirst();
    if (placed.stream().anyMatch(p -> p.across() != one.across() || p.up() != one.up())) {
      throw frame.stop(
          "slots",
          index,
          "follows",
          "its places are not at one distance from the cells they can be placed from, which one"
              + " slot cannot say");
    }
    String follows = prefix + "_" + slots.size();
    for (Placed p : placed) {
      int cell = Math.toIntExact(p.cell());
      frame.columns.anchor(p.column(), p.station(), cell, cell, follows);
    }
    add(row, name, follows, placed);
  }

  /// The offset of what a slot follows, or empty for a support with no leg on that side.
  private OptionalLong column(Name name, int sign) {
    Optional<TypeSpec.Guide> guide = frame.spec.guide(name);
    if (guide.isPresent()) {
      return OptionalLong.of(frame.outward(sign, guide.get().across()));
    }
    TypeSpec.Support support = frame.spec.support(name).orElseThrow();
    return OptionalLong.of(frame.outward(sign, support.across()));
  }

  /// The stations of a guide's side. One that is not built has a place only where it lies on a cell
  /// of the structure's own.
  private List<Spot> along(TypeSpec.Guide guide, int sign) {
    long column = frame.outward(sign, guide.across());
    var spots = new ArrayList<Spot>();
    for (GuideRun run : guides) {
      if (run.spec() != guide || run.sign() != sign) {
        continue;
      }
      for (int s = run.from(); s <= run.to(); s++) {
        if (guide.part().isPresent() || frame.columns.holds(column, s, run.height(s))) {
          spots.add(new Spot(s, run.height(s)));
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
          spots.add(new Spot(frame.first + k, leg.top()));
        }
      }
    }
    return spots;
  }

  private Optional<Placed> place(TypeSpec.Row row, long target, Spot spot) {
    int station = spot.station();
    Optional<Long> column = frame.columns.placing(target, station);
    return column.map(from -> {
      long cell =
          frame.columns.holds(from, station, spot.height())
              ? spot.height()
              : frame.columns.highest(from, station).orElseThrow().top();
      return new Placed(station, from, cell, target - from, spot.height() + row.up() - cell);
    });
  }

  private void add(TypeSpec.Row row, String name, String follows, List<Placed> placed) {
    Placed one = placed.getFirst();
    slots.add(
        new Slot(
            new Name(name), one.across(), one.up(), row.every(), Optional.of(new Name(follows))));
    var places = new ArrayList<SolvedSlotPoint>();
    for (Placed p : placed) {
      if (p.station() % row.every() == 0) {
        Position at = frame.walk.beside(p.column(), p.across(), p.station());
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
