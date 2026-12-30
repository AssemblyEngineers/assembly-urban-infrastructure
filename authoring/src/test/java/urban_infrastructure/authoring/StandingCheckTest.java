package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Bridge;
import urban_infrastructure.Conduit;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Wall;

class StandingCheckTest {
  private static final Position FIRST = new Position(1, 0, 0);
  private static final Position SECOND = new Position(2, 0, 0);
  private static final String AIR = "minecraft:air";
  private static final String DIRT = "minecraft:dirt";
  private static final String STONE = "minecraft:stone";
  private static final String COBBLE = "minecraft:cobblestone";
  private static final String OTHER = "minecraft:gold_block";
  private static final String BY_HAND = "minecraft:spruce_planks";

  @Test
  void aBlockThatWasThereBeforeSaysNothing() {
    // The first cell was stone and is stone still; only the second one was changed.
    var judged =
        judge(
            Map.of(FIRST, Set.of(STONE), SECOND, Set.of(COBBLE)),
            Map.of(FIRST, STONE, SECOND, AIR),
            Map.of(FIRST, STONE, SECOND, AIR));

    assertEquals(StandingCheck.Verdict.GONE, judged.verdict());
    assertEquals(List.of(SECOND), judged.changed());
  }

  @Test
  void oneBlockLeftKeepsItStanding() {
    var judged = judge(both(COBBLE), each(DIRT), Map.of(FIRST, AIR, SECOND, COBBLE));

    assertEquals(StandingCheck.Verdict.STANDS, judged.verdict());
  }

  @Test
  void withNoBlockLeftItIsGone() {
    var judged = judge(both(COBBLE), each(DIRT), Map.of(FIRST, AIR, SECOND, STONE));

    assertEquals(StandingCheck.Verdict.GONE, judged.verdict());
    assertEquals(2, judged.changed().size());
  }

  @Test
  void aBlockThatWouldBeTakenAwayKeepsItStanding() {
    var judged =
        judge(Map.of(FIRST, Set.of(STONE, COBBLE)), Map.of(FIRST, DIRT), Map.of(FIRST, STONE));

    assertEquals(StandingCheck.Verdict.STANDS, judged.verdict());
  }

  @Test
  void aCellOutsideTheCaptureLeavesItUnseen() {
    // Neither a cleared cell nor a standing one inside the capture tells what stands outside it.
    for (String inside : List.of(AIR, COBBLE)) {
      var judged = judge(both(COBBLE), each(DIRT), Map.of(FIRST, inside));

      assertEquals(StandingCheck.Verdict.UNSEEN, judged.verdict(), inside);
    }
  }

  @Test
  void clearedCellsCannotShowThatItStands() {
    var judged = judge(both(AIR), each(DIRT), each(DIRT));

    assertEquals(StandingCheck.Verdict.UNTOLD, judged.verdict());
    assertEquals(List.of(), judged.changed());
  }

  @Test
  void aCellThatTheRecordDoesNotHoldSaysNothing() {
    var judged = judge(both(COBBLE), Map.of(), each(AIR));

    assertEquals(StandingCheck.Verdict.UNTOLD, judged.verdict());
  }

  @Test
  void anotherElementInAChangedCellKeepsTheStop() {
    BridgeSite site = wall();
    List<Position> built =
        DroppedRecordTest.build(Wall.KIND, site, Wall::inputs, WallStructure::read);
    Position taken =
        built.stream()
            .filter(at -> at.y() > 40 && !site.now(at).block().equals(AIR))
            .findFirst()
            .orElseThrow();
    built.forEach(at -> site.put(at, new BlockState(AIR, Map.of())));
    site.put(taken, new BlockState("minecraft:gold_block", Map.of()));
    site.builders.put(taken, new Builder(new Name("posts"), false));

    var kept = (Stopped) DroppedRecordTest.solve(Wall.KIND, site, WallStructure::read).get();

    assertFalse(kept.summary().contains(" was dropped, "), kept.summary());

    // The other element is rolled back. A cell that the Engine gives to the wall itself does not
    // keep the stop.
    site.put(taken, new BlockState(AIR, Map.of()));
    site.builders.put(taken, new Builder(site.problem().element().name(), false));

    var after = DroppedRecordTest.solve(Wall.KIND, site, WallStructure::read).get().toString();

    assertTrue(after.contains(" was dropped, "), after);
  }

  /// Kit A is built. Solves with two other kits are taken and not planned, so the last solved file
  /// names none of the blocks that stand, and the Engine names none while a receipt is open. The
  /// history still accounts for them.
  @Test
  void theHistoryKeepsTheStopAfterTwoKitsThatWereNotPlanned() {
    BridgeSite site = wall();
    List<Position> built = blocks(site);
    for (String block : List.of("test:second", "test:third")) {
      site.relaid = lowered -> BridgeRecordTest.of(lowered, new BlockState(block, Map.of()));
      DroppedRecordTest.accept(Wall.KIND, site, Wall::inputs, WallStructure::read);
    }
    assertTrue(built.stream().noneMatch(at -> site.now(at).block().startsWith("test:third")));
    site.receipts = false;
    assertAccounted(true, site, built);
    var unchanged = DroppedRecordTest.solve(Wall.KIND, site, WallStructure::read).get();
    assertTrue(unchanged instanceof Solution, unchanged.toString());

    site.put(built.getFirst(), new BlockState(BY_HAND, Map.of()));
    var kept = (Stopped) DroppedRecordTest.solve(Wall.KIND, site, WallStructure::read).get();

    assertFalse(kept.summary().contains(" was dropped, "), kept.summary());
  }

  @Test
  void blocksThatTheHistoryDoesNotAccountForDoNotKeepTheStop() {
    BridgeSite site = wall();
    List<Position> built = blocks(site);
    built.forEach(at -> site.put(at, new BlockState(BY_HAND, Map.of())));
    site.receipts = false;
    assertAccounted(false, site, built);

    var after = DroppedRecordTest.solve(Wall.KIND, site, WallStructure::read).get().toString();

    assertTrue(after.contains(" was dropped, "), after);
  }

  /// A solve reads the same history before it can stop at the record, so only a solver of the test
  /// reaches a history that does not read.
  @Test
  void aHistoryThatCannotBeReadKeepsTheStop() {
    BridgeSite site = wall();
    List<Position> built = blocks(site);
    built.forEach(at -> site.put(at, new BlockState(BY_HAND, Map.of())));
    site.receipts = false;
    var stop = recordStop(site, built.getFirst());

    assertEquals(2, solves(site, stop));
    site.stores.clear();
    assertEquals(1, solves(site, stop));
  }

  @Test
  void aStopThatIsNotOfTheRecordDropsNothing() {
    BridgeSite site = wall();
    List<Position> built = blocks(site);
    built.forEach(at -> site.put(at, new BlockState(BY_HAND, Map.of())));
    site.receipts = false;
    Stop record = recordStop(site, built.getFirst()).stops().getFirst();
    var width = new Stop("The width does not fit.", record.box(), Optional.empty());

    assertEquals(1, solves(site, new Stopped(width.reason(), List.of(width))));
  }

  /// Water stands where the structure cleared a cell and where water was poured into it alike.
  @Test
  void waterThatThePlanWroteShowsNothing() {
    BridgeSite site = wall();
    List<Position> built = blocks(site);
    built.forEach(at -> site.put(at, new BlockState(BY_HAND, Map.of())));
    site.wroteAs(built.getFirst(), new BlockState("minecraft:water", Map.of()));

    var after = DroppedRecordTest.solve(Wall.KIND, site, WallStructure::read).get().toString();

    assertFalse(site.askedOwn.isEmpty());
    assertTrue(after.contains(" was dropped, "), after);
  }

  /// The last solve clears the cell, so it is none of those that the structure changed. A plan of
  /// an earlier solve wrote a block there, and only the Engine still knows it.
  @Test
  void theEngineIsAskedAboutEveryRecordedCell() {
    BridgeSite site = conduit();
    List<Position> built =
        DroppedRecordTest.build(Conduit.KIND, site, Conduit::inputs, ConduitStructure::read);
    Position cleared =
        built.stream().filter(at -> site.now(at).block().equals(AIR)).findFirst().orElseThrow();
    built.stream()
        .filter(at -> !site.now(at).block().equals(AIR))
        .forEach(at -> site.put(at, new BlockState(BY_HAND, Map.of())));
    site.wroteAs(cleared, new BlockState(OTHER, Map.of()));

    var kept = (Stopped) DroppedRecordTest.solve(Conduit.KIND, site, ConduitStructure::read).get();

    assertFalse(kept.summary().contains(" was dropped, "), kept.summary());
  }

  /// A solve of a moved bridge fills cells that it leaves in water. That is ground given back, so
  /// the water there is not the bridge standing.
  @Test
  void waterThatIsGivenBackIsNotTheStructures() {
    BridgeSite site = BridgeRecordTest.movedInRisenWater();
    Solved moved = site.accept(site.solved());
    Map<Position, BlockState> given = new LinkedHashMap<>();
    moved.cells().stream()
        .filter(cell -> cell.part() != null)
        .filter(cell -> cell.part().role().equals(StructureRoles.GROUND))
        .forEach(cell -> given.put(cell.at(), cell.part().content()));
    assertTrue(given.values().stream().anyMatch(state -> state.block().equals("minecraft:water")));
    site.changes()
        .forEach((at, block) -> {
          if (!block.equals(AIR) && !block.equals("minecraft:water")) {
            site.put(at, new BlockState(STONE, Map.of()));
          }
        });
    given.forEach(site::put);
    site.receipts = false;

    var after = DroppedRecordTest.solve(Bridge.KIND, site, BridgeStructure::read).get().toString();

    assertTrue(after.contains(" was dropped, "), after);
  }

  /// The blocks that stand are other ones than the last solve names, as where that solve had
  /// another kit and its plan was not applied. One of them was changed by hand, and the rest still
  /// stand.
  @Test
  void aWallBuiltWithAnotherKitKeepsTheStop() {
    keptWithOtherBlocks(Wall.KIND, wall(), Wall::inputs, WallStructure::read);
  }

  @Test
  void aConduitBuiltWithAnotherKitKeepsTheStop() {
    keptWithOtherBlocks(Conduit.KIND, conduit(), Conduit::inputs, ConduitStructure::read);
  }

  @Test
  void fixturesBuiltWithAnotherKitKeepTheStop() {
    FixtureSite site = FixtureSite.path(48);
    List<Position> built =
        site.build(site.solved()).cells().stream().map(cell -> cell.at()).toList();
    built.forEach(at -> site.wroteAs(at, new BlockState(OTHER, Map.of())));
    site.put(built.getFirst(), new BlockState(BY_HAND, Map.of()));

    Stopped kept = site.stopped();

    assertFalse(kept.summary().contains(" was dropped, "), kept.summary());
  }

  private static void keptWithOtherBlocks(
      Name kind,
      BridgeSite site,
      Function<Element, SolvedInputs> inputs,
      BiFunction<Problem, SnapshotWorld, ? extends StructureDesign> read) {
    List<Position> built =
        DroppedRecordTest.build(kind, site, inputs, read).stream()
            .filter(at -> !site.now(at).block().equals(AIR))
            .toList();
    built.forEach(at -> site.wroteAs(at, new BlockState(OTHER, Map.of())));
    site.put(built.getFirst(), new BlockState(BY_HAND, Map.of()));

    var kept = (Stopped) DroppedRecordTest.solve(kind, site, read).get();

    assertFalse(kept.summary().contains(" was dropped, "), kept.summary());
  }

  @Test
  void aStructureThatRunsOutOfTheCaptureSaysHowFarToCapture() {
    BridgeSite site = wall();
    DroppedRecordTest.build(Wall.KIND, site, Wall::inputs, WallStructure::read);
    site.captured = new Box(BridgeSite.BOUNDS.min(), new Position(10, 127, 63));

    var stopped = (Stopped) DroppedRecordTest.solve(Wall.KIND, site, WallStructure::read).get();

    String more =
        " To tell whether arch still stands, capture at least the box from [0, 38, -2] to [16, 41, 1]"
            + " and solve again.";
    assertTrue(stopped.summary().endsWith(more), stopped.summary());
    assertFalse(stopped.stops().isEmpty());
    stopped.stops().forEach(stop -> assertTrue(stop.reason().endsWith(more), stop.reason()));
  }

  @Test
  void aStopAboutTheWidthSaysNothingAboutTheCapture() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    DroppedRecordTest.build(Bridge.KIND, site, Bridge::inputs, BridgeStructure::read);
    site.bridge.put("width", 6L);
    site.captured = new Box(BridgeSite.BOUNDS.min(), new Position(10, 127, 63));

    var stopped = (Stopped) DroppedRecordTest.solve(Bridge.KIND, site, BridgeStructure::read).get();

    assertTrue(stopped.summary().contains("width"), stopped.summary());
    assertFalse(stopped.summary().contains("To tell whether"), stopped.summary());
    stopped
        .stops()
        .forEach(stop -> assertFalse(stop.reason().contains("To tell whether"), stop.reason()));
  }

  /// Of a list of stops only those that a farther capture can answer say how far, after a period
  /// where their own message has none.
  @Test
  void onlySomeStopsOfAListSayHowFar() {
    BridgeSite site = wall();
    DroppedRecordTest.build(Wall.KIND, site, Wall::inputs, WallStructure::read);
    site.captured = new Box(BridgeSite.BOUNDS.min(), new Position(10, 127, 63));
    var width = Optional.of(new StopSubject(new Name("arch"), new Name("width")));
    var seen = new Box(new Position(0, 40, 0), new Position(0, 40, 0));
    var unseen = new Box(new Position(16, 40, 0), new Position(16, 40, 0));
    var odd = new Stop("Write an odd width.", seen, width);
    var solved = new StopSubject(new Name("arch"), StructureMembers.SOLVED.name());
    var stops =
        List.of(
            odd,
            new Stop("Not as saved.", seen, Optional.of(solved)),
            new Stop("A line reaches outside the site.", seen, width),
            new Stop("The wall arch cannot be planned: outside_bounds.", seen, width),
            new Stop("Unknown cell at 16,40,0", unseen, Optional.empty()));

    var said =
        (Stopped) StandingCheck.solve(site.problem(), _ -> new Stopped("Stopped here", stops));
    var alone = new Stopped("Write an odd width.", List.of(odd));

    String more =
        " To tell whether arch still stands, capture at least the box from [0, 38, -2] to"
            + " [16, 41, 1] and solve again.";
    assertEquals("Stopped here." + more, said.summary());
    assertEquals(
        List.of(
            "Write an odd width.",
            "Not as saved." + more,
            "A line reaches outside the site." + more,
            "The wall arch cannot be planned: outside_bounds." + more,
            "Unknown cell at 16,40,0." + more),
        said.stops().stream().map(Stop::reason).toList());
    assertSame(alone, StandingCheck.solve(site.problem(), _ -> alone));
  }

  /// Builds the wall and gives the cells where it set a block.
  private static List<Position> blocks(BridgeSite site) {
    return DroppedRecordTest.build(Wall.KIND, site, Wall::inputs, WallStructure::read).stream()
        .filter(at -> !site.now(at).block().equals(AIR))
        .toList();
  }

  private static void assertAccounted(boolean expected, BridgeSite site, List<Position> cells) {
    var history = StructureRecord.history(site.problem(), List.of());
    cells.forEach(at ->
        assertEquals(expected, StructureRecord.accounts(history, at, site.now(at)), at.toString()));
  }

  private static Stopped recordStop(BridgeSite site, Position at) {
    var solved = new StopSubject(site.problem().element().name(), StructureMembers.SOLVED.name());
    var stop = new Stop("This block changed.", new Box(at, at), Optional.of(solved));
    return new Stopped(stop.reason(), List.of(stop));
  }

  /// How often the check runs a solver that gives this stop: twice where it drops the record.
  private static int solves(BridgeSite site, Stopped stop) {
    var solves = new AtomicInteger();
    StandingCheck.solve(
        site.problem(),
        _ -> {
          solves.incrementAndGet();
          return stop;
        });
    return solves.get();
  }

  private static BridgeSite conduit() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.bridge.put("type", "std_sewer");
    site.bridge.put("clear_width", 3L);
    site.ground = (_, _) -> 75;
    return site;
  }

  private static BridgeSite wall() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(16, 40, 0)));
    site.bridge.put("type", "std_retaining");
    return site;
  }

  private static Map<Position, Set<String>> both(String block) {
    var set = new LinkedHashMap<Position, Set<String>>();
    set.put(FIRST, Set.of(block));
    set.put(SECOND, Set.of(block));
    return set;
  }

  private static Map<Position, String> each(String block) {
    return Map.of(FIRST, block, SECOND, block);
  }

  private static StandingCheck.Judged judge(
      Map<Position, Set<String>> set, Map<Position, String> before, Map<Position, String> now) {
    return StandingCheck.judge(
        set, at -> Optional.ofNullable(before.get(at)), at -> Optional.ofNullable(now.get(at)));
  }
}
