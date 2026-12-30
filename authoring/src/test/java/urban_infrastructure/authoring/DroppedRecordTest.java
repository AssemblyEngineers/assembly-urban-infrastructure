package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Bridge;
import urban_infrastructure.Conduit;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Tunnel;
import urban_infrastructure.Wall;

/// Each kind that keeps the ground under it in a saved record: built, then without any block that
/// it set, it is solved as a structure that was never built.
final class DroppedRecordTest {
  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  /// The bridge stands against a fill at both ends, and the rollback takes the fill away with it.
  @Test
  void aBridgeInAFill() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> Math.max(40, Math.max(64 - Math.max(0, x), 64 - Math.max(0, 40 - x)));
    build(Bridge.KIND, site, Bridge::inputs, BridgeStructure::read);
    check(
        solve(Bridge.KIND, site, BridgeStructure::read),
        () -> {
          site.rollBack();
          site.ground = (_, _) -> 40;
        },
        forget(site.files, site.stores));
  }

  @Test
  void aWall() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(16, 40, 0)));
    site.bridge.put("type", "std_retaining");
    cleared(Wall.KIND, site, Wall::inputs, WallStructure::read);
  }

  @Test
  void aTunnel() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.bridge.put("clear_width", 5L);
    site.bridge.put("type", "std_bored");
    site.ground = (_, _) -> 90;
    cleared(Tunnel.KIND, site, Tunnel::inputs, TunnelStructure::read);
  }

  @Test
  void aConduit() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.bridge.put("type", "std_sewer");
    site.bridge.put("clear_width", 3L);
    site.ground = (_, _) -> 75;
    cleared(Conduit.KIND, site, Conduit::inputs, ConduitStructure::read);
  }

  @Test
  void aCulvert() {
    CulvertSite site = CulvertSite.straight();
    Map<Position, BlockState> planned = CulvertSite.planned(site.accept(site.solved()));
    planned.forEach(site::put);
    check(
        site::solve,
        clear(planned.keySet(), site::now, site::put),
        forget(site.files, site.stores));
  }

  @Test
  void aLock() {
    LockSite site = LockSite.straight();
    Map<Position, BlockState> planned = LockSite.planned(site.accept(site.solved()));
    planned.forEach(site::put);
    check(
        site::solve,
        clear(planned.keySet(), site::now, site::put),
        forget(site.files, site.stores));
  }

  @Test
  void aWeir() {
    WeirSite site = WeirSite.straight();
    Map<Position, BlockState> planned = WeirSite.planned(site.accept(site.solved()));
    planned.forEach(site::put);
    check(site::solve, clear(planned.keySet(), site::now, site::put), site::forgetWeir);
  }

  /// Somebody put another block where each bollard stood.
  @Test
  void fixtures() {
    FixtureSite site = FixtureSite.path(48);
    var built = site.build(site.solved()).cells().stream().map(cell -> cell.at()).toList();
    check(
        site::solve,
        () -> built.forEach(at -> site.put(at, new BlockState("minecraft:gold_block", Map.of()))),
        forget(site.files, site.stores));
  }

  private static Runnable forget(Map<?, ?> files, Map<?, ?> stores) {
    return () -> {
      files.clear();
      stores.clear();
    };
  }

  private interface Put {
    void put(Position at, BlockState state);
  }

  static Supplier<Outcome> solve(
      Name kind,
      BridgeSite site,
      BiFunction<Problem, SnapshotWorld, ? extends StructureDesign> read) {
    return () -> new StructureSolver(kind, read).solve(site.problem(), null);
  }

  /// Solves and takes the answer, whose plan is not applied yet.
  static Solved accept(
      Name kind,
      BridgeSite site,
      Function<Element, SolvedInputs> inputs,
      BiFunction<Problem, SnapshotWorld, ? extends StructureDesign> read) {
    var solution = (Solution) solve(kind, site, read).get();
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

  /// Solves, takes the answer and builds it, and gives the cells that it wrote.
  static List<Position> build(
      Name kind,
      BridgeSite site,
      Function<Element, SolvedInputs> inputs,
      BiFunction<Problem, SnapshotWorld, ? extends StructureDesign> read) {
    var built = new ArrayList<Position>();
    site.build(accept(kind, site, inputs, read), at -> built.add(at));
    return built;
  }

  /// Builds a structure on the site of the bridges, and empties it by hand.
  private static void cleared(
      Name kind,
      BridgeSite site,
      Function<Element, SolvedInputs> inputs,
      BiFunction<Problem, SnapshotWorld, ? extends StructureDesign> read) {
    List<Position> built = build(kind, site, inputs, read);
    check(
        solve(kind, site, read),
        clear(built, site::now, site::put),
        forget(site.files, site.stores));
  }

  /// Empties every built cell that holds a block, as a person who clears the structure by hand.
  private static Runnable clear(
      Collection<Position> built, Function<Position, BlockState> now, Put put) {
    return () -> {
      int cleared = 0;
      for (Position at : built) {
        if (!now.apply(at).block().equals(AIR.block())) {
          put.put(at, AIR);
          cleared++;
        }
      }
      assertTrue(cleared > 0, "nothing was built");
    };
  }

  /// Takes the structure away and compares the solve with one of the same world where nothing was
  /// ever saved. The record stops the solve without the drop, so the summary shows that it was.
  private static void check(Supplier<Outcome> solve, Runnable unbuild, Runnable forget) {
    unbuild.run();
    Outcome dropped = solve.get();
    forget.run();
    Outcome fresh = solve.get();

    String summary = summary(dropped);
    assertTrue(summary.contains(" was dropped, "), summary);
    assertTrue(summary.startsWith(summary(fresh)), summary + " / " + summary(fresh));
    assertEquals(fresh.getClass(), dropped.getClass());
    if (fresh instanceof Solution solution) {
      assertEquals(solution.data(), ((Solution) dropped).data());
    }
    System.out.println(fresh.getClass().getSimpleName() + ": " + summary);
  }

  private static String summary(Outcome outcome) {
    return outcome instanceof Solution solution
        ? solution.summary()
        : ((Stopped) outcome).summary();
  }
}
