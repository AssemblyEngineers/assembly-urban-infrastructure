package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// Stands the part at each spot that can take it. A spot that cannot keeps its reason, and no other
/// spot moves for it.
final class FixturePlacement {
  /// How far above its place a part may stand, where the host's blocks fill the place.
  private static final int RAISE = 3;

  private final FixtureWorld world;
  private final FixtureLimits limits;
  private final Set<Position> taken = new HashSet<>();

  /// The spots whose part would pour water out.
  private final Set<FixtureSpots.Spot> pouring;

  private FixturePlacement(
      FixtureWorld world, FixtureLimits limits, Set<FixtureSpots.Spot> pouring) {
    this.world = world;
    this.limits = limits;
    this.pouring = pouring;
  }

  /// One spot and what stands there.
  ///
  /// @param part the name of the part that stands there, or of the element's for a skipped spot
  /// @param cells the part's blocks where they go, none for a skipped spot
  /// @param skip why the spot was skipped, empty when a part stands there
  record Place(
      FixtureSpots.Spot spot, String part, Map<Position, Part> cells, Optional<FixtureSkip> skip) {}

  /// The places of the spots, in their order. Of two parts that would overlap, the first stands.
  ///
  /// @param pouring the spots to leave out, as their parts would pour water out
  static List<Place> place(
      FixtureSpots spots,
      FixtureParts parts,
      FixtureWorld world,
      FixtureLimits limits,
      Set<FixtureSpots.Spot> pouring) {
    var placement = new FixturePlacement(world, limits, pouring);
    var places = new ArrayList<Place>();
    for (FixtureSpots.Spot spot : spots.spots()) {
      places.add(placement.place(spot, parts));
    }
    return places;
  }

  private Place place(FixtureSpots.Spot spot, FixtureParts parts) {
    if (spot.unlaid()) {
      return skipped(spot, parts, FixtureSkip.TIGHT_BEND);
    }
    Position origin = spot.at();
    if (world.host().containsKey(origin)) {
      Optional<Position> above = above(origin);
      if (above.isEmpty()) {
        return skipped(spot, parts, FixtureSkip.NO_ROOM);
      }
      origin = above.get();
    }

    Optional<FixtureParts.Stand> stand = parts.at(spot);
    if (stand.isEmpty()) {
      return skipped(spot, parts, FixtureSkip.NO_ROADWAY_THERE);
    }
    if (stand.get().cells().isEmpty()) {
      return skipped(spot, parts, FixtureSkip.NO_BLOCKS);
    }
    var cells = new LinkedHashMap<Position, Part>();
    for (var offset : stand.get().cells().entrySet()) {
      Position by = offset.getKey();
      cells.put(
          new Position(origin.x() + by.x(), origin.y() + by.y(), origin.z() + by.z()),
          offset.getValue());
    }
    Optional<FixtureSkip> skip =
        unfit(cells)
            .or(() -> Optional.of(FixtureSkip.WOULD_POUR).filter(_ -> pouring.contains(spot)));
    if (skip.isPresent()) {
      return skipped(spot, parts, skip.get());
    }
    taken.addAll(cells.keySet());
    return new Place(spot, stand.get().part(), cells, Optional.empty());
  }

  private static Place skipped(FixtureSpots.Spot spot, FixtureParts parts, FixtureSkip skip) {
    return new Place(spot, parts.named(), Map.of(), Optional.of(skip));
  }

  /// The first cell over a place that is free, at most [#RAISE] up. A cell that the host empties
  /// ends the way up, since nothing stands on it.
  private Optional<Position> above(Position point) {
    for (int up = 1; up <= RAISE; up++) {
      var at = new Position(point.x(), point.y() + up, point.z());
      FixtureWorld.Holds holds = world.holds(at);
      if (world.cleared().contains(at)
          || holds == FixtureWorld.Holds.AIR
          || holds == FixtureWorld.Holds.PLANT
          || holds == FixtureWorld.Holds.GROUND) {
        return Optional.of(at);
      }
    }
    return Optional.empty();
  }

  /// Why a part cannot stand in these cells, or nothing when it can.
  private Optional<FixtureSkip> unfit(Map<Position, Part> part) {
    Set<Position> cells = part.keySet();
    var reasons = EnumSet.noneOf(FixtureSkip.class);
    long lowest = cells.stream().mapToLong(Position::y).min().orElseThrow();
    for (Position at : cells) {
      limits.kept(at).ifPresent(reasons::add);
      into(at).ifPresent(reasons::add);
      if (at.y() == lowest) {
        var under = new Position(at.x(), at.y() - 1, at.z());
        on(under, requireNonNull(part.get(at)).content()).ifPresent(reasons::add);
      }
    }
    if (strands(cells)) {
      reasons.add(FixtureSkip.HOLDS_BLOCK);
    }
    // A plant that goes with the part is a cell of the plan too.
    FixtureChanges.uprooted(world, cells)
        .keySet()
        .forEach(at -> limits.kept(at).ifPresent(reasons::add));
    return reasons.stream().findFirst();
  }

  /// Whether taking these cells, with those of the parts before, would leave a block that is no
  /// plant with nothing to hold it. What the earlier parts leave so has been judged with them.
  private boolean strands(Set<Position> cells) {
    var all = new HashSet<>(taken);
    all.addAll(cells);
    return world.stranded().apply(all).stream()
        .anyMatch(at -> world.holds(at) != FixtureWorld.Holds.PLANT);
  }

  private Optional<FixtureSkip> into(Position at) {
    return switch (world.holds(at)) {
      case WATER -> Optional.of(FixtureSkip.IN_WATER);
      case BUILT -> Optional.of(FixtureSkip.OVERLAPS_BUILT);
      case TREE -> Optional.of(FixtureSkip.IN_TREE);
      case AIR, PLANT, GROUND ->
          taken.contains(at) ? Optional.of(FixtureSkip.OVERLAPS_PART) : Optional.empty();
    };
  }

  /// Why the cell under a foot cannot carry it.
  private Optional<FixtureSkip> on(Position under, BlockState foot) {
    // Water itself. A block that is waterlogged is judged by its top, as a dry one is.
    if (world.water(under)) {
      return Optional.of(FixtureSkip.IN_WATER);
    }
    return world.bears(under, foot) ? Optional.empty() : Optional.of(FixtureSkip.NO_BEARING);
  }
}
