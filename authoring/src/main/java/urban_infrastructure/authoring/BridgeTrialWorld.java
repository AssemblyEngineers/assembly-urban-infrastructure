package urban_infrastructure.authoring;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The cells a trial sees, including what a neighbor shows in place of its blocks. Check the
/// builders even there and under named crossings, where the surface alone can hide a foreign block.
/// The caller's solve has no peer query for another component's kinds.
final class BridgeTrialWorld implements SnapshotWorld {
  private final Problem problem;
  private final SnapshotWorld snapshot;
  private final Set<Position> shown;
  private final Set<Name> bridges;
  private final Set<Name> known;
  private final Set<Name> designOnly;
  private final Set<Position> unrecorded = new HashSet<>();
  private final Set<Position> untold = new HashSet<>();
  private final Map<Position, Boolean> built = new HashMap<>();
  private final Optional<Name> candidate;
  private final Optional<Name> carried;
  private final Set<Position> read = new TreeSet<>(SupportJudge.FIRST);
  private final Set<Position> inspected = new HashSet<>();
  private final Map<Position, Optional<BlockState>> own = new HashMap<>();

  BridgeTrialWorld(
      Problem problem,
      SnapshotWorld before,
      StructureCrossings.TrialCrossings crossings,
      Set<Name> bridges,
      Optional<Name> candidate,
      Optional<Name> carried,
      Map<Name, TypeSupports.Supply> supplies) {
    this.problem = problem;
    this.snapshot = new Reread.Shown(before, crossings.shown());
    this.shown = crossings.shown().keySet();
    this.bridges = bridges;
    this.candidate = candidate;
    this.carried = carried;
    this.known = new HashSet<>(bridges);
    known.add(problem.element().name());
    candidate.ifPresent(known::add);
    this.designOnly = supplies.keySet();
    crossings
        .below()
        .forEach(one -> {
          known.add(one.name());
          var supply = supplies.get(one.name());
          if (supply != null
              && one.kind() != Supports.Below.Kind.WATER
              && one.kind() != Supports.Below.Kind.ROADWAY) {
            // A different element can show ground here without accounting for this claim.
            for (var at : one.cells()) {
              if (!supply.shown().containsKey(at)) unrecorded.add(at);
            }
          }
        });
  }

  /// The laid deck can reach cells that a survey of the ground never reads.
  void include(Collection<Position> cells) {
    read.addAll(cells);
  }

  /// The first block in bridge order that the trial cannot account for, regardless of the order of
  /// the site's answer: one that no element it knows built, or one of a bridge that it cannot read
  /// and so cannot tell from a bridge at a crossing with the one asked about.
  Optional<Supports.Answer.Unknown> unknown() {
    if (read.isEmpty()) {
      return Optional.empty();
    }
    Map<Position, Builder> built = problem.builders(List.copyOf(read));
    for (Position at : read) {
      var builder = built.get(at);
      if (builder != null && (untold.contains(at) || !known.contains(builder.element()))) {
        return Optional.of(new Supports.Answer.Unknown(builder.element(), at));
      }
    }
    return Optional.empty();
  }

  /// The unnamed bridges that the deck may pass over. A candidate never counts as another bridge.
  Set<Position> otherBridges(List<Position> cells) {
    List<Position> open = cells.stream().filter(at -> !shown.contains(at)).toList();
    if (open.isEmpty()) {
      return Set.of();
    }
    var other = new TreeSet<Position>(SupportJudge.FIRST);
    problem
        .builders(open)
        .forEach((at, builder) -> {
          Name name = builder.element();
          if (another(name) && !designOnly.contains(name)) {
            other.add(at);
          }
        });
    return other;
  }

  /// Those of the cells under the deck that a bridge at a crossing built, as
  /// [BridgeDesign#atCrossing] has them for the solve. The caller's solve can read a bridge only
  /// where its target names it. The block of any other given bridge stays in the way, and
  /// [#unknown] says that the trial cannot tell, so the answer never takes the column for free.
  Set<Position> atCrossing(List<Supports.Below> below, List<Position> cells) {
    Set<Name> roads = BridgeDesign.crossedRoads(below);
    List<Position> open = cells.stream().filter(at -> !shown.contains(at)).toList();
    if (roads.isEmpty() && carried.isEmpty() || open.isEmpty()) {
      return Set.of();
    }
    var crossing = new TreeSet<Position>(SupportJudge.FIRST);
    problem
        .builders(open)
        .forEach((at, builder) -> {
          Name name = builder.element();
          if (!another(name)) {
            return;
          }
          if (!TypeSupports.named(problem, name)) {
            untold.add(at);
          } else if (BridgeDesign.crossing(problem.named(name), roads, carried)) {
            crossing.add(at);
          }
        });
    return crossing;
  }

  /// Whether the name is a given bridge other than the one being asked about.
  private boolean another(Name name) {
    return bridges.contains(name)
        && candidate.filter(name::equals).isEmpty()
        && !problem.element().name().equals(name);
  }

  /// If the site cannot show the first block, the candidate's own block cannot bear.
  boolean owned(Position at) {
    inspect(at);
    return unrecorded.contains(at) || own.containsKey(at) && own.get(at).isEmpty();
  }

  /// A wall that stood outside the supplied cells is still an ordinary built obstruction, even when
  /// it looks like rock. A shown cell already has its own design state.
  boolean built(Position at) {
    if (designOnly.isEmpty() || shown.contains(at) || unrecorded.contains(at)) return false;
    return built.computeIfAbsent(
        at,
        cell -> {
          var builder = problem.builders(List.of(cell)).get(cell);
          return builder != null && designOnly.contains(builder.element());
        });
  }

  /// Keep the captured state but classify blocks of a supplied element as built. In particular an
  /// actual wall of stone is neither natural ground nor a footing, even off the design.
  SupportWorld survey(SupportWorld world) {
    return designOnly.isEmpty() ? world : BridgeDesign.noGround(world, this::built);
  }

  /// A layout can include a cell before the world is asked about it. Only a builder query, not
  /// inclusion in the trial, settles whether the candidate owns the cell.
  private void inspect(Position at) {
    if (candidate.isEmpty() || shown.contains(at) || !inspected.add(at)) {
      return;
    }
    var cell = List.of(at);
    var builder = problem.builders(cell).get(at);
    if (builder != null && candidate.get().equals(builder.element())) {
      own.put(at, Optional.ofNullable(problem.firstBlocks(cell).get(at)));
    }
  }

  /// The block at a cell for a look at the water around a plan, which does not make the cell one
  /// that the trial sees: whoever built beside the water is not asked about.
  Optional<BlockState> around(Position at) {
    inspect(at);
    var held = own.getOrDefault(at, Optional.empty());
    if (held.isPresent()) {
      return held;
    }
    try {
      return Optional.of(
          snapshot.blockState(
              Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z())));
    } catch (IllegalStateException uncaptured) {
      return Optional.empty();
    }
  }

  @Override
  public String block(int x, int y, int z) {
    return blockState(x, y, z).block();
  }

  @Override
  public BlockState blockState(int x, int y, int z) {
    BlockState state = snapshot.blockState(x, y, z);
    var at = new Position(x, y, z);
    read.add(at);
    inspect(at);
    return own.getOrDefault(at, Optional.empty()).orElse(state);
  }

  @Override
  public boolean hasBlockEntity(int x, int y, int z) {
    return snapshot.hasBlockEntity(x, y, z);
  }

  @Override
  public String biome(int x, int y, int z) {
    return snapshot.biome(x, y, z);
  }
}
