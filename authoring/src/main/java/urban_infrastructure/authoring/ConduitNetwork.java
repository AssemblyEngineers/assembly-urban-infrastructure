package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// The rule of `docs/types.md` under "Where conduits meet", over the shapes of the conduits of a
/// site. It reads nothing but the shapes, and they are ordered by name before anything else, so
/// every conduit that asks it about the same shapes gets the same answer.
final class ConduitNetwork {
  /// Why two conduits cannot both be built.
  enum Fault {
    /// Their clear spaces touch at floors more than a block apart, with no layer between them.
    CROSSING,
    /// The shaft of the first runs into or along the second, above it.
    SHAFT,
    /// The first is a drain that meets the second from below.
    DRAIN
  }

  /// @param at the block where it shows
  /// @param floor the floor of the first there
  /// @param otherFloor the floor of the second there
  record Clash(Fault fault, Name one, Name other, Position at, long floor, long otherFloor) {}

  /// Two clear blocks, one of each conduit of a pair, that touch or that an end joins.
  private record Touch(Position one, Position other) {}

  /// The blocks that an end opens to reach another conduit.
  private record Opening(Touch touch, List<Position> between) {}

  private static final class Laid {
    final ConduitShape shape;
    final Map<Position, Long> floors;

    /// Its shafts, each in the place that [#stand] takes for it.
    List<ConduitShape.Shaft> shafts;

    Laid(ConduitShape shape) {
      this.shape = shape;
      this.floors = ConduitShape.floors(shape.clear());
      this.shafts = shape.shafts();
    }

    boolean clear(Position at) {
      return shape.clear().contains(at);
    }

    boolean lined(Position at) {
      return shape.lining().containsKey(at);
    }

    /// The floor under a block of the clear space. [ConduitShape#floors] gives one to each.
    long floor(Position clear) {
      return requireNonNull(floors.get(clear));
    }
  }

  private final List<Laid> conduits;

  /// The blocks that junctions open, each with the first name of a pair that opens it.
  private final NavigableMap<Position, Name> opened = new TreeMap<>(ConduitShape.ORDER);

  /// The lining around opened blocks that is no conduit's own, with the same name.
  private final NavigableMap<Position, Name> closing = new TreeMap<>(ConduitShape.ORDER);

  private final List<Clash> clashes = new ArrayList<>();

  private ConduitNetwork(Collection<ConduitShape> shapes) {
    this.conduits =
        shapes.stream()
            .sorted(Comparator.comparing(shape -> shape.name().text()))
            .map(Laid::new)
            .toList();
  }

  static ConduitNetwork of(Collection<ConduitShape> shapes) {
    var network = new ConduitNetwork(shapes);
    for (int i = 0; i < network.conduits.size(); i++) {
      for (int j = i + 1; j < network.conduits.size(); j++) {
        network.join(network.conduits.get(i), network.conduits.get(j));
      }
    }
    network.headroom();
    network.stand();
    network.shafts();
    network.close();
    return network;
  }

  /// What cannot be built, in the order of the pairs.
  List<Clash> clashes() {
    return clashes;
  }

  /// The blocks that junctions open beyond the clear spaces of the conduits.
  Set<Position> opened() {
    return opened.navigableKeySet();
  }

  /// The blocks of lining that junctions add.
  Set<Position> closed() {
    return closing.navigableKeySet();
  }

  /// The shafts of one conduit, each against a wall that holds its ladder where one does.
  List<ConduitShape.Shaft> shafts(Name name) {
    return laid(name).shafts;
  }

  /// Whether a ladder can reach from the floor to the top of a shaft that stands so: every rung is
  /// a block that the conduit alone keeps clear, or one that nothing does above its roof, and the
  /// wall behind each is clear space of no conduit.
  boolean hangs(Name name, ConduitShape.Shaft up) {
    Laid own = laid(name);
    long top =
        Stream.concat(
                conduits.stream().flatMap(conduit -> conduit.shape.clear().stream()),
                opened.navigableKeySet().stream())
            .mapToLong(Position::y)
            .max()
            .orElse(up.bottom());
    return LongStream.rangeClosed(up.floor(), Math.max(top, up.bottom()))
        .allMatch(y -> holds(own, up, y));
  }

  private boolean holds(Laid own, ConduitShape.Shaft up, long y) {
    Position rung = up.rung(y);
    Position behind = up.behind(y);
    boolean inConduit = y < up.bottom();
    if (inConduit && !own.clear(rung) || own.clear(behind) || opened.containsKey(behind)) {
      return false;
    }
    return conduits.stream()
        .filter(other -> other != own)
        .noneMatch(other -> Stream.of(rung, behind).anyMatch(at -> takes(other, at)));
  }

  /// Whether a conduit keeps a block clear, in its passage or in a shaft as it first stands.
  private static boolean takes(Laid conduit, Position at) {
    return conduit.clear(at) || conduit.shape.shafts().stream().anyMatch(up -> up.clear(at));
  }

  private void stand() {
    for (Laid conduit : conduits) {
      Name name = conduit.shape.name();
      conduit.shafts =
          conduit.shape.shafts().stream()
              .map(up -> {
                List<ConduitShape.Shaft> places = conduit.shape.places().apply(up.station());
                return places.stream()
                    .filter(place -> hangs(name, place))
                    .findFirst()
                    .orElse(places.getFirst());
              })
              .toList();
    }
  }

  private Laid laid(Name name) {
    return conduits.stream()
        .filter(conduit -> conduit.shape.name().equals(name))
        .findFirst()
        .orElseThrow();
  }

  /// The conduit that keeps a block clear, empty when none does.
  Optional<Name> clearOwner(Position at) {
    Name junction = opened.get(at);
    for (Laid conduit : conduits) {
      boolean shaft = conduit.shafts.stream().anyMatch(up -> up.clear(at));
      if (conduit.clear(at) || shaft) {
        return Optional.of(first(conduit.shape.name(), junction));
      }
    }
    return Optional.ofNullable(junction);
  }

  /// The conduit that lines a block, empty when none does or when the block is clear. A block
  /// directly under a clear one is the floor of the conduit that keeps that one, where it lines the
  /// block, so that the walls of another take no part of it. Any other block is the first name's.
  Optional<Name> liningOwner(Position at) {
    return namedOwner(at).map(named -> floorOwner(at).orElse(named));
  }

  /// The conduit that floors a block under the clear space of its shaft, empty where the block is
  /// clear or lined already. A shaft can reach past its passage, where nothing else lines it.
  Optional<Name> shaftFloor(Position at) {
    if (clearOwner(at).isPresent() || namedOwner(at).isPresent()) {
      return Optional.empty();
    }
    return conduits.stream()
        .filter(conduit -> conduit.shafts.stream().anyMatch(up -> up.under().contains(at)))
        .map(conduit -> conduit.shape.name())
        .findFirst();
  }

  /// Whether a block is another conduit's by the names alone, which decides whether an end that
  /// reaches air stays open. The claim of a floor does not change it.
  boolean anothersByName(Position at, Name own) {
    return namedOwner(at).or(() -> clearOwner(at)).filter(name -> !name.equals(own)).isPresent();
  }

  /// [#liningOwner] as though no floor had a claim of its own.
  private Optional<Name> namedOwner(Position at) {
    if (clearOwner(at).isPresent()) {
      return Optional.empty();
    }
    Name junction = closing.get(at);
    for (Laid conduit : conduits) {
      boolean shaft = conduit.shafts.stream().anyMatch(up -> up.wall(at));
      if (conduit.lined(at) || shaft) {
        return Optional.of(first(conduit.shape.name(), junction));
      }
    }
    return Optional.ofNullable(junction);
  }

  /// The first conduit that keeps the block above clear and lines this one. A block that a junction
  /// opens is kept by its owner. Shafts keep to the names: their clear blocks give no claim, and a
  /// block of a shaft's wall takes none.
  private Optional<Name> floorOwner(Position at) {
    boolean wall =
        conduits.stream().anyMatch(conduit -> conduit.shafts.stream().anyMatch(up -> up.wall(at)));
    if (wall) {
      return Optional.empty();
    }

    var above = new Position(at.x(), at.y() + 1, at.z());
    boolean designed = conduits.stream().anyMatch(conduit -> conduit.clear(above));
    Name junction = opened.get(above);
    return conduits.stream()
        .filter(conduit -> conduit.lined(at))
        .filter(conduit -> designed ? conduit.clear(above) : conduit.shape.name().equals(junction))
        .map(conduit -> conduit.shape.name())
        .findFirst();
  }

  /// The blocks that one conduit keeps clear: those of its clear space and of junctions that no
  /// conduit of an earlier name keeps clear too. Shafts are not among them.
  NavigableSet<Position> ownClear(Name name) {
    return own(name, ConduitShape::clear, opened.navigableKeySet(), this::clearOwner);
  }

  /// The blocks that one conduit lines. Shafts are not among them.
  NavigableSet<Position> ownLining(Name name) {
    return own(
        name, shape -> shape.lining().keySet(), closing.navigableKeySet(), this::liningOwner);
  }

  private NavigableSet<Position> own(
      Name name,
      Function<ConduitShape, Set<Position>> designed,
      Set<Position> added,
      Function<Position, Optional<Name>> owner) {
    var found = new TreeSet<Position>(ConduitShape.ORDER);
    for (Laid conduit : conduits) {
      if (conduit.shape.name().equals(name)) {
        found.addAll(designed.apply(conduit.shape));
      }
    }
    found.addAll(added);
    found.removeIf(at -> !owner.apply(at).filter(name::equals).isPresent());
    return found;
  }

  private static Name first(Name one, @Nullable Name other) {
    return other == null || one.text().compareTo(other.text()) <= 0 ? one : other;
  }

  private void join(Laid one, Laid other) {
    var touches = new ArrayList<Touch>();
    for (Position at : one.shape.clear()) {
      if (other.clear(at)) {
        touches.add(new Touch(at, at));
      }
      for (Position next : Closing.beside(at)) {
        if (other.clear(next)) {
          touches.add(new Touch(at, next));
        }
      }
    }
    var openings = new ArrayList<>(openings(one, other));
    for (Opening back : openings(other, one)) {
      var turned = new Touch(back.touch().other(), back.touch().one());
      openings.add(new Opening(turned, back.between()));
    }
    for (List<Touch> place : places(touches, openings)) {
      settle(one, other, place);
    }
    openings.forEach(opening -> open(one, other, opening));
  }

  /// The openings from the ends of one conduit into another: straight out of an end, through blocks
  /// that both line, to a clear block of the other at a floor no more than a block away.
  private static List<Opening> openings(Laid from, Laid into) {
    var openings = new ArrayList<Opening>();
    for (ConduitShape.End end : from.shape.ends()) {
      for (Position at : end.face()) {
        var between = new ArrayList<Position>();
        var next = new Position(at.x() + end.dx(), at.y(), at.z() + end.dz());
        while (from.lined(next) && into.lined(next)) {
          between.add(next);
          next = new Position(next.x() + end.dx(), next.y(), next.z() + end.dz());
        }
        if (!between.isEmpty()
            && into.clear(next)
            && Math.abs(from.floor(at) - into.floor(next)) <= 1) {
          openings.add(new Opening(new Touch(at, next), between));
        }
      }
    }
    return openings;
  }

  /// The touches of a pair, those whose blocks lie next to each other together.
  private static List<List<Touch>> places(List<Touch> touches, List<Opening> openings) {
    var all = new ArrayList<>(touches);
    var blocks = new TreeMap<Position, List<Integer>>(ConduitShape.ORDER);
    openings.forEach(opening -> all.add(opening.touch()));
    for (int i = 0; i < all.size(); i++) {
      for (Position at : List.of(all.get(i).one(), all.get(i).other())) {
        blocks.computeIfAbsent(at, _ -> new ArrayList<>()).add(i);
      }
    }
    for (int i = 0; i < openings.size(); i++) {
      for (Position at : openings.get(i).between()) {
        blocks.computeIfAbsent(at, _ -> new ArrayList<>()).add(touches.size() + i);
      }
    }
    var places = new ArrayList<List<Touch>>();
    var left = new TreeSet<Position>(ConduitShape.ORDER);
    left.addAll(blocks.keySet());
    var taken = new TreeSet<Integer>();
    while (!left.isEmpty()) {
      var place = new ArrayList<Touch>();
      for (Position at : around(left)) {
        requireNonNull(blocks.get(at)).stream()
            .filter(taken::add)
            .forEach(i -> place.add(all.get(i)));
      }
      places.add(place);
    }
    return places;
  }

  /// Takes from the blocks left those that are next to the first of them, one after another.
  private static List<Position> around(NavigableSet<Position> left) {
    var found = new ArrayList<Position>();
    var next = new ArrayDeque<Position>();
    next.add(left.pollFirst());
    while (!next.isEmpty()) {
      Position at = next.remove();
      found.add(at);
      for (long y = -1; y <= 1; y++) {
        for (long z = -1; z <= 1; z++) {
          for (long x = -1; x <= 1; x++) {
            var beside = new Position(at.x() + x, at.y() + y, at.z() + z);
            if (left.remove(beside)) {
              next.add(beside);
            }
          }
        }
      }
    }
    return found;
  }

  /// Takes one place where two conduits touch: a junction, a crossing without a layer, or a drain
  /// that would have to run uphill.
  private void settle(Laid one, Laid other, List<Touch> place) {
    if (place.isEmpty()) {
      return;
    }
    var ordered = new ArrayList<>(place);
    ordered.sort(
        Comparator.comparing(ConduitNetwork::lower, ConduitShape.ORDER)
            .thenComparing(ConduitNetwork::upper, ConduitShape.ORDER));
    boolean meets = false;
    boolean lowOne = true;
    boolean lowOther = true;
    for (Touch touch : ordered) {
      long step = other.floor(touch.other()) - one.floor(touch.one());
      meets |= Math.abs(step) <= 1;
      lowOne &= step > 0;
      lowOther &= step < 0;
    }
    Touch touch = ordered.getFirst();
    Position shown = lower(touch);
    if (!meets) {
      clashes.add(clash(Fault.CROSSING, one, other, touch.one(), touch.other(), shown));
    } else if (lowOne && one.shape.drain()) {
      clashes.add(clash(Fault.DRAIN, one, other, touch.one(), touch.other(), shown));
    } else if (lowOther && other.shape.drain()) {
      clashes.add(clash(Fault.DRAIN, other, one, touch.other(), touch.one(), shown));
    }
  }

  /// The first of a touch's two blocks, so that a place is shown at the same block whichever of the
  /// two conduits comes first.
  private static Position lower(Touch touch) {
    return ConduitShape.ORDER.compare(touch.one(), touch.other()) <= 0
        ? touch.one()
        : touch.other();
  }

  private static Position upper(Touch touch) {
    return lower(touch).equals(touch.one()) ? touch.other() : touch.one();
  }

  /// @param mine the block of `one` at the touch
  /// @param met the block of `other` there
  private static Clash clash(
      Fault fault, Laid one, Laid other, Position mine, Position met, Position shown) {
    return new Clash(
        fault, one.shape.name(), other.shape.name(), shown, one.floor(mine), other.floor(met));
  }

  /// Opens the blocks between an end and what it reaches, two blocks high over the floor, and three
  /// where the floor steps.
  private void open(Laid one, Laid other, Opening opening) {
    Name name = one.shape.name();
    long left = one.floor(opening.touch().one());
    long right = other.floor(opening.touch().other());
    for (Position at : opening.between()) {
      opened.merge(at, name, ConduitNetwork::first);
      for (long y = Math.min(left, right); y <= Math.max(left, right) + 1; y++) {
        var column = new Position(at.x(), y, at.z());
        if (one.lined(column) || other.lined(column)) {
          opened.merge(column, name, ConduitNetwork::first);
        }
      }
    }
  }

  /// Where two columns side by side have floors a block apart, opens the lower one three blocks
  /// high. A conduit's own steps are open already, so this finds those that junctions make.
  private void headroom() {
    var clear = new LinkedHashMap<Position, Name>();
    for (Laid conduit : conduits) {
      conduit.shape.clear().forEach(at -> clear.putIfAbsent(at, conduit.shape.name()));
    }
    opened.forEach((at, name) -> clear.merge(at, name, ConduitNetwork::first));
    boolean more = true;
    while (more) {
      more = false;
      Map<Position, Long> floors = ConduitShape.floors(clear.keySet());
      for (var floor : floors.entrySet()) {
        Position at = floor.getKey();
        for (Position next : Closing.beside(at)) {
          Long other = floors.get(next);
          if (next.y() == at.y() && other != null && other == floor.getValue() + 1) {
            var head = new Position(at.x(), floor.getValue() + 2, at.z());
            Name name = clear.get(at);
            if (clear.putIfAbsent(head, name) == null) {
              opened.put(head, name);
              more = true;
            }
          }
        }
      }
    }
  }

  /// A conduit that is in the way of another's shaft, above the conduit that the shaft is of.
  private void shafts() {
    for (Laid one : conduits) {
      for (ConduitShape.Shaft up : one.shafts) {
        for (Laid other : conduits) {
          if (other != one) {
            inTheWay(one, up, other)
                .ifPresent(at ->
                    clashes.add(
                        new Clash(
                            Fault.SHAFT,
                            one.shape.name(),
                            other.shape.name(),
                            at,
                            up.floor(),
                            other.floor(at))));
          }
        }
      }
    }
  }

  private static Optional<Position> inTheWay(Laid one, ConduitShape.Shaft up, Laid other) {
    var found = new LinkedHashSet<Position>();
    for (Position at : other.shape.clear()) {
      boolean near = up.clear(at) || Closing.beside(at).stream().anyMatch(up::clear);
      if (near && other.floor(at) >= up.floor() + 2) {
        found.add(at);
      }
    }
    return found.stream().min(ConduitShape.ORDER);
  }

  /// Lines every block that shares a face with an opened one and is neither clear nor lined.
  private void close() {
    opened.forEach((at, name) -> {
      for (Position next : Closing.beside(at)) {
        boolean taken =
            clearOwner(next).isPresent()
                || conduits.stream().anyMatch(conduit -> conduit.lined(next));
        if (!taken) {
          closing.merge(next, name, ConduitNetwork::first);
        }
      }
    });
  }
}
