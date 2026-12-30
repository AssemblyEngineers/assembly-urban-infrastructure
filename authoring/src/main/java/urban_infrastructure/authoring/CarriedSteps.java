package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.Bridge;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.check.CheckMembers;

/// Closes the steps of a carried deck beside each stretch of it that would hang free.
///
/// Where a deck one block thick steps, the two levels share only an edge, and the Engine holds a
/// block by its faces. A stretch is the blocks of the carried deck along the bridge that faces
/// join. At each step beside a stretch that nothing holds, the bridge fills the column of the
/// higher block down to the lower one, under the deck, as a deck of its own does. A stretch that
/// goes on past the bridge's stations is left to what holds it there, and a type whose cells may
/// float is left as it is.
///
/// Two questions are asked of the world, with different answers. Whether the steps beside a stretch
/// are closed counts only ground, as a support that bears on the ground takes it, so that what is
/// put on or beside a finished bridge changes none of its blocks. What somebody puts there can be
/// of blocks that ground is made of, so a block counts only where the [#GROUND_UNDER] blocks under
/// it are ground too, none of them the deck. Whether the solve stops because a stretch still hangs
/// free counts every block that the plan leaves against it, so that nobody is stopped for a block
/// they put there.
///
/// Where the host's formation asks for ground under a column, an earthwork fills it, so no block
/// goes there, and a stretch over such a column stops nothing.
final class CarriedSteps {
  /// How many blocks under a block of ground have to be ground too before it holds a stretch. A
  /// walkway or a planter hung on a finished bridge is thinner than this, and so is a natural
  /// ledge, which gets blocks under the steps beside it. A bank or a cliff goes down further.
  private static final int GROUND_UNDER = 4;

  private final BridgeDesign design;

  /// The blocks of the carried deck along the bridge's stations.
  private final Set<Position> stretch;

  /// The blocks of the whole carried deck by the column, at height 0.
  private final Map<Position, List<Position>> columns = new HashMap<>();

  /// The blocks that the bridge sets.
  private final Set<Position> built;

  /// The blocks of the underside among `built`. They count as the deck that lies on them: they hold
  /// none of it, and are held as it is.
  private final Set<Position> underside;

  /// Those of `built` that can hold the deck: all but the legs that end in the air, which hang from
  /// what is over them.
  private final Set<Position> holding;

  /// Which blocks are ground that a support bears on.
  private final Predicate<String> firm;

  /// Whether the type has a block to fill a step with.
  private final boolean closes;

  /// The setting of the clear height that keeps a block out from under a step beside a block of the
  /// deck.
  private final Map<Position, String> clearances = new HashMap<>();

  /// Gives the blocks of the world that the plan would take, such as those of a tree it fells.
  private final Supplier<Set<Position>> clearing;

  /// What `clearing` gave, null until it is asked.
  private @Nullable Set<Position> cleared;

  /// The height of the highest block of ground that the host's formation asks for in each of its
  /// columns, by the column.
  private final Map<Position, Long> ground;

  /// The blocks of the stretch that the host stands on the ground.
  private final Set<Position> grounded;

  private final Set<Position> places;

  private CarriedSteps(
      BridgeDesign design, TypeLayout layout, Lowered lowered, Supplier<Set<Position>> clearing) {
    this.design = design;
    this.stretch = design.carried().stretch();
    this.built = lowered.cells().keySet();
    this.clearing = clearing;
    this.firm = SupportWorld.firmBlocks(design.ground());
    this.closes = layout.closes();
    var inTheAir = inTheAir(layout.members().supports());
    this.underside = underside(design, lowered);
    this.holding =
        built.stream()
            .filter(at -> !inTheAir.contains(at) && !underside.contains(at))
            .collect(Collectors.toSet());
    this.ground =
        design.hostGround().stream().collect(Collectors.toMap(CarriedSteps::column, Position::y));
    this.grounded = design.hostGrounded();
    this.places =
        layout.line().pointLists().stream()
            .flatMap(List::stream)
            .map(SolvedSlotPoint::at)
            .collect(Collectors.toSet());
    for (Position at : design.carried().whole()) {
      columns.computeIfAbsent(column(at), _ -> new ArrayList<>()).add(at);
    }
  }

  /// The blocks of a type's underside. Under a carried deck, no other block has a part of a deck.
  private static Set<Position> underside(BridgeDesign design, Lowered lowered) {
    if (design.type().spec().underside().isEmpty()) {
      return Set.of();
    }
    Set<String> tags = TypeLayout.ownDeckTags();
    return lowered.cells().entrySet().stream()
        .filter(
            cell -> cell.getValue().part().filter(part -> tags.contains(part.tag())).isPresent())
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }

  /// The blocks of the deck along the stretch, with the underside's and these.
  private Set<Position> slab(Set<Position> closing) {
    var all = new HashSet<>(stretch);
    all.addAll(underside);
    all.addAll(closing);
    return all;
  }

  /// The cells of the supports that may end in the air and do, so that they hang.
  private Set<Position> inTheAir(List<CheckMembers.Support> supports) {
    var hanging = new HashSet<Position>();
    var standing = new HashSet<Position>();
    for (CheckMembers.Support support : supports) {
      // One whose lowest block is on the ground stands after all.
      boolean stands =
          support.bearing() != CheckMembers.Bearing.NONE
              || new TreeSet<>(support.cells()).stream().anyMatch(at -> footed(support, at));
      (stands ? standing : hanging).addAll(support.cells());
    }
    hanging.removeAll(standing);
    return hanging;
  }

  private boolean footed(CheckMembers.Support support, Position at) {
    var under = new Position(at.x(), at.y() - 1, at.z());
    return !support.cells().contains(under)
        && BridgeCheck.block(design, under).filter(this::bears).isPresent();
  }

  /// The blocks to set under the steps of the carried deck, none where no stretch hangs free.
  ///
  /// @param lowered what `Problem.lower` gives for the layout
  /// @param clearing the blocks of the world that the plan of that layout takes, asked only where a
  ///   block of the world is what would hold a stretch
  /// @throws Refusal when a stretch would hang free with its steps closed as far as they can be
  static List<Position> of(
      BridgeDesign design, TypeLayout layout, Lowered lowered, Supplier<Set<Position>> clearing) {
    if (design.type().spec().floating()) {
      return List.of();
    }
    var steps = new CarriedSteps(design, layout, lowered, clearing);
    var loose = new ArrayList<Position>();
    for (List<Position> piece : pieces(steps.slab(Set.of()))) {
      if (!steps.held(piece, Set.of(), true)) {
        piece.stream().filter(steps.stretch::contains).forEach(loose::add);
      }
    }
    if (loose.isEmpty()) {
      return List.of();
    }

    var closing = new TreeSet<Position>();
    if (steps.closes) {
      loose.forEach(at -> steps.close(at, closing));
    }
    steps.requireHeld(loose, closing);
    return List.copyOf(closing);
  }

  /// Adds the blocks under the steps between a block of the deck and the columns beside it.
  private void close(Position at, Set<Position> closing) {
    long most = design.request().choices().maxStep();
    for (Position side : Closing.beside(at)) {
      if (side.y() != at.y()) {
        continue;
      }
      for (Position next : columns.getOrDefault(column(side), List.of())) {
        long rise = Math.abs(next.y() - at.y());
        // A deck farther off than a step is another pass of the line.
        if (rise == 0 || rise > most) {
          continue;
        }
        Position higher = next.y() > at.y() ? next : at;
        if (!stretch.contains(higher)) {
          continue;
        }
        for (long y = Math.min(next.y(), at.y()); y < higher.y(); y++) {
          var under = new Position(higher.x(), y, higher.z());
          if (free(under)) {
            clearHeight(under)
                .ifPresentOrElse(
                    setting -> clearances.putIfAbsent(at, setting), () -> closing.add(under));
          }
        }
      }
    }
  }

  /// Stops on the first stretch that still hangs free with these blocks set.
  private void requireHeld(List<Position> loose, Set<Position> closing) {
    Set<Position> hanging = new HashSet<>();
    pieces(slab(closing)).stream()
        .filter(
            piece -> !held(piece, closing, false) && piece.stream().noneMatch(grounded::contains))
        .forEach(hanging::addAll);
    List<Position> left = loose.stream().filter(hanging::contains).toList();
    if (!left.isEmpty()) {
      throw hangs(left);
    }
  }

  /// Whether something holds a piece: a block of the bridge or of the deck beyond the bridge's
  /// stations against it, or else a block of the world that the plan leaves there. A block of the
  /// world that a block is closed into does not stay.
  ///
  /// @param onlyGround whether, of the world, only ground that stands on more ground counts
  private boolean held(List<Position> piece, Set<Position> closing, boolean onlyGround) {
    return piece.stream().anyMatch(this::joins)
        || piece.stream().anyMatch(at -> touchesWorld(at, closing, onlyGround));
  }

  private boolean joins(Position at) {
    return Closing.beside(at).stream()
        .anyMatch(next ->
            holding.contains(next)
                || design.carried().whole().contains(next) && !stretch.contains(next));
  }

  private boolean touchesWorld(Position at, Set<Position> closing, boolean onlyGround) {
    return Closing.beside(at).stream()
        .anyMatch(next ->
            !design.carried().whole().contains(next)
                && !built.contains(next)
                && !closing.contains(next)
                && BridgeCheck.block(design, next)
                    .filter(
                        state -> onlyGround ? bears(state) && standsOnGround(next) : !air(state))
                    .isPresent()
                && !cleared(next));
  }

  /// Whether the [#GROUND_UNDER] blocks under a block are ground that a support bears on, and none
  /// of them is the deck, on which a pile only lies.
  private boolean standsOnGround(Position at) {
    return LongStream.rangeClosed(1, GROUND_UNDER)
        .mapToObj(down -> new Position(at.x(), at.y() - down, at.z()))
        .allMatch(under ->
            !design.carried().whole().contains(under)
                && BridgeCheck.block(design, under).filter(this::bears).isPresent());
  }

  /// Whether a block is ground that a support bears on.
  private boolean bears(BlockState state) {
    return firm.test(state.block());
  }

  private boolean cleared(Position at) {
    if (cleared == null) {
      cleared = clearing.get();
    }
    return cleared.contains(at);
  }

  /// Whether the bridge may set a block under a step, as far as all but the clear heights say: air
  /// or a plant, outside the keep boxes and the protections, and at no place of a slot.
  private boolean free(Position at) {
    return !design.carried().whole().contains(at)
        && !built.contains(at)
        && !places.contains(at)
        && at.y() > ground.getOrDefault(column(at), Long.MIN_VALUE)
        && design.keepOut().met(List.of(at)).isEmpty()
        && BridgeCheck.block(design, at).filter(this::replaceable).isPresent();
  }

  /// The setting of the clear height over a road or water that a cell is in, if any.
  private Optional<String> clearHeight(Position at) {
    if (overRoad(at)) {
      return Optional.of("clear_over_road");
    }
    return BridgeCheck.surfaceUnder(design, at, at.y()).map(_ -> "clear_over_water");
  }

  private boolean replaceable(BlockState state) {
    return !SupportBlocks.holdsWater(state)
        && (air(state) || NaturalGround.vegetation().contains(state.block()));
  }

  private boolean overRoad(Position at) {
    return design.roadways().stream()
        .flatMap(road -> road.cells().stream())
        .anyMatch(deck ->
            deck.x() == at.x()
                && deck.z() == at.z()
                && at.y() >= deck.y()
                && at.y() <= deck.y() + design.clearOverRoad());
  }

  private Refusal hangs(List<Position> left) {
    StructureLine line = design.line();
    Map<Position, Integer> stations =
        HostLine.firstStations(line.stations(), 0, line.stations().size() - 1);
    // Told by the stretch of the lowest station.
    Position first =
        left.stream()
            .min((one, other) ->
                Integer.compare(HostLine.nearest(one, stations), HostLine.nearest(other, stations)))
            .orElseThrow();
    List<Position> piece =
        pieces(stretch).stream().filter(one -> one.contains(first)).findFirst().orElseThrow();
    int from = piece.stream().mapToInt(at -> HostLine.nearest(at, stations)).min().orElseThrow();
    int to = piece.stream().mapToInt(at -> HostLine.nearest(at, stations)).max().orElseThrow();

    boolean repeats =
        design.type().spec().supports().stream().anyMatch(support -> support.every() > 0);
    String name = design.problem().element().name().text();
    String host = design.problem().element().element(StructureMembers.CARRIES.name()).text();
    String lead =
        "The deck of "
            + host
            + " from station "
            + from
            + " to station "
            + to
            + " would hang free, ";
    String advice = repeats ? "give span a smaller value" : "use a type with a beam under the deck";
    // A refusal takes 200 characters.
    String reason;
    if (!closes) {
      reason =
          lead
              + "and "
              + name
              + " has no block to fill a step with. Use a type with a beam under the deck.";
    } else {
      reason =
          piece.stream()
              .flatMap(at -> Stream.ofNullable(clearances.get(at)))
              .findFirst()
              .map(setting ->
                  lead
                      + "as "
                      + name
                      + " sets no block within "
                      + setting
                      + ". Set it lower, or "
                      + advice
                      + ".")
              .orElse(
                  lead
                      + "and "
                      + name
                      + " cannot fill a step beside it. Clear what is in the way under its steps,"
                      + " or "
                      + advice
                      + ".");
    }
    var subject =
        repeats
            ? new StopSubject(design.problem().element().name(), Bridge.SPAN.name())
            : line.source();
    return new Refusal(reason, StructureBlocks.around(piece)).at(subject);
  }

  /// The blocks in pieces that faces join, each piece and the list of them in the order of their
  /// blocks.
  private static List<List<Position>> pieces(Set<Position> blocks) {
    var pieces = new ArrayList<List<Position>>();
    var seen = new HashSet<Position>();
    for (Position start : new TreeSet<>(blocks)) {
      if (!seen.add(start)) {
        continue;
      }
      var piece = new ArrayList<>(List.of(start));
      for (int i = 0; i < piece.size(); i++) {
        for (Position next : Closing.beside(piece.get(i))) {
          if (blocks.contains(next) && seen.add(next)) {
            piece.add(next);
          }
        }
      }
      pieces.add(piece);
    }
    return pieces;
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  private static boolean air(BlockState state) {
    return SupportBlocks.AIR.contains(state.block());
  }
}
