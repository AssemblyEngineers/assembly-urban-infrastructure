package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static urban_infrastructure.authoring.check.HandBuilt.assertOnly;
import static urban_infrastructure.authoring.check.HandBuilt.at;
import static urban_infrastructure.authoring.check.HandBuilt.failed;
import static urban_infrastructure.authoring.check.HandBuilt.state;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.authoring.KeepOut;

/// A conduit 1 wide and 2 high along x from 0 to 10, its floor on y 90 under stone up to y 100,
/// with a shaft over x 5 that comes up through the ground. A test changes one thing.
final class ConduitRowsTest {
  private final Map<Position, Part> lining = new HashMap<>();
  private final Set<Position> removed = new HashSet<>();
  private final Map<Position, BlockState> world = new HashMap<>();
  private final Set<Position> closed = new HashSet<>();
  private final List<Set<Position>> peers = new ArrayList<>();
  private final Set<Position> thin =
      new HashSet<>(List.of(at(5, 0, 0), at(4, 0, 0), at(6, 0, 0), at(5, 0, -1), at(5, 0, 1)));
  private final List<Position> drain = new ArrayList<>();
  private final List<Position> cover = new ArrayList<>(List.of(at(5, 100, 0)));
  private final List<Position> ladder = new ArrayList<>();

  private static ConduitRowsTest conduit() {
    var test = new ConduitRowsTest();
    for (long x = -1; x <= 11; x++) {
      for (long z = -1; z <= 1; z++) {
        for (long y = 90; y <= 93; y++) {
          boolean inside = z == 0 && x >= 0 && x <= 10 && (y == 91 || y == 92);
          if (inside) {
            test.removed.add(at(x, y, z));
          } else {
            test.lining.put(at(x, y, z), HandBuilt.part("t"));
          }
        }
      }
    }
    for (long y = 93; y < 100; y++) {
      test.lining.remove(at(5, y, 0));
      test.removed.add(at(5, y, 0));
      for (Position wall : List.of(at(4, y, 0), at(6, y, 0), at(5, y, -1), at(5, y, 1))) {
        test.lining.put(wall, HandBuilt.part("t"));
      }
    }
    test.lining.put(at(5, 100, 0), HandBuilt.part("t"));
    return test;
  }

  private Set<Position> clear() {
    var clear = new LinkedHashSet<Position>();
    for (long x = 0; x <= 10; x++) {
      clear.add(at(x, 91, 0));
      clear.add(at(x, 92, 0));
    }
    return clear;
  }

  private CheckReport check() {
    var cells = new HashMap<Position, LoweredCell>();
    lining.forEach(
        (where, part) -> cells.put(where, new LoweredCell(part.content(), Optional.of(part))));
    // A conduit's bore is its clear space and its shafts, a column to each block.
    var inside = new LinkedHashSet<>(clear());
    inside.addAll(shaftCells());
    var columns = inside.stream().map(at -> new CheckBore.Column(at, at.y(), at.y(), 0)).toList();
    var bore = new CheckBore(columns, 1, List.of(), 3, 2, Set.of());
    var shaft = new CheckConduit.Shaft(shaftCells(), cover, ladder);
    var asked = new CheckConduit(clear(), peers, closed, thin, List.of(shaft), drain);
    var natural = Set.of("minecraft:air", "minecraft:stone", "minecraft:water");
    return StructureCheck.run(
        new CheckRequest(
            CheckKind.CONDUIT,
            new KeepOut(HandBuilt.ARCH, List.of(), List.of()),
            cells,
            removed,
            HandBuilt.box(-3, 80, -5, 14, 110, 5),
            new CheckWorld(
                snapshot(), natural::contains, natural::contains, -64, natural::contains),
            List.of(),
            List.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Optional.of(bore),
            Set.of(),
            Optional.of(asked)));
  }

  private static List<Position> shaftCells() {
    var cells = new ArrayList<Position>();
    for (long y = 93; y < 100; y++) {
      cells.add(at(5, y, 0));
    }
    return cells;
  }

  private SnapshotWorld snapshot() {
    return (SnapshotWorld)
        Proxy.newProxyInstance(
            SnapshotWorld.class.getClassLoader(),
            new Class<?>[] {SnapshotWorld.class},
            (_, _, arguments) -> {
              var where = new Position((int) arguments[0], (int) arguments[1], (int) arguments[2]);
              if (where.y() > 127) {
                throw new IllegalStateException("not captured");
              }
              return world.getOrDefault(
                  where, state(where.y() <= 100 ? "minecraft:stone" : "minecraft:air"));
            });
  }

  @Test
  void aLinedConduitWithAShaftPasses() {
    assertEquals(Map.of(), failed(conduit().check()));
  }

  @Test
  void aBlockLeftInTheClearSpaceFailsIt() {
    ConduitRowsTest test = conduit();
    test.removed.remove(at(2, 92, 0));
    test.world.put(at(2, 92, 0), state("minecraft:stone"));

    assertOnly(test.check(), "clear_space", at(2, 92, 0));
  }

  @Test
  void aHoleInTheLiningFailsItUnlessAnotherConduitClosesIt() {
    ConduitRowsTest test = conduit();
    test.lining.remove(at(2, 92, 1));

    assertOnly(test.check(), "lining_continuous", at(2, 92, 1));

    test.closed.add(at(2, 92, 1));
    assertEquals(Map.of(), failed(test.check()));
  }

  @Test
  void aLiningBlockInAnothersClearSpaceFailsIt() {
    ConduitRowsTest test = conduit();
    test.peers.add(Set.of(at(2, 91, 1), at(2, 92, 1)));

    assertOnly(test.check(), "junctions_open", at(2, 91, 1), at(2, 92, 1));
  }

  @Test
  void anotherWhoseFloorIsTwoBlocksOffAndTouchesFailsIt() {
    ConduitRowsTest test = conduit();
    test.peers.add(Set.of(at(2, 93, 0), at(2, 94, 0)));
    test.lining.remove(at(2, 93, 0));
    test.closed.add(at(2, 93, 0));

    assertOnly(test.check(), "crossings_separated", at(2, 92, 0));
  }

  @Test
  void anotherWhoseFloorIsOneStepOffMayTouch() {
    ConduitRowsTest test = conduit();
    test.peers.add(Set.of(at(2, 92, 1), at(2, 93, 1)));
    test.lining.remove(at(2, 92, 1));
    test.lining.remove(at(2, 93, 1));
    test.closed.add(at(2, 92, 1));

    assertEquals(Map.of(), failed(test.check()));
  }

  @Test
  void aShaftWithoutItsCoverFailsIt() {
    ConduitRowsTest test = conduit();
    test.lining.remove(at(5, 100, 0));
    test.removed.add(at(5, 100, 0));

    assertEquals(List.of(at(5, 100, 0)), failed(test.check()).get("shafts_reach_the_surface"));
  }

  @Test
  void groundOverACoverFailsIt() {
    ConduitRowsTest test = conduit();
    test.world.put(at(5, 101, 0), state("minecraft:stone"));

    assertOnly(test.check(), "shafts_reach_the_surface", at(5, 101, 0));
  }

  /// Hangs a ladder from the floor to the cover.
  private void climb() {
    for (long y = 91; y < 100; y++) {
      ladder.add(at(5, y, 0));
      lining.put(at(5, y, 0), HandBuilt.part("t"));
      removed.remove(at(5, y, 0));
    }
  }

  @Test
  void aLadderFromTheFloorToTheCoverPasses() {
    ConduitRowsTest test = conduit();
    test.climb();

    assertEquals(null, failed(test.check()).get("shafts_reach_the_surface"));
  }

  @Test
  void aLadderThatLacksItsLowestRungFailsIt() {
    ConduitRowsTest test = conduit();
    test.climb();
    test.lining.remove(at(5, 91, 0));
    test.removed.add(at(5, 91, 0));

    assertEquals(List.of(at(5, 91, 0)), failed(test.check()).get("shafts_reach_the_surface"));
  }

  @Test
  void aLadderOverAPassageFailsIt() {
    ConduitRowsTest test = conduit();
    test.climb();
    test.peers.add(Set.of(at(5, 90, 0)));

    assertEquals(List.of(at(5, 90, 0)), failed(test.check()).get("shafts_reach_the_surface"));
  }

  @Test
  void thinGroundFailsItButUnderAShaft() {
    ConduitRowsTest test = conduit();
    test.thin.clear();

    assertEquals(Set.of("cover"), failed(test.check()).keySet());
  }

  @Test
  void aDrainThatRisesFailsIt() {
    ConduitRowsTest test = conduit();
    test.drain.addAll(List.of(at(0, 90, 0), at(1, 89, 0), at(2, 90, 0)));

    assertOnly(test.check(), "drain_never_rises", at(2, 90, 0));
  }
}
