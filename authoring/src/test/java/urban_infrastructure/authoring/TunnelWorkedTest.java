package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Tunnel;

/// A built tunnel whose approach an earthwork has cut, moved and changed afterward. The line is at
/// y 64 along +x from 0 to 40, in ground that rises from its floor level at x 0.
final class TunnelWorkedTest {
  private static final long END = 40;

  private static final String STOP = "was cut or filled for the last build of this tunnel";

  private final BridgeSite site = new BridgeSite();

  private Formation.Decoded asked;

  TunnelWorkedTest() {
    site.bridge.put("clear_width", 5L);
    site.bridge.put("type", "std_bored");
    line(64, 0);
    site.ground = (x, _) -> Math.clamp(64 + x, 64, 90);
  }

  private void line(long y, long z) {
    site.bridge.put("path", List.of(new Position(0, y, z), new Position(END, y, z)));
  }

  /// Builds the tunnel and then what an earthwork does with its formation: it cuts down to each
  /// row, and receipts name it for the ground of each column it cut.
  private void buildWithEarthwork() {
    Solution solution = solved();
    site.build(accept(solution));
    asked = Formation.decode(solution.others().getFirst().data());
    for (Formation.Row row : asked.rows()) {
      if (site.ground.applyAsLong(row.x(), row.z()) > row.topY()) {
        for (long y = 100; y > row.topY(); y--) {
          var at = new Position(row.x(), y, row.z());
          String block = site.now(at).block();
          if (!block.equals("minecraft:air") && !block.startsWith("test:")) {
            site.put(at, new BlockState("minecraft:air", Map.of()));
          }
        }
        site.builders.put(new Position(row.x(), row.topY(), row.z()), by("grade"));
      }
    }
  }

  /// Names the earthwork for the ground of the columns beside the approach, as where the slopes of
  /// its cutting reach them.
  private void slopes(long fromZ, long toZ) {
    for (long x = 1; x <= 8; x++) {
      for (long z = fromZ; z <= toZ; z++) {
        site.builders.put(new Position(x, site.ground.applyAsLong(x, z), z), by("grade"));
      }
    }
  }

  @Test
  void aMoveOverTheCuttingStopsAndSaysWhatWorks() {
    buildWithEarthwork();
    for (long[] move : new long[][] {{64, 3}, {63, 0}}) {
      line(move[0], move[1]);

      Stopped stopped = stopped();

      assertTrue(stopped.summary().contains(STOP), stopped.summary());
      assertTrue(
          stopped.summary().contains("Move the line clear of that ground, solve and build"),
          stopped.summary());
      assertEquals("path", stopped.stops().getFirst().subject().orElseThrow().member().text());
    }
  }

  @Test
  void theSameDesignAndAnotherKitSolveOverTheCutting() {
    buildWithEarthwork();
    Solution again = solved();
    assertEquals(asked.rows(), Formation.decode(again.others().getFirst().data()).rows());

    site.kitFile = "another kit";
    solved();
  }

  @Test
  void aRaiseSolvesAndAsksForTheNewFloor() {
    buildWithEarthwork();
    line(66, 0);

    Formation.Decoded raised = Formation.decode(solved().others().getFirst().data());

    // The old cutting lies two under the new floor, and the floor is asked for over it.
    assertTrue(
        raised.rows().stream().anyMatch(row -> row.x() == 3 && row.z() == 0 && row.topY() == 66),
        raised.rows().toString());
  }

  @Test
  void aRaiseSolvesOverGroundThatAnEarthworkGaveBack() {
    buildWithEarthwork();
    // Ground high over the line, as behind a portal, that the earthwork once cut and gave back.
    for (Formation.Row row : asked.rows()) {
      if (row.topY() > 66) {
        site.builders.put(new Position(row.x(), row.topY(), row.z()), by("grade"));
      }
    }
    assertTrue(asked.rows().stream().anyMatch(row -> row.topY() > 66), asked.rows().toString());
    line(66, 0);

    solved();
  }

  @Test
  void aRaiseThatAlsoWidensStops() {
    buildWithEarthwork();
    line(66, 0);
    site.bridge.put("clear_width", 7L);

    assertTrue(stopped().summary().contains(STOP));
  }

  @Test
  void aRoadSolvedAgainDoesNotStopTheTunnelThatCarriesIt() {
    carry(64, 0, 5);
    buildWithEarthwork();
    site.hostSaved = "solved again over the cutting";
    solved();

    carry(66, 0, 5);
    solved();
  }

  @Test
  void aCarriedRoadThatMovesOrWidensStops() {
    for (long[] road : new long[][] {{63, 0, 5}, {64, 3, 5}, {64, 0, 9}}) {
      var one = new TunnelWorkedTest();
      one.carry(64, 0, 5);
      one.buildWithEarthwork();
      one.carry(road[0], road[1], road[2]);
      one.site.hostSaved = "moved";

      assertTrue(one.stopped().summary().contains(STOP), Arrays.toString(road));
    }
  }

  private void carry(long y, long z, long width) {
    site.road.put("line", List.of(new Position(0, y, z), new Position(END, y, z)));
    site.road.put("width", width);
    site.bridge.remove("path");
    site.bridge.remove("clear_width");
    site.bridge.put("carries", "road");
  }

  @Test
  void aMoveSolvesWhereTheAskWasNeverBuilt() {
    Solution solution = solved();
    accept(solution);
    // Another earthwork has written the ground under the approach, and not to the floor.
    for (Formation.Row row : Formation.decode(solution.others().getFirst().data()).rows()) {
      long surface = site.ground.applyAsLong(row.x(), row.z());
      if (surface != row.topY()) {
        site.builders.put(new Position(row.x(), surface, row.z()), by("pad"));
      }
    }
    line(64, 3);

    solved();
  }

  @Test
  void aMoveSolvesWhereNoReceiptSaysAnEarthworkBuilt() {
    buildWithEarthwork();
    site.builders.clear();
    line(64, 3);

    solved();
  }

  @Test
  void aMoveClearOfTheCuttingSolvesAndOneIntoItsSlopesStops() {
    buildWithEarthwork();
    line(64, 40);
    solved();

    // The slopes reach from the approach to the new place.
    slopes(1, 36);

    assertTrue(stopped().summary().contains(STOP));
  }

  @Test
  void theWayBackFromAClearPlaceSolves() {
    buildWithEarthwork();
    Map<Position, Builder> first = Map.copyOf(site.builders);
    line(64, 40);
    buildWithEarthwork();
    // The earthwork has given the first cutting back, and is still named for its ground.
    first.forEach((at, by) -> {
      site.builders.remove(at);
      site.builders.put(new Position(at.x(), site.ground.applyAsLong(at.x(), at.z()), at.z()), by);
    });
    line(64, 3);

    solved();
  }

  private static Builder by(String element) {
    return new Builder(new Name(element), false);
  }

  private Solved accept(Solution solution) {
    ByteBuffer formation = solution.others().getFirst().data();
    Solved solved;
    try {
      solved =
          Solved.read(
              solution.data(),
              StructureRoles.ALL,
              Tunnel.inputs(site.problem().element()),
              formation);
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
    site.files.put("solved", solution.data());
    site.files.put("formation", formation);
    for (var store : solution.storeFiles()) {
      site.stores.put(store.name().filename(), store.data());
    }
    return solved;
  }

  private Solution solved() {
    return switch (new StructureSolver(TunnelStructure::read).solve(site.problem(), null)) {
      case Solution solution -> solution;
      case Stopped stopped -> throw new AssertionError(stopped.summary());
      default -> throw new AssertionError("neither solved nor stopped");
    };
  }

  private Stopped stopped() {
    return (Stopped) new StructureSolver(TunnelStructure::read).solve(site.problem(), null);
  }
}
