package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Bridge;
import urban_infrastructure.SolvedSupport;

/// Runs between parts of one block, in a world of air but for the water a case puts in it.
final class FixtureRunsTest {
  /// A part of one block at a station of a line along +x.
  private static FixturePlacement.Place post(int station, long y) {
    var at = new Position(station, y, 0);
    var spot = new FixtureSpots.Spot(station, SolvedSupport.CENTER, 0, at, Side.EAST, false, false);
    var block = new BlockState("minecraft:oak_fence", Map.of());
    return new FixturePlacement.Place(
        spot, "post", Map.of(at, Part.of(Bridge.FIXTURE, "part", block)), Optional.empty());
  }

  private static FixtureRuns.Run joined(
      FixturePlacement.Place from, FixturePlacement.Place to, Set<Position> water, List<Box> keep) {
    var before =
        (SnapshotWorld)
            Proxy.newProxyInstance(
                SnapshotWorld.class.getClassLoader(),
                new Class<?>[] {SnapshotWorld.class},
                (_, _, arguments) -> {
                  var at =
                      new Position(
                          (Integer) arguments[0], (Integer) arguments[1], (Integer) arguments[2]);
                  String block = water.contains(at) ? "minecraft:water" : "minecraft:air";
                  return new BlockState(block, Map.of());
                });
    var world =
        new FixtureWorld(
            before, null, Map.of(), Set.of(), _ -> List.of(), _ -> false, new HashSet<>());
    var limits =
        new FixtureLimits(
            new Box(new Position(-64, 0, -64), new Position(64, 127, 64)),
            new KeepOut(new Name("lamps"), keep, List.of()),
            Map.of(),
            4);
    return FixtureRuns.join(List.of(from, to), world, limits, Set.of(), Set.of()).getFirst();
  }

  private static FixtureRuns.Run joined(long first, long second) {
    return joined(post(0, first), post(1, second), Set.of(), List.of());
  }

  private static List<Long> heights(FixtureRuns.Run run, long x) {
    return run.cells().stream().filter(at -> at.x() == x).map(Position::y).sorted().toList();
  }

  @Test
  void topsSideBySideAtTwoHeightsLeaveTheRunOutWithAReason() {
    for (FixtureRuns.Run run : List.of(joined(41, 42), joined(42, 41), joined(41, 44))) {
      assertEquals(Optional.of(FixtureSkip.NO_GAP), run.skip());
      assertEquals(Set.of(), run.cells());
    }
  }

  @Test
  void partsThatTouchNeedNoRunAndLeaveNoneOut() {
    FixtureRuns.Run run = joined(41, 41);

    assertEquals(Optional.empty(), run.skip());
    assertEquals(Set.of(), run.cells());
  }

  @Test
  void aSteepRunLeavesOnePartAndMeetsTheOtherAtTheirHeights() {
    FixtureRuns.Run run = joined(post(0, 41), post(8, 49), Set.of(), List.of());

    assertEquals(List.of(41L), heights(run, 1));
    assertEquals(List.of(47L, 48L, 49L), heights(run, 7));
  }

  @Test
  void aRunThatMeetsSeveralThingsIsLeftOutForTheFirstReason() {
    var water = Set.of(new Position(1, 41, 0));
    var kept = List.of(new Box(new Position(6, 41, 0), new Position(6, 41, 0)));

    FixtureRuns.Run run = joined(post(0, 41), post(8, 41), water, kept);

    assertEquals(Optional.of(FixtureSkip.KEEP_BOX), run.skip());
  }
}
