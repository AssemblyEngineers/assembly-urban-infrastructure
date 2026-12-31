package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.NaturalGround;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.SolvedCell;

/// The blocks of elements that follow a structure, such as its fixtures, which stand where its
/// solve wants to work. Those elements are solved after it and give the blocks up in the same plan,
/// so the structure reads each such cell as holding what stood there before the design built in it.
/// Where it holds the cell already, it reads what its last solve built there, which is what its
/// history takes. It reads the cell as bare where that solve built nothing, and where the Engine
/// does not know the block.
///
/// The blocks of an element that [stands within][StructureDesign#standingWithin] a structure, as a
/// weir does in a dam, give way too once one of them has stopped the structure's solve: those of an
/// element that leaves, and those in cells that the structure claims from a take-out that the world
/// does not show. Water that runs in such a cell has no builder, so it gives way apart from them.
///
/// The Engine says who built a block and what stood there first, and an answer makes the solved
/// file stale once it no longer holds. So the questions are asked only of cells that have stopped a
/// solve, of those where a plan that was not built gives ground back, and of those of an element
/// whose blocks are taken back.
final class Followers {
  private final Problem problem;

  /// What the solve reads at each cell of a follower's block.
  private final Map<Position, BlockState> shown = new TreeMap<>(FixtureChanges.ORDER);

  private final HashSet<Position> asked = new HashSet<>();

  /// The cells that a solve has been to, as far as it got.
  static final class Met {
    /// The largest box of a stop whose cells are looked through, far more than a support takes up.
    private static final long LARGEST = 65_536;

    /// Set before `ground` is, which is looked at before this is read.
    @SuppressWarnings("NullAway.Init")
    Problem problem;

    /// Set as the problem is.
    @SuppressWarnings("NullAway.Init")
    List<String> replaces;

    /// Null until the solve has read its design, and where it takes nothing from followers.
    @Nullable NaturalGround ground;

    /// Null until the solve has read its design.
    @Nullable StructureDesign design;

    final List<Position> used = new ArrayList<>();

    /// As [StructureDesign#followerBlocksMet] gives them.
    List<Position> followerBlocks = List.of();

    /// Those that hold a block which could have stopped the solve: the cells that it has been to,
    /// and those of the boxes that it stopped at, as where no support can be placed.
    List<Position> cells(Stopped stopped) {
      if (ground == null) {
        return List.of();
      }
      var met = new LinkedHashSet<>(used);
      stopped.stops().forEach(stop -> addCells(met, stop.box()));
      // A record of its own, since the solve may have finished the history of the one it had.
      return StructureRecord.open(problem, replaces).foreign(List.copyOf(met), ground);
    }

    /// Those where a plan that was not built gives ground back and another block stands.
    List<Position> owed() {
      return ground == null ? List.of() : StructureRecord.open(problem, replaces).notGivenBack();
    }

    private static void addCells(Set<Position> cells, Box box) {
      Position min = box.min();
      Position max = box.max();
      long wide = max.x() - min.x() + 1;
      long deep = max.z() - min.z() + 1;
      long high = max.y() - min.y() + 1;
      if (wide * deep * high > LARGEST) {
        return;
      }
      for (long x = min.x(); x <= max.x(); x++) {
        for (long z = min.z(); z <= max.z(); z++) {
          for (long y = min.y(); y <= max.y(); y++) {
            cells.add(new Position(x, y, z));
          }
        }
      }
    }
  }

  Followers(Problem problem) {
    this.problem = problem;
  }

  /// The problem as the solve reads it, without the blocks of the followers found so far.
  Problem seen() {
    return shown.isEmpty() ? problem : new Reread(problem, shown);
  }

  /// Asks who built the blocks of the cells not asked about before. True where a follower built
  /// one.
  boolean find(Collection<Position> cells) {
    List<Position> open = cells.stream().filter(asked::add).sorted(FixtureChanges.ORDER).toList();
    int before = shown.size();
    if (!open.isEmpty()) {
      showWithout(
          problem.builders(open).entrySet().stream()
              .filter(built -> built.getValue().followsTarget())
              .map(Map.Entry::getKey)
              .toList());
    }
    return shown.size() > before;
  }

  /// Whether the blocks of another element may have stopped a solve which can now be made without
  /// them: those of a follower, of an element that leaves, or the water that runs through one.
  boolean passes(Met met, Stopped stopped) {
    List<Position> cells = met.cells(stopped);
    // A solve that stops before it reads a design has no blocks to take back. Water is never among
    // these cells, so it is asked about apart from them.
    return !cells.isEmpty() && (find(cells) || met.design != null && takeBack(cells, met.design))
        || met.design != null && drain(met.design);
  }

  /// Takes back the cells of the elements that stand within the structure and have built one of
  /// these. All of an element's cells at once, because the structure may claim a cell beside those
  /// that stopped it, and two formations that claim a cell must give it the same block from before.
  /// True where a cell was not shown before.
  ///
  /// A cell that the structure has no claim on is taken from an element that leaves, and reads as
  /// that element claims it was. A cell that the structure claims, and whose record does not
  /// account for what stands there, was claimed by a take-out that the world does not show: its
  /// plan was not applied, or was rolled back. It reads as the block that the structure claims from
  /// before, so that a structure which builds there lays it again, and one which leaves the cell to
  /// the element lays nothing.
  private boolean takeBack(List<Position> stopped, StructureDesign design) {
    Set<Name> within = design.standingWithin();
    if (within.isEmpty()) {
      return false;
    }
    Set<Name> met =
        problem.builders(stopped).values().stream()
            .map(Builder::element)
            .filter(within::contains)
            .collect(Collectors.toSet());
    if (met.isEmpty()) {
      return false;
    }
    Set<Name> leaving = design.leaving();
    StructureRecord record = StructureRecord.open(problem);
    int before = shown.size();
    for (Name element : within) {
      if (!met.contains(element)) {
        continue;
      }
      Map<Position, BlockState> first = StructureRecord.claimsOf(problem, element);
      List<Position> open =
          first.keySet().stream()
              .filter(at -> !shown.containsKey(at))
              .filter(at ->
                  record.claimedAt(at) == null
                      ? leaving.contains(element)
                      : !record.accountsFor(at))
              .toList();
      if (!open.isEmpty()) {
        Map<Position, Builder> built = problem.builders(open);
        open.stream()
            .filter(at -> left(at, built.get(at), element))
            .forEach(at -> {
              BlockState claimed = record.claimedAt(at);
              shown.put(at, claimed == null ? requireNonNull(first.get(at)) : claimed);
            });
      }
    }
    return shown.size() > before;
  }

  /// Lets running water give way in the cells of a structure that others stand within. After a
  /// take-out that the world does not show, water still runs where the structure's record has its
  /// wall again, and no builder leads from it to the weir. It reads as the block that the structure
  /// claims from before, so the wall is laid over it. All of it gives way at once, as the cells of
  /// an element do. Only water that runs counts: a source may be somebody's. True where a cell was
  /// not shown before.
  private boolean drain(StructureDesign design) {
    if (design.standingWithin().isEmpty()) {
      return false;
    }
    StructureRecord record = StructureRecord.open(problem);
    List<Position> running =
        record.claimedCells().stream()
            .filter(at -> !shown.containsKey(at) && runs(at) && !record.accountsFor(at))
            .toList();
    if (running.isEmpty()) {
      return false;
    }
    List<Position> water = running.stream().filter(wet()).toList();
    water.forEach(at -> shown.put(at, requireNonNull(record.claimedAt(at))));
    return !water.isEmpty();
  }

  private boolean runs(Position at) {
    return StructureBlocks.block(problem.world(), at).filter(StructureRecord::flows).isPresent();
  }

  /// Where a weir of the dam can have let water in: from the dam's water level up the columns of an
  /// opening, which the weir's record may not claim. Water that runs elsewhere in the dam got in
  /// some other way.
  private Predicate<Position> wet() {
    List<Spillway> openings = Spillway.of(problem, problem.element().name(), true);
    OptionalLong level = WeirDam.level(problem, problem.element());
    return at ->
        level.isPresent()
            && at.y() >= level.getAsLong()
            && openings.stream().anyMatch(opening -> opening.takes(at));
  }

  /// Whether the block at a cell is what an element left there: one that it built, or nothing,
  /// where the cell was cleared for it. Anything else is somebody's and stays.
  private boolean left(Position at, @Nullable Builder built, Name element) {
    if (built != null) {
      return built.element().equals(element);
    }
    return StructureBlocks.block(problem.world(), at)
        .filter(there -> StructureChanges.air(there) || there.block().equals("minecraft:water"))
        .isPresent();
  }

  /// Shows what the structure gives way to in place of what is there. A cell that the structure
  /// holds reads as one where a follower built. True where a cell was not shown before.
  boolean giveWay(Map<Position, BlockState> theirs) {
    List<Position> open =
        theirs.keySet().stream().filter(asked::add).sorted(FixtureChanges.ORDER).toList();
    if (open.isEmpty()) {
      return false;
    }
    StructureRecord record = StructureRecord.open(problem);
    List<Position> held = open.stream().filter(at -> record.claimedAt(at) != null).toList();
    Map<Position, BlockState> built = builtWhereBareIsAChange(held);
    open.forEach(at -> {
      BlockState stood = record.claimedAt(at) == null ? theirs.get(at) : built.get(at);
      shown.put(at, stood == null ? bare(at) : stood);
    });
    return true;
  }

  /// Shows each of these cells without the follower's block in it. The ground under a part is read
  /// from the Engine, so that the structure remembers it and gives it back once it moves on. It
  /// remembers the ground of a cell that it holds already, and writes that back only where it reads
  /// something else, so it must not read the Engine's answer there.
  ///
  /// A cell that it holds reads bare wherever its record accounts for that, and otherwise as what
  /// its last solve built there. That solve may never have been built. A record that took its block
  /// for one that stood would find it gone in the next solve, and give up the ground for changed.
  private void showWithout(List<Position> theirs) {
    if (theirs.isEmpty()) {
      return;
    }
    StructureRecord record = StructureRecord.open(problem);
    Map<Boolean, List<Position>> held =
        theirs.stream().collect(Collectors.partitioningBy(at -> record.claimedAt(at) != null));
    Map<Position, BlockState> first =
        requireNonNull(held.get(false)).isEmpty()
            ? Map.of()
            : problem.firstBlocks(requireNonNull(held.get(false)));
    Map<Position, BlockState> built = builtWhereBareIsAChange(requireNonNull(held.get(true)));
    theirs.forEach(at -> {
      BlockState stood = record.claimedAt(at) == null ? first.get(at) : built.get(at);
      // Half of a plant of two blocks is no ground, and its other half may not be asked about.
      shown.put(at, stood == null || TwoBlockPlants.is(stood.block()) ? bare(at) : stood);
    });
  }

  /// What the last solve built in the cells that the record does not take bare.
  private Map<Position, BlockState> builtWhereBareIsAChange(List<Position> claimed) {
    if (claimed.isEmpty()) {
      return Map.of();
    }
    var bare = new HashMap<Position, BlockState>();
    claimed.forEach(at -> bare.put(at, bare(at)));
    StructureRecord record = StructureRecord.open(new Reread(problem, bare));
    return StructureRecord.lastBuilt(
        problem, claimed.stream().filter(at -> !record.accountsFor(at)).toList());
  }

  /// A block that a follower put into water took its place, so the water is still there.
  private BlockState bare(Position at) {
    boolean wet =
        StructureBlocks.block(problem.world(), at)
            .filter(there -> there.property("waterlogged", "false").equals("true"))
            .isPresent();
    return new BlockState(wet ? "minecraft:water" : "minecraft:air", Map.of());
  }

  /// A cell that expects the block that is there, where the solve read a follower's cell without
  /// it.
  SolvedCell guarded(SolvedCell cell) {
    if (cell.expected() == null || !shown.containsKey(cell.at())) {
      return cell;
    }
    BlockState there = StructureBlocks.block(problem.world(), cell.at()).orElseThrow();
    return new SolvedCell(cell.at(), there, cell.part());
  }
}
