package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Formation;
import earthworks.authoring.GroundHistory;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.StoreFile;
import org.assemblyengine.authoring.api.StoreName;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.Fixtures;
import urban_infrastructure.HostSlots;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Wall;
import urban_infrastructure.Weir;

/// The ground that a structure or fixtures have built over, kept in this component's store with
/// Earthworks' `GroundHistory`, and the world as it was before them.
///
/// Every read of a solver goes through [#before], so what is built solves to the same layout as
/// before it was, and a pier or a post may stand where its own old one stands.
///
/// A block of the element's own that has been wetted or dried since counts as unchanged. Where the
/// cell held water or air before the element, it is remembered from then on as what its
/// waterlogging says is there now: a water source, or air. The record [#ofFixtures] also takes a
/// cell of its own that bare water has taken, as where a post was broken and its cell filled. To it
/// a plant that water washes away is as air once water has come to the cell, and is the plant while
/// the cell is dry.
///
/// A cell that the last solve gave ground back in is let go once the world shows that its plan was
/// applied, whatever stands there. Short of that, where water stands in it, one that the history
/// still counts is written again, as one is whose ground water had taken. One that the history has
/// dropped, as after an ordinary restoration, is written again only where the world shows that the
/// plan was not applied.
///
/// A solve of a structure that takes such a dropped cell for itself records the water that stands
/// there. A block that the last solve set into water, over ground that the history counts, is taken
/// as not yet built while the water stands.
final class StructureRecord {
  private static final String FILE = "ground.aeground";

  private static final String WATERLOGGED = "waterlogged";

  /// The member of a part's element that names what it is bound to.
  private static final Name ON = new Name("on");

  static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  private static final BlockState WATER = new BlockState("minecraft:water", Map.of("level", "0"));

  private final Problem problem;

  /// The problem as the history reads it, which for a wall shows the pools that [DugPools] refills.
  private final Problem ground;

  private final List<String> replaceable;
  private final GroundHistory history;

  /// The cells that the last solve wrote, where the plan of that solve is built: one of them at
  /// least shows a block that is not the first one, and none of them still shows the air that was
  /// there. A solve that was never built, over a structure that is or not, leaves this empty.
  private final Set<Position> standing;

  /// The cells outside [#standing] that show the block of a tree as it was before the structure,
  /// and that the structure has built in all the same, as [#builtInPlace] tells.
  private final Set<Position> inPlace;

  /// The block that is captured at each cell of a felled tree that has been emptied since the
  /// structure built in it. The history is shown the block that the last solve set there.
  private final Map<Position, BlockState> emptied = new HashMap<>();

  /// The block that was at a cell before the structure, with its states, at each cell that the last
  /// solve's formation claims. The history gives only the name of such a block.
  private final Map<Position, BlockState> originals = new HashMap<>();

  /// The cells that this solve leaves empty though their block is still owed to them.
  private final Map<Position, BlockState> owed = new HashMap<>();

  /// The captured block at each cell of the element's own that was wetted or dried. The history is
  /// shown the block it recorded there.
  private final Map<Position, BlockState> rewatered;

  /// Whether this is the record [#ofFixtures].
  private final boolean fixtures;

  /// Whether this is the record [#ofTakeOut], which gives ground back where water runs over it.
  private final boolean takesOut;

  /// Whether game water is meant to run through the structure, as [StructureDesign#hasWaterway]
  /// says.
  private final boolean waterway;

  /// The water that took the place of a block, or the air in an opening where a block stood. The
  /// history sees the first block there, but the plan checks what the capture actually shows.
  private final Map<Position, BlockState> filled = new HashMap<>();

  /// The blocks that the history is shown in place of the captured ones. The history reads this as
  /// it goes, so a cell that is taken out reads as captured from then on.
  private final Map<Position, BlockState> shown;

  /// The cells of [#filled] whose ground only the claim remembers, none for fixtures.
  private final Set<Position> recalled = new HashSet<>();

  /// The block at each cell that this solve lets go, though the history's record still holds it.
  /// The history is shown the first block there, and so releases the cell.
  private final Map<Position, BlockState> letGo = new HashMap<>();

  /// The cells that the last solve of fixtures wrote waterlogged, empty where its solved file does
  /// not read.
  private final Optional<Set<Position>> writtenWet;

  /// The cells that the last solve of fixtures set a part in, none where its solved file does not
  /// read. The cells of its runs are not among them.
  private final Set<Position> partCells;

  /// The last solved waterway includes the cells the plan found empty and wrote nothing to.
  private final List<Position> lastWaterway;

  private final Set<Position> clearedNotch = new LinkedHashSet<>();

  /// Whether the claims are of a wall that keeps water out.
  private boolean sealed;

  /// Whether water runs in a cell that a wall keeping water out claims to hold.
  private final boolean unclosed;

  /// The dam that the target names, where it is a weir.
  private final Optional<Name> namedDam;

  /// The cells of a dam's weir that its last solve gives back, though they held no water before it.
  private final Set<Position> givingBack = new LinkedHashSet<>();

  /// The cells this solve writes or removes. Only writes hold the cell for the earthwork.
  private final Map<Position, Boolean> set = new HashMap<>();

  /// The cells that held a half of a plant which this solve or an earlier one gave up.
  private final Set<Position> halvesGivenUp = new HashSet<>();

  /// The cells that this solve writes where the structure has felled the block of a tree.
  private final Set<Position> felledUnder = new HashSet<>();

  /// The water or air that a cell is now remembered to have held before the structure, where the
  /// history's own record still says otherwise.
  private final Map<Position, BlockState> followed = new HashMap<>();

  private StructureRecord(
      Problem problem,
      List<String> replaceable,
      boolean fixtures,
      boolean runs,
      boolean waterway,
      boolean takesOut,
      boolean wall,
      boolean weir) {
    this.problem = problem;
    namedDam = weir ? damOf(problem.element()) : Optional.empty();
    this.replaceable = replaceable;
    this.fixtures = fixtures;
    this.takesOut = takesOut;
    this.waterway = waterway;
    Set<Position> written = claimed(problem, wall);
    Optional<HostSlots> last = lastSolved(problem);
    lastWaterway = last.map(HostSlots::waterway).orElse(List.of());
    Optional<Map<Position, Part>> lastParts =
        fixtures ? last.map(StructureRecord::parts) : Optional.empty();
    writtenWet = lastParts.map(cells -> where(cells, part -> waterlogged(part.content())));
    partCells =
        lastParts
            .map(cells -> where(cells, part -> part.tag().equals(Fixtures.PART_TAG)))
            .orElse(Set.of());
    ground = wall ? DugPools.under(problem) : problem;
    GroundHistory read = history(ground, replaceable);
    rewatered = rewatered(read);
    shown = turned(rewatered);
    List<SolvedCell> lastCells = last.map(HostSlots::cells).orElse(List.of());
    Plan plan = shownOf(lastCells);
    showFirst(read, lastCells, plan);
    showAsRecorded(read);
    unclosed = sealed && written.stream().anyMatch(this::runsOverGround);
    showAirWhereFilledOver(read, written);
    if (!fixtures) {
      showBuiltWhereEmptied(read, written, last);
    }
    if (wall) {
      // Clearing the other half of a plant can also leave an air claim on a wall.
      clearedNotch.removeIf(at -> givenUp(read, at));
      showAirWhereWaterRuns(clearedNotch);
      for (Position at : clearedNotch) {
        // A dry spillway can have taken ground or lake water out before the dam ever wrote there.
        if (!SupportBlocks.AIR.contains(requireNonNull(originals.get(at)).block())) {
          now(at)
              .filter(state -> SupportBlocks.AIR.contains(state.block()))
              .ifPresent(air -> filled.put(at, air));
        }
        if (filled.containsKey(at)) {
          shown.put(at, originals.get(at));
        }
      }
    } else if (runs) {
      showAirWhereWaterRuns(written);
      showAirInOpening(plan);
      showAuthoredWherePartsStand(seen(read), last);
    }
    history = seen(read);
    letGo.forEach((at, there) -> {
      originals.remove(at);
      written.remove(at);
      followed.put(at, there);
    });
    originals.keySet().forEach(this::follow);
    originals.keySet().stream()
        .filter(at -> givenUp(history, at))
        .forEach(at -> {
          giveUp(at);
          written.remove(at);
        });
    if (fixtures) {
      originals.keySet().forEach(this::leaveNoHalfPlant);
    }
    boolean built =
        written.stream().anyMatch(this::changed) && written.stream().noneMatch(this::stillAir);
    standing = built ? written : Set.of();
    inPlace = fixtures ? Set.of() : builtInPlace(last, plan);
  }

  /// Loads the record of the solve's target, or starts an empty one for a structure never solved.
  ///
  /// @throws earthworks.authoring.Refusal when the solved file and the store are not a pair
  static StructureRecord open(Problem problem) {
    return open(problem, List.of());
  }

  /// [#open] for a structure that writes over more than Earthworks' natural ground.
  ///
  /// @param more what it writes over beside it, as [StructureDesign#replaces] gives
  /// @throws earthworks.authoring.Refusal when the solved file and the store are not a pair
  static StructureRecord open(Problem problem, List<String> more) {
    return open(problem, more, false);
  }

  /// Only a wall can close an opening that its own formation marked as cleared.
  static StructureRecord open(Problem problem, List<String> more, boolean wall) {
    var replaceable = new ArrayList<String>(SupportBlocks.WATER);
    replaceable.addAll(more);
    replaceable.add(SupportBlocks.BEDROCK);
    replaceable.addAll(TwoBlockPlants.DRY);
    return new StructureRecord(
        problem, List.copyOf(replaceable), false, false, false, false, wall, false);
  }

  /// The record of a structure that water may run through once it is built, and whose slots parts
  /// may stand in. Water that flows in a cell of its own stops nothing and is as the air it left
  /// there. A block that a bound part built in the waterway is as what the structure set there.
  ///
  /// @param weir whether it is a weir
  /// @throws earthworks.authoring.Refusal when the solved file and the store are not a pair
  static StructureRecord ofRunningWater(
      Problem problem, List<String> more, boolean waterway, boolean weir) {
    return running(problem, more, waterway, false, weir);
  }

  private static StructureRecord running(
      Problem problem, List<String> more, boolean waterway, boolean takesOut, boolean weir) {
    var replaceable = new ArrayList<String>(SupportBlocks.WATER);
    replaceable.addAll(more);
    replaceable.add(SupportBlocks.BEDROCK);
    replaceable.addAll(TwoBlockPlants.DRY);
    return new StructureRecord(
        problem, List.copyOf(replaceable), false, true, waterway, takesOut, false, weir);
  }

  /// The record of a structure that the design takes out. It is that of [#ofRunningWater], so that
  /// water which runs in a cell that the structure kept empty stops nothing, and it gives that cell
  /// back as it was before the structure.
  ///
  /// @param more what the kind writes over beside natural ground, as [StructureDesign#replaces]
  ///   gives
  /// @throws earthworks.authoring.Refusal when the solved file and the store are not a pair
  static StructureRecord ofTakeOut(Problem problem, List<String> more, boolean wall, boolean weir) {
    if (wall) {
      return open(problem, more, true);
    }
    return running(problem, more, false, true, weir);
  }

  /// The record of fixtures, whose parts stand in the place of no water. A part that is broken in
  /// water is put back, so bare water in a cell of its own stops nothing.
  ///
  /// @throws earthworks.authoring.Refusal when the solved file and the store are not a pair
  static StructureRecord ofFixtures(Problem problem) {
    return new StructureRecord(
        problem, List.copyOf(TwoBlockPlants.DRY), true, false, false, false, false, false);
  }

  /// The ground history of any element that this extension solves, in its own store beside its
  /// solved file. A damaged solved file can still be replaced.
  ///
  /// @param replaceable the blocks beyond natural ground that the element may replace
  /// @throws earthworks.authoring.Refusal when the solved file and the store are not a pair
  static GroundHistory history(Problem problem, List<String> replaceable) {
    Element element = problem.element();
    var solved = StructureMembers.SOLVED.name();
    var store = new StoreName(Optional.of(element.name()), FILE);
    boolean damaged = element.has(solved) && !whole(element.dataFile(solved));
    return damaged
        ? GroundHistory.openWithoutDigestCheck(problem, solved, store, replaceable)
        : GroundHistory.open(problem, solved, store, replaceable);
  }

  /// The ground history of another element of this extension, to read what stood where it built.
  /// Empty where it has none that reads. The caller has a solved file, without which Earthworks
  /// takes no store.
  static Optional<GroundHistory> recordOf(Problem problem, Name element) {
    var store = new StoreName(Optional.of(element), FILE);
    if (problem.storeFile(store).isEmpty()) {
      return Optional.empty();
    }
    try {
      // The store belongs to another solved file, so no digest of this one can match it.
      return Optional.of(
          GroundHistory.openWithoutDigestCheck(
              problem, StructureMembers.SOLVED.name(), store, List.of()));
    } catch (Refusal unreadable) {
      return Optional.empty();
    }
  }

  /// The cells that another element of this extension claims, each with the block that it claims as
  /// the one from before it. Read from the record that [#recordOf] gives, since a solve is not
  /// given the formation of an element that the design does not name. Water that runs has taken
  /// cells of an open spillway, so the history reads a world without it. Empty where there is no
  /// record, and where the history stops at a block that somebody changed.
  static Map<Position, BlockState> claimsOf(Problem problem, Name element) {
    var claimed = new TreeMap<Position, BlockState>(FixtureChanges.ORDER);
    if (!problem.element().has(StructureMembers.SOLVED.name())) {
      return claimed;
    }
    Optional<GroundHistory> read = recordOf(Reread.drained(problem), element);
    if (read.isEmpty()) {
      return claimed;
    }
    GroundHistory history = read.get();
    try {
      // A history claims only once it is finished. Nothing is written to this one, which leaves
      // every claim in it.
      history.finish();
    } catch (Refusal changed) {
      return claimed;
    }
    var formation = Formation.builder();
    history.addClaimsTo(formation);
    var payload = new ByteArrayOutputStream();
    try {
      formation.writeTo(payload);
    } catch (IOException impossible) {
      throw new UncheckedIOException("Unable to read the element's claims", impossible);
    }
    for (Formation.Claim claim :
        Formation.decode(ByteBuffer.wrap(payload.toByteArray())).claims()) {
      for (long y = claim.fromY(); y <= claim.toY(); y++) {
        claimed.put(new Position(claim.x(), y, claim.z()), claim.original());
      }
    }
    return claimed;
  }

  /// The claimed cells whose block the history takes for changed as it stands, and would not with
  /// its waterlogging turned over.
  private Map<Position, BlockState> rewatered(GroundHistory read) {
    var doubtful = new LinkedHashMap<Position, BlockState>();
    for (Position at : originals.keySet()) {
      StructureBlocks.block(problem.world(), at)
          .filter(there -> !there.property(WATERLOGGED, "").isEmpty() && !accounts(read, at, there))
          .ifPresent(there -> doubtful.put(at, there));
    }
    if (!doubtful.isEmpty()) {
      GroundHistory other = history(new Reread(ground, turned(doubtful)), replaceable);
      doubtful.entrySet().removeIf(cell -> !accounts(other, cell.getKey(), cell.getValue()));
    }
    return doubtful;
  }

  /// The last solved file, empty where there is none that reads.
  private static Optional<HostSlots> lastSolved(Problem problem) {
    Element element = problem.element();
    var member = StructureMembers.SOLVED.name();
    if (!element.has(member) || !whole(element.dataFile(member))) {
      return Optional.empty();
    }
    try {
      return Optional.of(HostSlots.read(element.dataFile(member)));
    } catch (LoweringRefusal unreadable) {
      return Optional.empty();
    }
  }

  /// The lowest block that a wall had of its own in each column when it was last solved, by the
  /// column at height 0. Its supports are not counted. There is none where the wall has been
  /// changed since, so that it comes out as a fresh one.
  static Map<Position, Long> lowestOfWall(Problem of) {
    var lowest = new HashMap<Position, Long>();
    var wall = PartClasses.tag(PartClasses.WALL);
    lastSolved(of)
        .filter(_ -> solvedAsItIs(of.element()))
        .ifPresent(last ->
            parts(last)
                .forEach((at, part) -> {
                  if (part.tag().equals(wall)) {
                    lowest.merge(new Position(at.x(), 0, at.z()), at.y(), Math::min);
                  }
                }));
    return lowest;
  }

  /// Whether a wall's solved file was made from the element, the type and the carried element as
  /// they are now. The kit is left aside: it says which blocks are laid, not where.
  private static boolean solvedAsItIs(Element wall) {
    try {
      return Solved.sameDesign(
          wall.dataFile(StructureMembers.SOLVED.name()),
          Wall.inputs(wall),
          StructureMembers.KIT.name());
    } catch (LoweringRefusal unreadable) {
      return false;
    }
  }

  /// The block that the last solve built at each of these cells, along its line or by itself. None
  /// where it cleared a cell, gave ground back or set nothing.
  static Map<Position, BlockState> lastBuilt(Problem problem, List<Position> cells) {
    Optional<HostSlots> last = cells.isEmpty() ? Optional.empty() : lastSolved(problem);
    var built = new HashMap<Position, BlockState>();
    if (last.isPresent() && problem.lower(last.get().forms()) instanceof Lowered lowered) {
      for (Position at : cells) {
        LoweredCell cell = lowered.cells().get(at);
        if (cell != null
            && cell.part().filter(part -> !part.role().equals(StructureRoles.GROUND)).isPresent()) {
          built.put(at, cell.state());
        }
      }
    }
    return built;
  }

  /// The claimed cells where the last solve gave ground back and another block stands, though the
  /// world does not show that its plan was applied. A solve that passes such a cell by lets its
  /// ground go.
  List<Position> notGivenBack() {
    List<SolvedCell> last = lastSolved(problem).map(HostSlots::cells).orElse(List.of());
    if (shownOf(last) == Plan.APPLIED) {
      return List.of();
    }
    return last.stream()
        .filter(StructureRecord::givesGround)
        .filter(cell -> originals.containsKey(cell.at()))
        .filter(cell -> !now(cell.at()).equals(Optional.of(requireNonNull(cell.part()).content())))
        .map(SolvedCell::at)
        .toList();
  }

  /// What a solved file sets, by cell.
  private static Map<Position, Part> parts(HostSlots last) {
    var set = new HashMap<Position, Part>();
    for (Form form : last.forms()) {
      if (form instanceof Form.Cells cells) {
        set.putAll(cells.parts());
      }
    }
    return set;
  }

  private static Set<Position> where(Map<Position, Part> cells, Predicate<Part> is) {
    return cells.entrySet().stream()
        .filter(cell -> is.test(cell.getValue()))
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }

  /// Has the history shown its first block at each claimed cell that water has taken, or that is
  /// let go. Water takes a cell of fixtures, one that the last solve set a block into water at, and
  /// one that it gave ground back in where its plan was not applied. A cell that a take-out left to
  /// running water is let go once another element has built there.
  private void showFirst(GroundHistory read, List<SolvedCell> last, Plan plan) {
    Set<Position> gaveBack = gaveBack(last);
    Set<Position> intoWater = setIntoWater(last);
    Set<Position> released = plan == Plan.APPLIED ? released(last, gaveBack) : Set.of();
    for (Position at : originals.keySet()) {
      Optional<BlockState> there = StructureBlocks.block(problem.world(), at);
      if (there.isEmpty()) {
        continue;
      }
      if (released.contains(at)) {
        release(read, at, there.get());
        continue;
      }

      boolean unbuilt = gaveBack.contains(at) && plan == Plan.NOT_APPLIED;
      boolean taken = fixtures || unbuilt || intoWater.contains(at);
      if (!taken || !there.get().block().equals(WATER.block())) {
        continue;
      }
      // No part of fixtures is put into water, so water is never the first block of its cell.
      String first = read.originalBlock(at);
      if (unbuilt && first.equals(WATER.block())) {
        first = recall(at);
      }
      if (!first.equals(WATER.block()) && (fixtures || !StructureWater.washesAway(first))) {
        filled.put(at, there.get());
        shown.put(at, asFirst(read, at, first));
      }
    }
  }

  /// Has the history shown its first block at each claimed cell that a refilled pool makes it stop
  /// at. A record can count on the block that stands there, such as the bed of a pool. A solve that
  /// was dropped can count on the ground under a pool that is still planned and stays dug.
  private void showAsRecorded(GroundHistory read) {
    if (ground == problem) {
      return;
    }
    SnapshotWorld standing = problem.world();
    SnapshotWorld undug = DugPools.beforeAnyPool(problem);
    for (Position at : originals.keySet()) {
      if (stopAt(read, at).isEmpty()) {
        continue;
      }
      String first = read.originalBlock(at);
      Stream.of(standing, undug)
          .flatMap(view -> StructureBlocks.block(view, at).stream())
          .filter(there -> there.block().equals(first))
          .findFirst()
          .ifPresent(there -> shown.put(at, there));
    }
  }

  /// Whether water runs in a claimed cell that held none before. A take-out that was never built
  /// leaves the dam's opening like this, and its claims no longer say that the cells there are
  /// cleared. This reads the captured world: a solve made again may show that water as drained.
  private boolean runsOverGround(Position at) {
    return !requireNonNull(originals.get(at)).block().equals(WATER.block())
        && StructureBlocks.block(Reread.captured(problem), at)
            .filter(StructureRecord::flows)
            .isPresent();
  }

  /// The ground of a cell that the history no longer counts, so that only the claim remembers it. A
  /// structure's cell is recalled. Fixtures lay out on the ground that their plan writes, not on
  /// the water there.
  private String recall(Position at) {
    if (!fixtures) {
      recalled.add(at);
    }
    return requireNonNull(originals.get(at)).block();
  }

  /// Lets a cell go where another block stands in it than the one that it first held.
  private void release(GroundHistory read, Position at, BlockState there) {
    String first = read.originalBlock(at);
    if (!first.equals(there.block())) {
      letGo.put(at, there);
      shown.put(at, asFirst(read, at, first));
    }
  }

  /// The cells that an applied plan lets go: those where it gave ground back, and those that a
  /// take-out left to running water and that another element has built into since.
  private Set<Position> released(List<SolvedCell> last, Set<Position> gaveBack) {
    var released = new HashSet<>(gaveBack);
    if (takesOut) {
      released.addAll(builtOver(last));
    }
    return released;
  }

  /// The cells that water ran in as an element was taken out, so no ground was given back there,
  /// and that another element has built into since.
  private Set<Position> builtOver(List<SolvedCell> last) {
    List<Position> ran =
        last.stream()
            .filter(cell -> cell.part() == null && cell.expected() != null)
            .filter(cell -> flows(requireNonNull(cell.expected())))
            .map(SolvedCell::at)
            .filter(at -> now(at).filter(there -> !fluid(there.block())).isPresent())
            .toList();
    if (ran.isEmpty()) {
      return Set.of();
    }
    return problem.builders(ran).entrySet().stream()
        .filter(built -> !built.getValue().element().equals(problem.element().name()))
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }

  /// The cells where a solved file gives ground back. A cell that it fills with water is none.
  private static Set<Position> gaveBack(List<SolvedCell> last) {
    return last.stream()
        .filter(StructureRecord::givesGround)
        .map(SolvedCell::at)
        .collect(Collectors.toSet());
  }

  private static boolean givesGround(SolvedCell cell) {
    return cell.part() != null
        && cell.part().role().equals(StructureRoles.GROUND)
        && !fluid(cell.part().content().block());
  }

  /// The cells where a solved file sets a block into water, ground among them.
  private static Set<Position> setIntoWater(List<SolvedCell> last) {
    return last.stream()
        .filter(cell -> cell.part() != null && cell.expected() != null)
        .filter(cell -> requireNonNull(cell.expected()).block().equals(WATER.block()))
        .filter(cell -> !fluid(requireNonNull(cell.part()).content().block()))
        .map(SolvedCell::at)
        .collect(Collectors.toSet());
  }

  /// What the world shows of the last solve's plan.
  private enum Plan {
    APPLIED,
    NOT_APPLIED,
    UNKNOWN
  }

  /// What one cell shows of a plan.
  private enum Sign {
    /// A block that the plan takes still stands.
    HELD,
    /// Such a block has given way to the result.
    GONE,
    /// That result is ground of the plan.
    GROUND,
    /// A new part stands.
    PLACED,
    /// A new part's cell is air or holds what was there before the element.
    MISSING
  }

  /// What the world shows of the plan of a solved file. A plan is applied whole, or in part, as `ae
  /// plan --stage` builds it. A block that it takes and that still stands shows that it is not
  /// applied, unless ground of the plan or a new part of it shows too: then it may be built in
  /// part, and nothing is known. With no such block it is applied where a block that it takes has
  /// given way to the result, and a new part stands or none is missing. Else it is not applied
  /// where a new part is missing, none stands and no ground of the plan shows.
  private Plan shownOf(List<SolvedCell> last) {
    var signs = EnumSet.noneOf(Sign.class);
    for (SolvedCell cell : last) {
      StructureBlocks.block(problem.world(), cell.at())
          .ifPresent(there -> addSigns(cell, there.block(), signs));
    }
    boolean placed = signs.contains(Sign.PLACED);
    if (signs.contains(Sign.HELD)) {
      return placed || signs.contains(Sign.GROUND) ? Plan.UNKNOWN : Plan.NOT_APPLIED;
    }
    boolean missing = signs.contains(Sign.MISSING);
    if (signs.contains(Sign.GONE) && (placed || !missing)) {
      return Plan.APPLIED;
    }
    return missing && !placed && !signs.contains(Sign.GROUND) ? Plan.NOT_APPLIED : Plan.UNKNOWN;
  }

  /// Adds what a cell that holds a block shows. Air and water may be what somebody did to the cell
  /// since, so neither counts as a block still held. A plant or snow comes and goes by itself, so
  /// it shows nothing either way.
  private void addSigns(SolvedCell cell, String now, Set<Sign> signs) {
    String planned = cell.part() == null ? AIR.block() : cell.part().content().block();
    BlockState expected = cell.expected();
    if (expected == null) {
      addPartSigns(originals.get(cell.at()), planned, now, signs);
    } else if (!planned.equals(expected.block())) {
      if (now.equals(planned)) {
        if (!byItself(expected.block()) && !byItself(planned)) {
          signs.add(Sign.GONE);
          if (givesGround(cell)) {
            signs.add(Sign.GROUND);
          }
        }
      } else if (now.equals(expected.block()) && !fluid(now) && !byItself(now)) {
        signs.add(Sign.HELD);
      }
    }
  }

  /// Adds what the cell of a new part shows.
  ///
  /// @param first what was there before the element, or null where no claim says
  private static void addPartSigns(
      @Nullable BlockState first, String planned, String now, Set<Sign> signs) {
    boolean asBefore = first != null && first.block().equals(now);
    if (!planned.equals(now)) {
      if (asBefore || now.equals(AIR.block())) {
        signs.add(Sign.MISSING);
      }
    } else if (!asBefore) {
      signs.add(Sign.PLACED);
    }
  }

  /// Whether a block comes and goes by itself, as a plant or snow does.
  private static boolean byItself(String block) {
    return StructureWater.washesAway(block) || TwoBlockPlants.DRY.contains(block);
  }

  /// The first block of a claimed cell with its states, as the last formation claims it where that
  /// still is the block. Air of any kind is known by its name, and a cell that was followed since
  /// has a plant's name alone, to which the half of a tall one is added.
  private BlockState asFirst(GroundHistory read, Position at, String first) {
    BlockState claimed = requireNonNull(originals.get(at));
    if (claimed.block().equals(first)) {
      return claimed;
    }
    if (!TwoBlockPlants.DRY.contains(first)) {
      return new BlockState(first, Map.of());
    }
    var below = new Position(at.x(), at.y() - 1, at.z());
    boolean upper = read.originalBlock(below).equals(first);
    return new BlockState(first, Map.of("half", upper ? "upper" : "lower"));
  }

  /// Whether a history still tracks a cell that holds a block, and finds nothing changed there.
  private static boolean accounts(GroundHistory history, Position at, BlockState there) {
    try {
      // A cell that the history has let go reads as its own first block.
      if (history.originalBlock(at).equals(there.block())) {
        return false;
      }
      history.verifyPredecessor(at);
      return true;
    } catch (Refusal changed) {
      return false;
    }
  }

  /// Each block with its waterlogging turned over.
  private static Map<Position, BlockState> turned(Map<Position, BlockState> blocks) {
    var turned = new HashMap<Position, BlockState>();
    blocks.forEach((at, state) -> {
      var properties = new HashMap<>(state.properties());
      properties.put(WATERLOGGED, Boolean.toString(!waterlogged(state)));
      turned.put(at, new BlockState(state.block(), properties));
    });
    return turned;
  }

  private static boolean waterlogged(BlockState state) {
    return state.property(WATERLOGGED, "false").equals("true");
  }

  /// Settles what a claimed cell that water can take is remembered to have held: what its
  /// waterlogging now says where it was wetted or dried, and otherwise what the last formation
  /// says, which may have followed the water in an earlier solve. A plant is not followed while its
  /// cell is dry, so that it comes back.
  private void follow(Position at) {
    BlockState bare = filled.get(at);
    if (bare != null) {
      followFilled(at, bare);
      return;
    }
    Optional<BlockState> there = StructureBlocks.block(problem.world(), at);
    if (there.isEmpty() || fluid(there.get().block())) {
      return;
    }
    String first = history.originalBlock(at);
    if (!givesWay(first) || there.get().block().equals(first)) {
      return;
    }
    BlockState claimed = requireNonNull(originals.get(at));
    boolean moved = fluid(claimed.block()) && !claimed.block().equals(first);
    if (rewatered.containsKey(at) || asks(at, there.get(), moved)) {
      if (waterlogged(there.get())) {
        followed.put(at, WATER);
      } else if (fluid(first)) {
        followed.put(at, AIR);
      }
    } else if (moved) {
      followed.put(at, claimed);
    }
  }

  /// Follows a claimed cell where water took the place of a block. Water that flows is not there to
  /// give back, and a take-out writes what was there in spite of it. Where the structure has a
  /// waterway, a cell that held a source before it still did: what flows there now is the
  /// structure's own.
  private void followFilled(Position at, BlockState bare) {
    if (givesWay(history.originalBlock(at)) && !(takesOut && flows(bare))) {
      boolean source =
          bare.property("level", "0").equals("0")
              || (waterway || clearedNotch.contains(at)) && WATER.equals(originals.get(at));
      followed.put(at, source ? WATER : AIR);
    }
  }

  /// Whether a block is water that runs from a source, and no source.
  static boolean flows(BlockState state) {
    return state.block().equals(WATER.block()) && !state.property("level", "0").equals("0");
  }

  /// The air that a take-out writes where water runs in a cell that held air before the structure.
  /// The history is shown air there already, so it restores nothing and is told of no write, which
  /// would keep the cell for good.
  private Stream<GroundHistory.Restoration> airWhereWaterRan(GroundHistory.Changes changes) {
    Set<Position> given =
        changes.restorations().stream()
            .map(GroundHistory.Restoration::cell)
            .collect(Collectors.toSet());
    return filled.keySet().stream()
        .filter(at ->
            flows(requireNonNull(filled.get(at))) && !set.containsKey(at) && !given.contains(at))
        .filter(at -> SupportBlocks.AIR.contains(history.originalBlock(at)))
        .map(at -> {
          var air = new BlockState(history.originalBlock(at), Map.of());
          return new GroundHistory.Restoration(at, air, air);
        });
  }

  /// Whether fixtures ask a block for its water though the history accepts it as it is. A post that
  /// is dried again reads as the dry one that stood there before, so a cell that has been followed
  /// is asked. One that is wetted again reads as the wet one of an earlier solve, so is a block
  /// that is wet where the last solve wrote none.
  private boolean asks(Position at, BlockState there, boolean moved) {
    if (!fixtures || there.property(WATERLOGGED, "").isEmpty()) {
      return false;
    }
    return moved || waterlogged(there) && writtenWet.map(wet -> !wet.contains(at)).orElse(false);
  }

  /// Whether a cell that first held a block holds only water or air once water has come to it: it
  /// held one of those, or, to fixtures, a plant that water washes away.
  private boolean givesWay(String first) {
    return fluid(first) || fixtures && StructureWater.washesAway(first);
  }

  /// A plant of two blocks is given back whole or not at all. Where water has taken one half, or a
  /// half is no longer claimed, the other is given back as air.
  private void leaveNoHalfPlant(Position at) {
    String plant = history.originalBlock(at);
    if (!TwoBlockPlants.DRY.contains(plant) || followed.containsKey(at)) {
      return;
    }
    boolean whole =
        Stream.of(at.y() - 1, at.y() + 1)
            .map(y -> new Position(at.x(), y, at.z()))
            .anyMatch(other ->
                originals.containsKey(other)
                    && history.originalBlock(other).equals(plant)
                    && !followed.containsKey(other));
    if (!whole) {
      followed.put(at, AIR);
    }
  }

  /// Whether a cell held a half of a plant that the last solve gave up: the formation claims air
  /// there, the history still names the plant, and the plant no longer stands.
  private boolean givenUp(GroundHistory read, Position at) {
    BlockState claimed = originals.get(at);
    // Fixtures give up no half, and leave air at a lone one for a reason of their own.
    if (fixtures || claimed == null || !claimed.block().equals(AIR.block())) {
      return false;
    }
    return holdsGivenUp(read, at);
  }

  /// Whether a history holds a plant of two blocks as the first block of a cell where it no longer
  /// stands.
  private boolean holdsGivenUp(GroundHistory read, Position at) {
    String first = read.originalBlock(at);
    return TwoBlockPlants.DRY.contains(first)
        && now(at).filter(there -> there.block().equals(first)).isEmpty();
  }

  /// Only a weir declares the member, and asking a kind about one it does not declare fails.
  private static Optional<Name> damOf(Element weir) {
    return weir.has(Weir.DAM.name())
        ? Optional.of(weir.element(Weir.DAM.name()))
        : Optional.empty();
  }

  /// The lake runs through an opening whose take-out was never built. The claim on a cell there has
  /// to stay the block from before, which the dam claims too. A weir that leaves while its dam
  /// stands needs none of this, as the dam fills the opening. A take-out that was built has given
  /// the cells back, and water that runs in them since is no longer the spillway's.
  private void showAirInOpening(Plan plan) {
    if (plan != Plan.APPLIED && !givingBack.isEmpty() && (!takesOut || damGoes())) {
      showAirWhereWaterRuns(givingBack);
    }
  }

  /// Whether the design takes out the dam that a weir names.
  private boolean damGoes() {
    return problem.peers(Wall.KIND).stream()
        .anyMatch(
            wall -> namedDam.filter(wall.name()::equals).isPresent() && TakeOut.removed(wall));
  }

  /// Has the history shown air at each claimed cell that water flows in, unless it is shown the
  /// first block there. In a take-out, a cell that an earlier solve gives back is among them where
  /// a source stood first: the history knows water by its block alone, so it would take the flowing
  /// water for the source and let the cell go before the plan is applied.
  private void showAirWhereWaterRuns(Set<Position> written) {
    var cells = new HashSet<Position>(written);
    originals.forEach((at, first) -> {
      if (takesOut
          && first.block().equals(WATER.block())
          && first.property("level", "0").equals("0")) {
        cells.add(at);
      }
    });
    for (Position at : cells) {
      Optional<BlockState> there =
          StructureBlocks.block(problem.world(), at)
              .filter(block -> block.block().equals(WATER.block()))
              .filter(block -> !block.property("level", "0").equals("0"));
      if (there.isPresent() && !filled.containsKey(at)) {
        filled.put(at, there.get());
        shown.put(at, AIR);
      }
    }
  }

  /// The history as it reads the world with [#shown] in place of the captured blocks.
  private GroundHistory seen(GroundHistory read) {
    return shown.isEmpty() ? read : history(new Reread(ground, shown), replaceable);
  }

  /// Has the history shown what the last solve set at each claimed cell of its waterway, air where
  /// it set nothing, when a part that is bound to the structure built what stands there: the Engine
  /// gave that cell to the part. Which element built a block is known from the receipts of the
  /// applied plans. It is asked only where the history would stop, since a solve records what it
  /// asks about.
  ///
  /// @throws earthworks.authoring.Refusal at any other block that the history would stop at in a
  ///   gate column
  private void showAuthoredWherePartsStand(GroundHistory seen, Optional<HostSlots> last) {
    Map<Position, BlockState> set =
        last.map(solved -> waterway(solved, originals.keySet())).orElse(Map.of());
    var changed = new LinkedHashMap<Position, Refusal>();
    set.keySet().stream()
        .filter(at -> now(at).isPresent())
        .sorted(FixtureChanges.ORDER)
        .forEach(at -> stopAt(seen, at).ifPresent(stop -> changed.put(at, stop)));
    if (changed.isEmpty()) {
      return;
    }
    Map<Position, Builder> built = problem.builders(List.copyOf(changed.keySet()));
    List<Name> bound = built.isEmpty() ? List.of() : problem.namedBy(ON);
    var others = new ArrayList<Position>();
    for (Position at : changed.keySet()) {
      if (built.containsKey(at) && bound.contains(built.get(at).element())) {
        shown.put(at, set.get(at));
      } else if (inGateColumn(last.orElseThrow(), at)) {
        others.add(at);
      }
    }
    if (!others.isEmpty()) {
      throw inGateColumns(
          others,
          requireNonNull(set.get(others.getFirst())),
          requireNonNull(changed.get(others.getFirst())));
    }
  }

  /// Why the history stops at the block that stands at a cell, empty where it does not.
  private static Optional<Refusal> stopAt(GroundHistory history, Position at) {
    try {
      history.verifyPredecessor(at);
      return Optional.empty();
    } catch (Refusal changed) {
      return Optional.of(changed);
    }
  }

  /// The stop at blocks in the gate columns of a lock that are not known to be a part's, which says
  /// how to go on.
  ///
  /// @param cells the cells that hold them, the first of which is told
  /// @param set what the lock set at the first
  /// @param history the stop of the history there, whose subject this one takes
  private Refusal inGateColumns(List<Position> cells, BlockState set, Refusal history) {
    Position first = cells.getFirst();
    String more = cells.size() == 1 ? "" : ", the first of " + cells.size() + " such blocks there,";
    String back =
        set.block().equals(AIR.block()) ? "Clear that cell" : "Put " + set.block() + " back there";
    var stop =
        new Refusal(
            "The lock "
                + problem.element().name().text()
                + " has "
                + now(first).orElseThrow().block()
                + " at "
                + StructureBlocks.told(first)
                + more
                + " in a gate column. It is neither what the lock set there nor known to be built by"
                + " a part that is bound to the lock, so the solve does not write over it. "
                + back
                + (cells.size() == 1 ? "" : ", and do the same at each of the others")
                + ". A part's blocks are known while the part is in the design and the site holds"
                + " the receipt of the plan that placed them. For the blocks of a part that you"
                + " took out of the design, roll that plan back, or restore the lock's blocks by"
                + " hand.",
            StructureBlocks.around(cells));
    history.stopped().stops().getFirst().subject().ifPresent(stop::at);
    return stop;
  }

  /// What a solved file sets at each of these cells that is one of its waterway, air where it sets
  /// nothing there. The waterway is what lies over the floor of a lock and the sills of its gates.
  private static Map<Position, BlockState> waterway(HostSlots last, Set<Position> claimed) {
    Map<Position, Part> parts = parts(last);
    Predicate<Part> bed = part -> part.tag().equals(LockParts.BED_TAG);
    Set<Position> columns =
        where(parts, bed).stream()
            .map(at -> new Position(at.x(), 0, at.z()))
            .collect(Collectors.toSet());
    var set = new LinkedHashMap<Position, BlockState>();
    for (Position at : claimed) {
      Part part = parts.get(at);
      if (columns.contains(new Position(at.x(), 0, at.z())) && (part == null || !bed.test(part))) {
        set.put(at, part == null ? AIR : part.content());
      }
    }
    return set;
  }

  /// Whether a cell is at a place of the solved file's slots or over one.
  private static boolean inGateColumn(HostSlots last, Position at) {
    for (int i = 0; i < last.slots().size(); i++) {
      for (var point : last.points(i)) {
        Position place = point.at();
        if (place.x() == at.x() && place.z() == at.z() && place.y() <= at.y()) {
          return true;
        }
      }
    }
    return false;
  }

  /// Has the history shown the air that it left in a given up half that something else fills now,
  /// such as the ground of an earthwork. It then lets the cell go as half of a plant that it owes,
  /// and leaves what is there alone, where it would otherwise stop at a changed block. What the
  /// history accounts for is shown as it is: what the last solve built there, such as the lining of
  /// a line that was raised, and natural ground over a half that it owes.
  private void showAirWhereFilledOver(GroundHistory read, Set<Position> written) {
    written.stream()
        .filter(at ->
            givenUp(read, at)
                && (givenUp(read, new Position(at.x(), at.y() - 1, at.z()))
                    || givenUp(read, new Position(at.x(), at.y() + 1, at.z()))))
        .filter(at ->
            now(at)
                .filter(there -> !there.block().equals(AIR.block()) && !accounts(read, at, there))
                .isPresent())
        .forEach(at -> shown.put(at, AIR));
  }

  /// Has the history shown what the last solve set at each cell of a felled tree that holds only
  /// air or water now, so that a block of the structure's own that somebody took out is no change
  /// of the ground.
  private void showBuiltWhereEmptied(
      GroundHistory read, Set<Position> written, Optional<HostSlots> last) {
    if (last.isEmpty()) {
      return;
    }
    var cleared = new HashSet<>(last.get().cleared());
    List<Position> gone =
        written.stream()
            .filter(at -> !cleared.contains(at) && !shown.containsKey(at))
            .filter(at -> emptiedTree(read, at))
            .toList();
    // A cell that still shows the air of before tells that the last plan was not built as a whole,
    // and then a cell may be empty because no plan came to it.
    if (gone.isEmpty() || written.stream().anyMatch(at -> airAsBefore(read, at))) {
      return;
    }
    Map<Position, BlockState> set = setBy(last);
    for (Position at : gone) {
      BlockState there = now(at).orElseThrow();
      if (set.containsKey(at) && (AIR.block().equals(there.block()) || waters(last, set, at))) {
        emptied.put(at, there);
        shown.put(at, set.get(at));
      }
    }
  }

  /// Whether the last solve's plan puts water in a cell, so that water there may be its own: in a
  /// waterlogged block, which leaves it behind, or alone.
  private static boolean waters(
      Optional<HostSlots> last, Map<Position, BlockState> set, Position at) {
    return waterlogged(requireNonNull(set.get(at)))
        || last.orElseThrow().cells().stream()
            .anyMatch(cell ->
                cell.at().equals(at)
                    && cell.part() != null
                    && WATER.block().equals(cell.part().content().block()));
  }

  private boolean airAsBefore(GroundHistory read, Position at) {
    return SupportBlocks.AIR.contains(read.originalBlock(at))
        && now(at).filter(there -> SupportBlocks.AIR.contains(there.block())).isPresent();
  }

  /// The blocks that the last solve's plan puts, by cell, those of its sweep among them.
  private Map<Position, BlockState> setBy(Optional<HostSlots> last) {
    var set = new HashMap<Position, BlockState>();
    if (last.isPresent() && problem.lower(last.get().forms()) instanceof Lowered lowered) {
      lowered
          .cells()
          .forEach((at, cell) -> {
            if (cell.part().isPresent()) {
              set.put(at, cell.state());
            }
          });
    }
    return set;
  }

  /// Whether a cell held a block of a tree before the structure and holds only air or water now.
  private boolean emptiedTree(GroundHistory read, Position at) {
    String first = read.originalBlock(at);
    return SupportBlocks.tree(new BlockState(first, Map.of()))
        && now(at)
            .filter(there -> fluid(there.block()) && !there.block().equals(first))
            .isPresent();
  }

  /// The cells of the record that show the block of a tree as it was before the structure, outside
  /// [#standing], and that the structure has built in. The Engine says where the structure's plan
  /// wrote the block. A plan writes nothing where the block that the structure sets is there
  /// already, so such a cell counts only where the last solve can tell that a solve set that very
  /// block there, and the Engine says that a plan wrote a block beside it, or beside another such
  /// cell that touches it. The last solve can tell where its plan was built, in full or in part,
  /// and sets the block there. Where its plan is not built, it can tell where the plan takes the
  /// block out of the cell and sets that very block elsewhere, so that a kit without such logs
  /// never takes one.
  private Set<Position> builtInPlace(Optional<HostSlots> last, Plan plan) {
    List<Position> doubtful =
        originals.keySet().stream()
            .filter(at -> !standing.contains(at) && showsItsTree(at))
            .sorted(FixtureChanges.ORDER)
            .toList();
    // Where no cell shows a change, no plan has written here and there is nothing to ask.
    if (doubtful.isEmpty()
        || originals.keySet().stream().noneMatch(at -> now(at).isPresent() && changed(at))) {
      return Set.of();
    }

    Map<Position, BlockState> kit = setBy(last);
    Map<Position, BlockState> set = plan == Plan.NOT_APPLIED ? Map.of() : kit;
    // Of a plan that is built, no cell holds a block that it takes, or it would not count as built.
    Map<Position, BlockState> taken = takenBy(last);
    taken.values().retainAll(new HashSet<>(kit.values()));
    var silent =
        doubtful.stream()
            .filter(at -> has(set, at) || has(taken, at))
            .collect(Collectors.toCollection(LinkedHashSet::new));
    var asked = new TreeSet<Position>(FixtureChanges.ORDER);
    asked.addAll(doubtful);
    silent.stream()
        .flatMap(at -> beside(at).stream())
        .filter(at -> originals.containsKey(at) && now(at).isPresent() && changed(at))
        .forEach(asked::add);

    Set<Position> wrote = problem.ownBlocks(List.copyOf(asked));
    var found = new LinkedHashSet<Position>();
    doubtful.stream().filter(wrote::contains).forEach(found::add);
    var frontier = new ArrayDeque<Position>(asked.stream().filter(wrote::contains).toList());
    while (!frontier.isEmpty()) {
      for (Position next : beside(frontier.removeFirst())) {
        if (silent.contains(next) && found.add(next)) {
          frontier.add(next);
        }
      }
    }
    return found;
  }

  /// Whether a plan has at a cell the very block that stands there, states and all.
  private boolean has(Map<Position, BlockState> plan, Position at) {
    return plan.containsKey(at) && now(at).filter(plan.get(at)::equals).isPresent();
  }

  /// The blocks that a solved file takes out of their cells and leaves empty.
  private static Map<Position, BlockState> takenBy(Optional<HostSlots> last) {
    var taken = new HashMap<Position, BlockState>();
    last.ifPresent(file ->
        file.cells().stream()
            .filter(cell -> cell.part() == null && cell.expected() != null)
            .forEach(cell -> taken.put(cell.at(), cell.expected())));
    return taken;
  }

  /// Whether a cell holds a block of a tree, and it is the block that was there before.
  private boolean showsItsTree(Position at) {
    return now(at).filter(SupportBlocks::tree).isPresent() && !changed(at);
  }

  private static List<Position> beside(Position at) {
    return List.of(
        new Position(at.x() - 1, at.y(), at.z()),
        new Position(at.x() + 1, at.y(), at.z()),
        new Position(at.x(), at.y() - 1, at.z()),
        new Position(at.x(), at.y() + 1, at.z()),
        new Position(at.x(), at.y(), at.z() - 1),
        new Position(at.x(), at.y(), at.z() + 1));
  }

  /// Remembers a half of a plant as air before the structure, where it gives the plant up to what
  /// an earthwork puts there. The other half is given up with it, since a plant comes back whole or
  /// not at all.
  void giveUp(Position half) {
    followed.put(half, AIR);
    halvesGivenUp.add(half);
  }

  /// Whether a restoration would empty a cell of a given up plant that is empty already. Such a
  /// cell lies wherever the structure stood, outside the box that it declares now, so nothing is
  /// written.
  boolean emptyAlready(GroundHistory.Restoration back) {
    return halvesGivenUp.contains(back.cell())
        && SupportBlocks.AIR.contains(back.original().block())
        && SupportBlocks.AIR.contains(back.predecessor().block());
  }

  private static boolean fluid(String block) {
    return SupportBlocks.AIR.contains(block) || block.equals(WATER.block());
  }

  /// The name of the block that was at a cell before the structure. A recalled cell counts as the
  /// water that stands there, as [#before] reads it.
  private String first(Position at) {
    if (recalled.contains(at)) {
      return WATER.block();
    }

    BlockState now = followed.get(at);
    return now == null ? history.originalBlock(at) : now.block();
  }

  /// Whether the record holds what stood at a cell before the element built there.
  boolean tracks(Position at) {
    return originals.containsKey(at);
  }

  /// Reads the claims of the last solve's formation: keeps the block that each claimed cell had
  /// before the structure, and gives the cells that the solve wrote, which are those held. None
  /// where there is no formation that reads.
  private Set<Position> claimed(Problem of, boolean wall) {
    Element structure = of.element();
    var member = StructureMembers.FORMATION.name();
    if (!structure.has(member)) {
      return Set.of();
    }
    Formation.Decoded last;
    try {
      last = Formation.decode(structure.dataFile(member));
    } catch (IllegalArgumentException damaged) {
      return Set.of();
    }
    var cells = new HashSet<Position>();
    // Only a wall that sealed water could have left an opening for a spillway.
    sealed = wall && last.claims().stream().anyMatch(Formation.Claim::sealing);
    for (Formation.Claim claim : last.claims()) {
      for (long y = claim.fromY(); y <= claim.toY(); y++) {
        var at = new Position(claim.x(), y, claim.z());
        originals.put(at, claim.original());
        if (namedDam.isPresent()
            && claim.holding() == Formation.Holding.GIVING_BACK
            && !claim.original().block().equals(WATER.block())) {
          givingBack.add(at);
        }
        if (sealed && claim.cleared() && !byItself(claim.original().block())) {
          clearedNotch.add(at);
        }
        // A passage already empty before the build gives no evidence of an unfinished plan.
        if (claim.keptOpen() && SupportBlocks.AIR.contains(claim.original().block())) {
          continue;
        }
        if (claim.holding() == Formation.Holding.HELD) {
          cells.add(at);
        }
      }
    }
    return cells;
  }

  /// Whether a solved file ends with the checksum of what is before it, as `SolvedWriter` ends it.
  private static boolean whole(ByteBuffer file) {
    ByteBuffer content = file.slice();
    if (content.remaining() < Integer.BYTES) {
      return false;
    }
    int end = content.limit() - Integer.BYTES;
    var checksum = new CRC32();
    checksum.update(content.slice(0, end));
    return content.getInt(end) == (int) checksum.getValue();
  }

  /// The world as it was before the element: the recorded block where the element has built, and
  /// the captured one everywhere else. A recorded block has its states where the last formation
  /// claims its cell, and is its name alone where not.
  SnapshotWorld before() {
    return new Before(ground.world(), history, problem.bounds(), originals, followed, recalled);
  }

  /// [#before] without the water that has come to stand at a cell of the element's own that was air
  /// or a plant, so that a part may stay where it was placed in the dry. A plant that was there is
  /// washed away, and the cell reads as air.
  SnapshotWorld beforeItsWater() {
    var others = new HashMap<>(followed);
    followed.keySet().stream()
        .filter(this::wetted)
        .forEach(at -> {
          if (fluid(history.originalBlock(at))) {
            others.remove(at);
          } else {
            others.put(at, AIR);
          }
        });
    return new Before(ground.world(), history, problem.bounds(), originals, others, recalled);
  }

  /// Whether water has come to a cell of the element's that was air or a plant before it: into a
  /// block that still stands there, though a solve may have given it back since, or into the place
  /// of one that was broken. A cell that is let go is no longer the element's.
  boolean wetted(Position at) {
    return originals.containsKey(at) && WATER.equals(followed.get(at));
  }

  /// The block that stands at a cell now, empty when the snapshot does not hold it.
  Optional<BlockState> now(Position at) {
    return StructureBlocks.block(problem.world(), at);
  }

  /// The states of the block that was at a cell before the structure, empty where only its name is
  /// known.
  Optional<BlockState> original(Position at) {
    return Optional.ofNullable(followed.get(at))
        .or(() ->
            Optional.ofNullable(originals.get(at))
                .filter(state -> state.block().equals(first(at))));
  }

  /// Whether a part of fixtures, and not only a run, was in a cell as the last solve set it.
  boolean hadPart(Position at) {
    return partCells.contains(at);
  }

  /// Whether the history takes what a claimed cell holds for its own doing, so that no solve stops
  /// there for a block that somebody changed.
  boolean accountsFor(Position at) {
    try {
      history.verifyPredecessor(at);
      return true;
    } catch (Refusal changed) {
      return false;
    }
  }

  /// The cells that the structure claims.
  Set<Position> claimedCells() {
    return Collections.unmodifiableSet(originals.keySet());
  }

  /// The block that the last formation claims as the one before the element at a cell that it
  /// claims.
  @Nullable BlockState claimedAt(Position at) {
    return originals.get(at);
  }

  /// A stream runs back into an opening on its own. Both the notch and the history giving back the
  /// earlier dam block must name air there, as the spillway does.
  BlockState notchOriginal(Position at) {
    BlockState first = originals.get(at);
    if (first == null) {
      first = now(at).orElse(AIR);
    }
    if (flows(first)) {
      followed.put(at, AIR);
      return AIR;
    }
    return first;
  }

  /// Whether this is the very block, states and all, that the cell held before the structure.
  boolean heldBefore(Position at, BlockState there) {
    return there.equals(originals.get(at));
  }

  /// Whether a cell holds a block that the history knows the element to have written.
  boolean wrote(Position at) {
    return originals.containsKey(at)
        && now(at).filter(there -> changed(at) && accounts(history, at, there)).isPresent();
  }

  /// The cells, among those of the last formation and these, that hold a block which a solve cannot
  /// take: one that the history does not account for, or a built one in a cell of no formation.
  List<Position> foreign(List<Position> used, NaturalGround ground) {
    return Stream.concat(
            originals.keySet().stream(), used.stream().filter(at -> !originals.containsKey(at)))
        .filter(at -> now(at).filter(there -> foreign(at, there, ground)).isPresent())
        .toList();
  }

  private boolean foreign(Position at, BlockState there, NaturalGround ground) {
    if (there.block().equals(AIR.block()) || fluid(there.block())) {
      return false;
    }
    if (originals.containsKey(at)) {
      // The claim's first block and not the history's, which takes any block for the first one in a
      // cell that it has let go.
      return !originals.get(at).block().equals(there.block()) && !accounts(history, at, there);
    }
    return ground.kindOf(there) == NaturalGround.Kind.NONE;
  }

  /// Whether the block at a captured cell is the element's: one that was not there before it, or
  /// part of a tree in a cell that it has built. A log of a kit, where a log of its kind was
  /// felled, reads as the first block.
  boolean owns(Position at) {
    if (changed(at)) {
      return true;
    }
    return built(at)
        && StructureBlocks.block(problem.world(), at).filter(SupportBlocks::tree).isPresent();
  }

  /// Whether the element has built in a cell that it wrote.
  private boolean built(Position at) {
    return standing.contains(at) || inPlace.contains(at);
  }

  /// Whether the structure has felled the tree that a block at a cell was part of: it has built in
  /// the cell, or the cell no longer shows the block. A tree that still stands is as it was.
  boolean felled(Position at, BlockState original) {
    return SupportBlocks.tree(original) && (built(at) || changed(at));
  }

  /// The cells where the structure built a block of a tree as a log of its kit, where one of that
  /// kind was felled, and that it no longer sets. They show what was there before, so the history
  /// lets them go and gives nothing back there.
  List<Position> leftOfItsOwn(Set<Position> set) {
    return Stream.concat(standing.stream(), inPlace.stream())
        .filter(at -> !set.contains(at) && owns(at) && !changed(at))
        .toList();
  }

  /// Whether a cell still shows the air that was there before the element.
  private boolean stillAir(Position at) {
    return StructureBlocks.block(problem.world(), at)
            .filter(there -> SupportBlocks.AIR.contains(there.block()))
            .isPresent()
        && !changed(at);
  }

  /// Whether the block at a cell is not the one that was there before the element. A cell outside
  /// the capture shows no change.
  private boolean changed(Position at) {
    String now;
    try {
      now =
          problem
              .world()
              .block(Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z()));
    } catch (IllegalStateException uncaptured) {
      return false;
    }
    return !now.equals(first(at));
  }

  /// Records a block that the element writes.
  ///
  /// @throws earthworks.authoring.Refusal when the cell may not be written
  void write(Position at, BlockState state) {
    if (clearedNotch.contains(at) && now(at).filter(StructureWater::source).isPresent()) {
      throw new Refusal(
              "The dam's opening has changed. A water source stands at "
                  + StructureBlocks.told(at)
                  + ". Remove the source before closing the opening.",
              new Box(at, at))
          .at(new StopSubject(problem.element().name(), StructureMembers.PATH.name()));
    }
    if ((unclosed || !clearedNotch.isEmpty())
        && !originals.containsKey(at)
        && now(at).filter(StructureRecord::flows).isPresent()) {
      throw new Refusal(
              "The dam would build over running water outside its previous opening. Close the opening"
                  + " first, apply the plan, then change the dam.",
              new Box(at, at))
          .at(new StopSubject(problem.element().name(), StructureMembers.PATH.name()));
    }
    set.put(at, true);
    // Shown the ground, the history would take the water still here at the next solve for a change.
    // While water runs here it keeps being shown the ground, or it would record the water as the
    // block from before and no take-out could give that back.
    if (recalled.contains(at) && now(at).filter(StructureRecord::flows).isEmpty()) {
      shown.remove(at);
      filled.remove(at);
    }
    history.write(at, state);
    if (felled(at, new BlockState(first(at), Map.of()))) {
      felledUnder.add(at);
    }
  }

  /// Whether this solve holds the cell, including a write of air.
  boolean holds(Position at) {
    return set.getOrDefault(at, false);
  }

  /// Tells the record that the plan clears a cell, which it does not give back.
  void remove(Position at) {
    set.putIfAbsent(at, false);
    history.noteRemoval(at);
  }

  /// Tells the record that the plan leaves a cell empty though the block that was there is still
  /// owed to it, as with a cell of a felled tree.
  void owe(Position at, BlockState original) {
    owed.put(at, original);
  }

  /// Ends the record of this solve, with what the plan has to give back.
  ///
  /// @throws earthworks.authoring.Refusal when a cell to give back changed since the last solve
  GroundHistory.Changes finish() {
    return finish(_ -> false, _ -> false, _ -> false);
  }

  /// A channel that takes over a cell needs the structure to release it in this plan.
  GroundHistory.Changes finish(
      Predicate<Position> takenByChannel,
      Predicate<Position> dugChannelSource,
      Predicate<Position> beyondChannelBank) {
    List<GroundHistory.Restoration> sunk =
        writeGroundThatWaterTook(takenByChannel, dugChannelSource, beyondChannelBank);
    GroundHistory.Changes changes = history.finish();
    Stream<GroundHistory.Restoration> ran = takesOut ? airWhereWaterRan(changes) : Stream.of();
    return new GroundHistory.Changes(
        Stream.concat(Stream.concat(changes.restorations().stream(), sunk.stream()), ran)
            .map(back ->
                new GroundHistory.Restoration(
                    back.cell(),
                    captured(back.cell(), back.predecessor()),
                    followed.getOrDefault(back.cell(), back.original())))
            .toList(),
        changes.sourceGuards().stream()
            .map(guard ->
                new GroundHistory.SourceGuard(
                    guard.cell(), captured(guard.cell(), guard.predecessor())))
            .toList());
  }

  /// The history sees the ground in place of flowing water, so it would take the cell for restored
  /// already. Over a source the earthwork cannot write over running water. Clear it first, keeping
  /// the original for the next solve. A raise that puts a source here needs the cell now.
  private List<GroundHistory.Restoration> writeGroundThatWaterTook(
      Predicate<Position> takenByChannel,
      Predicate<Position> dugChannelSource,
      Predicate<Position> beyondChannelBank) {
    Set<Position> path = new HashSet<>(lastWaterway);
    Set<Position> fall = fallingOverFormerSource(path, dugChannelSource, beyondChannelBank);
    var restorations = new ArrayList<GroundHistory.Restoration>();
    for (Position at : filled.keySet()) {
      if (clearedNotch.contains(at) || set.containsKey(at)) {
        continue;
      }
      BlockState first = originals.get(at);
      Position below = new Position(at.x(), at.y() - 1, at.z());
      boolean defer =
          fall.contains(at)
              || path.contains(at) && overSource(at, below) && !takenByChannel.test(at);
      if (givesWay(history.originalBlock(at))) {
        // A dug channel may have left air here, or a source before it was lowered again.
        if (!defer
            || !(AIR.equals(first) || WATER.equals(first))
            || !dugChannelSource.test(below)) {
          continue;
        }
      }
      BlockState back = defer ? AIR : first;
      if (defer) {
        write(at, AIR);
      } else {
        history.write(at, back);
      }
      restorations.add(new GroundHistory.Restoration(at, back, back));
    }
    return List.copyOf(restorations);
  }

  /// The old fall can remember a source of the raised channel under several cells of ground. Giving
  /// the ground back first would leave blocks of the weir over the cell the earthwork lines next.
  /// Clear the connected fall with the former source, stopping at its first break.
  private Set<Position> fallingOverFormerSource(
      Set<Position> path,
      Predicate<Position> dugChannelSource,
      Predicate<Position> beyondChannelBank) {
    if (!takesOut) {
      return Set.of();
    }
    var fall = new HashSet<Position>();
    for (Position at : lastWaterway) {
      if (!WATER.equals(originals.get(at)) || !filled.containsKey(at)) {
        continue;
      }
      Position below = new Position(at.x(), at.y() - 1, at.z());
      if (!overSource(at, below) || !dugChannelSource.test(below) || !beyondChannelBank.test(at)) {
        continue;
      }
      Position next = new Position(at.x(), at.y() + 1, at.z());
      while (path.contains(next) && filled.containsKey(next) && flows(filled.get(next))) {
        fall.add(next);
        next = new Position(next.x(), next.y() + 1, next.z());
      }
    }
    return fall;
  }

  /// A former waterway cell of running water just over a source of the canal, as at the end of a
  /// weir's floor. A source that the structure itself holds, as in a lock, goes with it.
  private boolean overSource(Position at, Position below) {
    return AIR.equals(shown.get(at))
        && flows(requireNonNull(filled.get(at)))
        && !originals.containsKey(below)
        && now(below).filter(StructureWater::source).isPresent();
  }

  /// The captured block at a cell, where the history was shown another.
  private BlockState captured(Position at, BlockState seen) {
    BlockState real = emptied.getOrDefault(at, rewatered.getOrDefault(at, seen));
    return letGo.getOrDefault(at, filled.getOrDefault(at, real));
  }

  /// Claims every cell the record holds, for an earthwork that fits the element.
  void claim(Formation.Builder formation) {
    claim(formation, Optional.empty(), _ -> false);
  }

  /// [#claim], with the first blocks that a structure tells where its record does not hold them.
  ///
  /// @param told gives the first block to name at each cell, from what the record would name
  /// @param owes picks the cells to claim as owed, which gives way to any other structure that
  ///   holds the cell or gives it back
  void claim(
      Formation.Builder formation,
      Optional<UnaryOperator<Map<Position, BlockState>>> told,
      Predicate<Position> owes) {
    felledUnder.removeAll(sharedWithHost());
    if (followed.isEmpty() && felledUnder.isEmpty() && told.isEmpty()) {
      history.addClaimsTo(formation);
    } else {
      claimAsItCounts(formation, told.orElse(UnaryOperator.identity()), owes);
    }
    giveBackWaterway(formation);
    // Owing a cell counts over giving it back, so an earthwork that saved the block puts it back
    // itself instead of leaving it to the element.
    owed.forEach((at, original) -> {
      int y = Math.toIntExact(at.y());
      formation.owe(Math.toIntExact(at.x()), Math.toIntExact(at.z()), y, y, original);
    });
  }

  /// The history releases a cell that was air before the structure and sees air there again. Where
  /// it sees air in place of flowing water, the earthwork still needs that original.
  private void giveBackWaterway(Formation.Builder formation) {
    for (Position at : lastWaterway) {
      BlockState first = originals.get(at);
      if (holds(at) || first == null || !SupportBlocks.AIR.contains(first.block())) {
        continue;
      }
      if (now(at).filter(StructureRecord::flows).isPresent()) {
        int y = Math.toIntExact(at.y());
        formation.giveBack(Math.toIntExact(at.x()), Math.toIntExact(at.z()), y, y, first);
      }
    }
  }

  /// A change can cover the old edge with a new wall. Check the whole former path before the
  /// earthwork sees the cells that the weir gives back.
  void checkSpread(Set<Position> open) {
    if (open.containsAll(lastWaterway)) {
      return;
    }
    var path = new HashSet<>(lastWaterway);
    var spread = new LinkedHashSet<Position>();
    for (Position at : lastWaterway) {
      var water = now(at).filter(StructureRecord::flows);
      if (water.isEmpty()) {
        continue;
      }
      int from = level(water.get());
      for (Position other : beside(at)) {
        if (path.contains(other) || originals.containsKey(other) || spread.contains(other)) {
          continue;
        }
        var wet = now(other).filter(StructureRecord::flows);
        if (wet.isPresent()
            && feeds(at, from, other, level(wet.get()))
            && !fedOutside(other, level(wet.get()), path)) {
          spread.add(other);
        }
      }
    }
    if (!spread.isEmpty()) {
      Position first = spread.getFirst();
      throw new Refusal(
              "Water runs beside the waterway of "
                  + problem.element().name().text()
                  + " in "
                  + spread.size()
                  + (spread.size() == 1 ? " cell" : " cells")
                  + ", first at ["
                  + first.x()
                  + ", "
                  + first.y()
                  + ", "
                  + first.z()
                  + "]. Close the gap in the world, wait until the water has drained, capture again"
                  + " and solve again.",
              new Box(first, first))
          .at(new StopSubject(problem.element().name(), StructureMembers.SOLVED.name()));
    }
  }

  private static int level(BlockState water) {
    return Integer.parseInt(water.property("level", "0"));
  }

  /// Water falls at level 8 and starts again at level 1 where it runs out across a floor.
  private static boolean feeds(Position from, int level, Position into, int next) {
    return into.y() == from.y() - 1 && next >= 8
        || into.y() == from.y() && next == (level >= 8 ? 1 : level + 1) && next < 8;
  }

  /// The river may flow beside the weir or meet it at the foot of the fall.
  private boolean fedOutside(Position at, int level, Set<Position> path) {
    for (Position other : beside(at)) {
      if (!path.contains(other)
          && now(other)
              .filter(state -> StructureWater.source(state) || flows(state) && level(state) < level)
              .isPresent()) {
        return true;
      }
    }
    return false;
  }

  /// The cells of [#felledUnder] that are part of a tree of which the host of a carried deck claims
  /// a block, as where its deck takes a leaf and the pier under it the trunk. The host claims the
  /// block that was there, so the structure does too: an earthwork that saw the leaves claimed and
  /// the trunk as air would take them for a crown without a tree.
  private Set<Position> sharedWithHost() {
    var frontier = new ArrayDeque<Position>();
    if (!felledUnder.isEmpty()) {
      HostBlocks.formation(problem).map(Formation.Decoded::claims).orElse(List.of()).stream()
          .filter(claim -> SupportBlocks.tree(claim.original()))
          .forEach(claim -> {
            for (long y = claim.fromY(); y <= claim.toY(); y++) {
              frontier.add(new Position(claim.x(), y, claim.z()));
            }
          });
    }

    var shared = new HashSet<Position>();
    while (!frontier.isEmpty()) {
      Position from = frontier.removeFirst();
      for (long x = -1; x <= 1; x++) {
        for (long y = -1; y <= 1; y++) {
          for (long z = -1; z <= 1; z++) {
            var next = new Position(from.x() + x, from.y() + y, from.z() + z);
            if (felledUnder.contains(next) && shared.add(next)) {
              frontier.add(next);
            }
          }
        }
      }
    }
    return shared;
  }

  /// Claims the history's cells with [what each counts as][#countedAs] in place of its own block. A
  /// formation takes one original for a cell, so the history's claims are gathered and then
  /// declared again.
  private void claimAsItCounts(
      Formation.Builder formation,
      UnaryOperator<Map<Position, BlockState>> told,
      Predicate<Position> owes) {
    var gathered = Formation.builder();
    history.addClaimsTo(gathered);
    var claimed = new HashSet<Position>();
    var bytes = new ByteArrayOutputStream();
    try {
      gathered.writeTo(bytes);
    } catch (IOException impossible) {
      throw new UncheckedIOException(impossible);
    }
    List<Formation.Claim> claims = Formation.decode(ByteBuffer.wrap(bytes.toByteArray())).claims();
    var counted = new LinkedHashMap<Position, BlockState>();
    for (Formation.Claim claim : claims) {
      for (int y = claim.fromY(); y <= claim.toY(); y++) {
        var at = new Position(claim.x(), y, claim.z());
        claimed.add(at);
        counted.put(at, countedAs(at, claim.original()));
      }
    }
    Map<Position, BlockState> named = told.apply(counted);
    for (Formation.Claim claim : claims) {
      for (int y = claim.fromY(); y <= claim.toY(); y++) {
        var at = new Position(claim.x(), y, claim.z());
        BlockState original = named.get(at);
        switch (owes.test(at) ? Formation.Holding.OWED : claim.holding()) {
          case HELD -> {
            if (claim.cleared()) {
              formation.clear(claim.x(), claim.z(), y, y, original);
            } else {
              formation.hold(claim.x(), claim.z(), y, y, original);
            }
          }
          case GIVING_BACK -> formation.giveBack(claim.x(), claim.z(), y, y, original);
          case OWED -> formation.owe(claim.x(), claim.z(), y, y, original);
        }
      }
    }
    oweGivenUp(formation, claimed);
  }

  /// Claims each given up half that the history holds as a plant but claims no longer, since ground
  /// fills it. Without a claim the next solve would take it for a plant again, and put back one
  /// half once the ground has gone.
  private void oweGivenUp(Formation.Builder formation, Set<Position> claimed) {
    halvesGivenUp.stream()
        .filter(at -> !claimed.contains(at) && holdsGivenUp(history, at))
        .sorted(FixtureChanges.ORDER)
        .forEach(at -> {
          int y = Math.toIntExact(at.y());
          formation.owe(Math.toIntExact(at.x()), Math.toIntExact(at.z()), y, y, AIR);
        });
  }

  /// What a claim names as the first block of a cell: the followed water or air, air where a tree
  /// was felled, and else the block of the history's claim.
  ///
  /// An earthwork saves what the claim names when it starts to track a cell, and puts that back
  /// once the structure leaves. One that is added after the tree has gone did not fell it, so it
  /// must not save its log and put the trunk back without the leaves. One that felled the tree
  /// keeps the log that it saved then. A waterlogged leaf keeps its claim, since the next solve
  /// reads the water of the cell from it.
  private BlockState countedAs(Position at, BlockState original) {
    BlockState now = followed.getOrDefault(at, original);
    return felledUnder.contains(at) && !waterlogged(now) ? AIR : now;
  }

  /// The store file that goes with a solved file.
  StoreFile encode(ByteBuffer solved) {
    return history.encode(solved);
  }

  /// The world of [#before].
  private record Before(
      SnapshotWorld now,
      GroundHistory history,
      Box site,
      Map<Position, BlockState> originals,
      Map<Position, BlockState> followed,
      Set<Position> recalled)
      implements SnapshotWorld {
    @Override
    public String block(int x, int y, int z) {
      return blockState(x, y, z).block();
    }

    @Override
    public BlockState blockState(int x, int y, int z) {
      // Read first, so that a cell that was not captured fails as it does without a record.
      BlockState captured = now.blockState(x, y, z);
      if (y < site.min().y() || y > site.max().y()) {
        return captured;
      }
      var at = new Position(x, y, z);
      // Only the history is shown the ground of these, so that a layout reads what stands there.
      if (recalled.contains(at)) {
        return captured;
      }
      BlockState water = followed.get(at);
      if (water != null) {
        return water;
      }
      String original = history.originalBlock(at);
      if (original.equals(captured.block())) {
        return captured;
      }
      BlockState recorded = originals.get(at);
      return recorded != null && recorded.block().equals(original)
          ? recorded
          : new BlockState(original, Map.of());
    }

    @Override
    public boolean hasBlockEntity(int x, int y, int z) {
      return now.hasBlockEntity(x, y, z);
    }

    @Override
    public String biome(int x, int y, int z) {
      return now.biome(x, y, z);
    }
  }
}
