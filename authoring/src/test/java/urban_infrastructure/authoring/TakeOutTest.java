package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Registry;
import org.assemblyengine.extension.api.ReportDeclaration;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.read.Facet;
import org.assemblyengine.extension.api.report.Report;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import urban_infrastructure.Engine;
import urban_infrastructure.Fixtures;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Tunnel;
import urban_infrastructure.Wall;

/// Structures and fixtures that the design takes out with `remove = yes`.
final class TakeOutTest {
  private static final BlockState COBBLE = new BlockState("minecraft:cobblestone", Map.of());
  private static final BlockState FLOWING = new BlockState("minecraft:water", Map.of("level", "1"));

  /// A valley with a flat bed of rock at 35 under 5 blocks of water, so that piers stand in it.
  private static BridgeSite overWater(String type) {
    BridgeSite site = BridgeSite.straight(type, type.equals("std_beam") ? 14 : 40);
    site.ground = (x, _) -> x <= 4 || x >= (type.equals("std_beam") ? 10 : 36) ? 63 : 35;
    for (long x = 5; x <= (type.equals("std_beam") ? 9 : 35); x++) {
      for (long y = 36; y <= 40; y++) {
        for (long z = -6; z <= 6; z++) {
          site.blocks.put(new Position(x, y, z), "minecraft:water");
        }
      }
    }
    site.bridge.put("in_water", 1);
    return site;
  }

  private static BridgeSite built(BridgeSite site) {
    site.build(site.accept(site.solved()));
    return site;
  }

  /// Solves the bridge as taken out and applies the plan.
  private static Solved takeOut(BridgeSite site) {
    site.bridge.put("remove", 1);
    Solved solved = site.accept(site.solved());
    site.build(solved);
    return solved;
  }

  @Test
  void givesEveryCellBackToWhatWasThere() {
    for (String type : List.of("std_piers", "std_bents", "std_beam")) {
      BridgeSite site = built(overWater(type));
      assertFalse(site.changes().isEmpty(), type);

      site.bridge.put("remove", 1);
      Solution solution = site.solved();
      site.build(site.accept(solution));

      assertEquals(Map.of(), site.changes(), type);
      assertTrue(solution.summary().startsWith("Takes out the bridge arch: "), solution.summary());
      assertTrue(solution.summary().contains("back to what was there before it. Once the plan"));
    }
  }

  @Test
  void saysHowManyBlocksGoBackAndAsksAnEarthworkForNothingElse() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40).valley(40));
    int standing = site.changes().size();

    site.bridge.put("remove", 1);
    Solution solution = site.solved();

    assertTrue(
        solution.summary().contains(": " + standing + " blocks go back"), solution.summary());
    Formation.Decoded formation = Formation.decode(solution.others().getFirst().data());
    assertFalse(formation.claims().isEmpty());
    assertEquals(List.of(), formation.rows());
    assertEquals(List.of(), formation.openings());
  }

  @Test
  void countsOnlyTheBlocksThatStandWhereAPlanWasAppliedInPart() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.build(site.accept(site.solved()), at -> at.x() < 20);
    // One block of the deck over the valley has been broken again by hand.
    var broken = new Position(10, 64, 0);
    assertNotEquals("minecraft:air", site.block(10, 64, 0));
    site.put(broken, new BlockState("minecraft:air", Map.of()));
    int standing = site.changes().size();

    site.bridge.put("remove", 1);
    Solution solution = site.solved();

    assertTrue(
        solution.summary().contains(": " + standing + " blocks go back"), solution.summary());
  }

  @Test
  void leavesABlockOfAnotherElementThatTheDeckHeldUp() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40).valley(40));
    var on = new Position(20, 65, 9);
    site.put(on, new BlockState("minecraft:gravel", Map.of()));
    site.builders.put(on, new Builder(new Name("pad"), true));
    site.stranded = (_, _) -> List.of(on);

    takeOut(site);

    assertEquals(Map.of(on, "minecraft:gravel"), site.changes());
  }

  @Test
  void stopsWhereWaterWouldPourOutOfACellThatItEmpties() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40).valley(40));
    var on = new Position(20, 65, 9);
    site.put(on, new BlockState("minecraft:sand", Map.of()));
    site.put(new Position(20, 64, 9), COBBLE);
    site.put(new Position(19, 65, 9), LockSite.WATER);
    site.put(new Position(21, 65, 9), LockSite.WATER);
    site.stranded = (_, _) -> List.of(on);

    site.bridge.put("remove", 1);
    Stopped stopped = site.stopped();

    assertTrue(stopped.summary().contains("could pour out"), stopped.summary());
    assertEquals("remove", stopped.stops().getFirst().subject().orElseThrow().member().text());
  }

  @Test
  void hasNothingToWriteOnceItsPlanIsApplied() {
    BridgeSite site = built(overWater("std_piers"));
    takeOut(site);

    Solution again = site.solved();
    Solved solved = site.accept(again);

    assertEquals(List.of(), solved.cells());
    assertEquals(
        "Takes out the bridge arch: there is nothing to give back, and the element can be deleted.",
        again.summary());
  }

  @Test
  void writesNothingForAStructureThatWasNeverBuilt() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    Solved unsolved = takeOut(site);
    assertEquals(List.of(), unsolved.cells());

    site.bridge.remove("remove");
    site.files.clear();
    site.stores.clear();
    site.accept(site.solved());
    Solved unbuilt = takeOut(site);

    assertEquals(List.of(), unbuilt.cells().stream().filter(c -> c.expected() != null).toList());
    assertEquals(Map.of(), site.changes());
  }

  @Test
  void readsNeitherTheTypeNorTheKitNorTheLine() {
    BridgeSite site = built(overWater("std_piers"));

    site.bridge.put("type", "no_such_type");
    site.bridge.remove("path");
    site.lacking = new String[] {"deck"};
    takeOut(site);

    assertEquals(Map.of(), site.changes());
  }

  @Test
  void stopsAtABlockThatSomebodyBuiltInOneOfItsCells() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40).valley(40));
    var deck = new Position(20, 64, 0);
    assertTrue(site.changes().containsKey(deck));
    site.put(deck, new BlockState("minecraft:gold_block", Map.of()));

    site.bridge.put("remove", 1);
    Stopped stopped = site.stopped();

    assertTrue(stopped.summary().contains("minecraft:gold_block"), stopped.summary());
    assertEquals(deck, stopped.stops().getFirst().box().min());
  }

  @Test
  void leavesABlockThatSomebodyPlacedBesideIt() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40).valley(40));
    var beside = new Position(20, 64, 9);
    site.put(beside, COBBLE);

    takeOut(site);

    assertEquals(Map.of(beside, COBBLE.block()), site.changes());
  }

  @Test
  void stopsWithoutItsStoreOrWithThatOfAnother() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40).valley(40));
    BridgeSite other = built(overWater("std_bents"));
    var own = Map.copyOf(site.stores);
    site.bridge.put("remove", 1);

    site.stores.clear();
    String missing = site.stopped().summary();
    site.stores.putAll(other.stores);
    String foreign = site.stopped().summary();
    site.stores.putAll(own);

    assertFalse(missing.isBlank());
    assertFalse(foreign.isBlank());
    site.build(site.accept(site.solved()));
    assertEquals(Map.of(), site.changes(), missing + " / " + foreign);
  }

  @Test
  void isBuiltAgainWhenItIsSetBackOnceItIsTakenOut() {
    BridgeSite site = built(overWater("std_piers"));
    var stood = site.changes();
    takeOut(site);

    site.bridge.remove("remove");
    built(site);

    assertEquals(stood, site.changes());
  }

  @Test
  void isAsBuiltWhenItIsSetBackBeforeThePlanIsApplied() {
    BridgeSite site = built(overWater("std_piers"));
    var stood = site.changes();
    site.bridge.put("remove", 1);
    site.accept(site.solved());

    site.bridge.remove("remove");
    Solved back = site.accept(site.solved());
    site.build(back);

    assertEquals(stood, site.changes());
    takeOut(site);
    assertEquals(Map.of(), site.changes());
  }

  @Test
  void isTakenOutFromAPlanThatWasAppliedInPart() {
    BridgeSite site = overWater("std_piers");
    site.build(site.accept(site.solved()), at -> at.x() < 20);
    assertFalse(site.changes().isEmpty());

    takeOut(site);

    assertEquals(Map.of(), site.changes());
  }

  @Test
  void isSetBackFromATakeOutThatWasAppliedInPart() {
    BridgeSite site = built(overWater("std_piers"));
    var stood = site.changes();
    site.bridge.put("remove", 1);
    site.build(site.accept(site.solved()), at -> at.x() < 20);

    site.bridge.remove("remove");
    built(site);
    assertEquals(stood, site.changes());

    takeOut(site);
    assertEquals(Map.of(), site.changes());
  }

  @Test
  void stopsWhereItCarriesARoadThatIsTakenOutAndItStays() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.bridge.put("carries", "road");
    site.road.put("remove", 1);

    Stopped stopped = site.stopped();

    assertEquals(
        "The bridge arch carries road, which is taken out of the world. Take arch out too, with"
            + " `remove = yes`.",
        stopped.summary());
  }

  @Test
  void doesNotReadTheRoadThatItCarriesWhereBothAreTakenOut() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.bridge.put("carries", "road");
    site.road.put("remove", 1);
    site.bridge.put("remove", 1);

    Solved solved = site.accept(site.solved());

    assertEquals(List.of(), solved.cells());
  }

  /// Solves a wall or a tunnel of the site, and applies the plan.
  private static Solved build(
      BridgeSite site, StructureSolver solver, Function<Element, SolvedInputs> inputs) {
    Solved solved = accept(site, solver, inputs);
    site.build(solved);
    return solved;
  }

  /// Solves a wall or a tunnel of the site and accepts the answer, and applies no plan.
  private static Solved accept(
      BridgeSite site, StructureSolver solver, Function<Element, SolvedInputs> inputs) {
    Outcome outcome = solver.solve(site.problem(), null);
    if (outcome instanceof Stopped stopped) {
      throw new AssertionError(stopped.summary());
    }
    var solution = (Solution) outcome;
    try {
      Solved solved =
          Solved.read(
              solution.data(),
              StructureRoles.ALL,
              inputs.apply(site.problem().element()),
              solution.others().getFirst().data());
      site.files.put("solved", solution.data());
      site.files.put("formation", solution.others().getFirst().data());
      for (var store : solution.storeFiles()) {
        site.stores.put(store.name().filename(), store.data());
      }
      return solved;
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
  }

  @Test
  void givesAWallsCellsBack() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(16, 40, 0)));
    site.bridge.put("type", "std_retaining");
    var solver = new StructureSolver(Wall.KIND, WallStructure::read);
    build(site, solver, Wall::inputs);
    assertFalse(site.changes().isEmpty());

    site.bridge.put("remove", 1);
    build(site, solver, Wall::inputs);

    assertEquals(Map.of(), site.changes());
  }

  private static final StructureSolver TUNNELS =
      new StructureSolver(Tunnel.KIND, TunnelStructure::read);

  /// A tunnel 40 long through rock, built.
  private static BridgeSite bored() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.bridge.put("clear_width", 5L);
    site.bridge.put("type", "std_bored");
    site.ground = (_, _) -> 90;
    build(site, TUNNELS, Tunnel::inputs);
    return site;
  }

  @Test
  void fillsTheBoreOfATunnelThatWasMovedAndThenTakenOut() {
    BridgeSite site = bored();
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));
    build(site, TUNNELS, Tunnel::inputs);
    assertEquals("minecraft:stone", site.block(20, 68, 0));
    assertEquals("minecraft:air", site.block(20, 68, 20));

    site.bridge.put("remove", 1);
    build(site, TUNNELS, Tunnel::inputs);

    assertEquals(Map.of(), site.changes());
  }

  @Test
  void givesBackWhatStoodInTheRockThatATunnelCleared() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.bridge.put("clear_width", 5L);
    site.bridge.put("type", "std_bored");
    site.ground = (_, _) -> 90;
    site.blocks.put(new Position(20, 66, 0), "minecraft:cobweb");
    site.blocks.put(new Position(20, 66, 1), "minecraft:glow_lichen");
    site.blocks.put(new Position(20, 66, -1), "minecraft:moss_block");
    build(site, TUNNELS, Tunnel::inputs);
    assertEquals("minecraft:air", site.block(20, 66, 0));
    assertEquals("minecraft:air", site.block(20, 66, 1));

    site.bridge.put("remove", 1);
    build(site, TUNNELS, Tunnel::inputs);

    assertEquals(Map.of(), site.changes());
  }

  @Test
  void takesTheCellsOfElementsThatFollowTheTunnel() {
    BridgeSite site = bored();
    var lamp = new Position(20, 65, 1);
    assertEquals("minecraft:air", site.block(20, 65, 1));
    site.put(lamp, new BlockState("minecraft:torch", Map.of()));
    site.builders.put(lamp, new Builder(new Name("lamps"), true));

    site.bridge.put("remove", 1);
    build(site, TUNNELS, Tunnel::inputs);

    assertEquals(Map.of(), site.changes());
  }

  @Test
  void takesWhatStandsOnATunnelsBlockThatGoesBackToAir() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.bridge.put("clear_width", 5L);
    site.bridge.put("type", "std_bored");
    site.ground = (_, _) -> 90;
    var roof = new Position(20, 73, 1);
    var cluster = new Position(20, 74, 1);
    // A cave over the tunnel, which its lining closes.
    site.blocks.put(roof, "minecraft:air");
    build(site, TUNNELS, Tunnel::inputs);
    assertNotEquals("minecraft:air", site.block(20, 73, 1));
    site.put(cluster, new BlockState("minecraft:amethyst_cluster", Map.of()));
    site.stranded = (gone, _) -> gone.contains(roof) ? List.of(cluster) : List.of();

    site.bridge.put("remove", 1);
    build(site, TUNNELS, Tunnel::inputs);

    assertEquals("minecraft:air", site.block(20, 73, 1));
    assertEquals("minecraft:air", site.block(20, 74, 1));
  }

  @Test
  void buildsATunnelAgainThatWasTakenOut() {
    BridgeSite site = bored();
    var stood = site.changes();
    site.bridge.put("remove", 1);
    build(site, TUNNELS, Tunnel::inputs);

    site.bridge.remove("remove");
    build(site, TUNNELS, Tunnel::inputs);

    assertEquals(stood, site.changes());
  }

  private static LockSite builtLock() {
    var site = LockSite.straight();
    site.dig();
    site.build(site.accept(site.solved()));
    return site;
  }

  @Test
  void givesALocksCellsBackThoughWaterRunsInThem() {
    LockSite site = builtLock();
    var chamber = new Position(5, 61, 0);
    assertEquals(LockSite.AIR, site.now(chamber));
    site.put(chamber, FLOWING);

    site.lock.put("remove", 1);
    Solution solution = site.solved();
    site.build(site.accept(solution));

    assertEquals(Map.of(), site.changes(), solution.summary());
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 2, 3})
  void givesAWaterSourceBackHoweverOftenItIsSolvedBeforeThePlan(int solves) {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.bridge.put("clear_width", 5L);
    site.bridge.put("type", "std_bored");
    site.ground = (_, _) -> 90;
    var pocket = new Position(20, 66, 0);
    site.blocks.put(pocket, "minecraft:water");
    build(site, TUNNELS, Tunnel::inputs);
    assertEquals("minecraft:air", site.now(pocket).block());
    site.put(pocket, FLOWING);

    site.bridge.put("remove", 1);
    for (int solve = 1; solve < solves; solve++) {
      accept(site, TUNNELS, Tunnel::inputs);
    }
    build(site, TUNNELS, Tunnel::inputs);

    assertEquals(Map.of(), site.changes());
    assertEquals("0", site.now(pocket).property("level", "0"));
  }

  /// Only a take-out writes a source over water that runs. A lock that moves off the cell settles.
  @Test
  void leavesRunningWaterWhereALockMovedAwayFromASource() {
    var site = LockSite.straight();
    site.lock.put("path", List.of(new Position(-6, 64, 0), new Position(10, 64, 0)));
    site.channel("head_water", -20, -7, 64, false);
    site.dig();
    // The end of a canal that was dug before the lock came.
    for (long x = -6; x < 0; x++) {
      for (long z = -1; z <= 1; z++) {
        site.put(new Position(x, 63, z), LockSite.WATER);
        site.put(new Position(x, 64, z), LockSite.WATER);
      }
    }
    site.build(site.accept(site.solved()));
    var emptied = new Position(-3, 64, 0);
    assertEquals(LockSite.AIR, site.now(emptied));

    site.lock.put("path", List.of(new Position(0, 64, 0), new Position(10, 64, 0)));
    site.channel("head_water", -20, -1, 64, true);
    site.accept(site.solved());
    site.put(emptied, FLOWING);
    var first = LockSite.planned(site.accept(site.solved()));

    assertNotEquals(LockSite.WATER, first.get(emptied));
    assertEquals(first, LockSite.planned(site.accept(site.solved())));
  }

  @Test
  void stopsAtASourceThatSomebodySetInALocksEmptyCell() {
    LockSite site = builtLock();
    var chamber = new Position(5, 61, 0);
    site.put(chamber, LockSite.WATER);

    site.lock.put("remove", 1);
    Stopped stopped = site.stopped();

    assertTrue(stopped.summary().contains("minecraft:water"), stopped.summary());
    assertEquals(chamber, stopped.stops().getFirst().box().min());
  }

  /// The lock's file is that of the take-out from the first solve on, whether its plan is applied
  /// or not.
  @Test
  void takesALockOutThoughItsTakeOutWasSolvedBefore() {
    LockSite site = builtLock();
    site.lock.put("remove", 1);
    site.accept(site.solved());

    site.build(site.accept(site.solved()));

    assertEquals(Map.of(), site.changes());
  }

  /// A block that a bound part built is that part's, so a take-out of the lock leaves it, and a
  /// second solve before the plan is applied stops no more than the first.
  @Test
  void leavesTheBlocksOfALocksPartsAndGivesBackTheRest() {
    LockSite site = builtLock();
    site.lock.put("gates", 1);
    site.build(site.accept(site.solved()));
    var leaf = new Name("low_leaf");
    site.bound.add(leaf.text());
    for (Position at : List.of(new Position(10, 59, 0), new Position(10, 61, 0))) {
      site.put(at, new BlockState("minecraft:iron_block", Map.of()));
      site.builders.put(at, new Builder(leaf, true));
    }

    site.lock.put("remove", 1);
    site.accept(site.solved());
    site.build(site.accept(site.solved()));

    assertEquals(Set.of(new Position(10, 59, 0), new Position(10, 61, 0)), site.changes().keySet());
  }

  /// What the Engine is given for the kind called `kind`.
  private static <T> T registered(Class<T> type, String kind) {
    var found = new ArrayList<Object>();
    new Engine()
        .register(
            (Registry)
                Proxy.newProxyInstance(
                    Registry.class.getClassLoader(),
                    new Class<?>[] {Registry.class},
                    (_, _, arguments) -> {
                      found.addAll(List.of(arguments));
                      return null;
                    }));
    return found.stream()
        .filter(type::isInstance)
        .map(type::cast)
        .filter(one ->
            one instanceof ReportDeclaration report
                ? report.kind().text().equals(kind)
                : ((ElementKind) one).name().text().equals(kind))
        .findFirst()
        .orElseThrow();
  }

  /// The names of what a kind reports for an element whose plan changes nothing.
  private static Map<String, Report> reported(Element element, String kind) {
    var nothing =
        (Facet)
            Proxy.newProxyInstance(
                Facet.class.getClassLoader(),
                new Class<?>[] {Facet.class},
                (_, method, _) -> {
                  assertEquals("isEmpty", method.getName());
                  return true;
                });
    var report =
        (Report.Obj)
            registered(ReportDeclaration.class, kind)
                .contributor()
                .contribute(element, nothing, nothing);
    return report.members();
  }

  @Test
  void isLoweredAndReportedByTheEngine() throws LoweringRefusal {
    BridgeSite bridge = built(BridgeSite.straight("std_piers", 40).valley(40));
    takeOut(bridge);
    LockSite lock = builtLock();
    lock.lock.put("gates", 1);
    lock.lock.put("remove", 1);
    lock.accept(lock.solved());
    FixtureSite lamps = FixtureSite.path(32);
    lamps.build(lamps.solved());
    lamps.lamps.put("remove", 1);
    lamps.save(lamps.solved());

    for (var taken :
        Map.of(
                "bridge", bridge.problem().element(),
                "lock", lock.problem().element(),
                "fixtures", lamps.problem().element())
            .entrySet()) {
      var lowerer = registered(ElementKind.class, taken.getKey()).lowerer();
      assertFalse(lowerer.lower(taken.getValue()).isEmpty(), "lowered " + taken.getKey());
    }

    assertFalse(reported(bridge.problem().element(), "bridge").containsKey("supports_placed"));
    assertFalse(reported(lock.problem().element(), "lock").containsKey("gates"));
    assertEquals(
        new Report.Int(0), reported(lamps.problem().element(), "fixtures").get("parts_placed"));
  }

  @Test
  void stopsForFixturesWhoseStoreIsGone() {
    FixtureSite site = FixtureSite.path(32);
    site.build(site.solved());
    site.lamps.put("remove", 1);
    site.stores.clear();

    Stopped stopped = site.stopped();

    assertFalse(stopped.summary().isBlank());
  }

  @Test
  void givesBackWhatFixturesBuilt() {
    FixtureSite site = FixtureSite.path(32);
    site.build(site.solved());
    assertFalse(site.changes().isEmpty());

    site.lamps.put("remove", 1);
    Solution solution = site.solved();
    site.build(solution);

    assertEquals(Map.of(), site.changes());
    assertTrue(solution.summary().startsWith("Takes out the fixtures lamps: "), solution.summary());
    assertEquals(List.of(), site.build(site.solved()).cells());
  }

  @Test
  void givesBackWhatFixturesBuiltOnAnElementThatIsTakenOut() {
    FixtureSite site = FixtureSite.carrying("road");
    site.lamps.put("side", Fixtures.SIDE_BOTH);
    site.lamps.put("offset", 4L);
    Solution stands = site.solved();
    site.build(stands);
    assertFalse(site.changes().isEmpty(), stands.summary());

    site.road.put("remove", 1);
    Solution solution = site.solved();
    site.build(solution);

    assertEquals(Map.of(), site.changes());
    assertTrue(
        solution.summary().startsWith("Takes out the fixtures lamps with road, which is taken"),
        solution.summary());
  }
}
