package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;

/// A bridge that is built: what it solves to over itself and what it gives back.
final class BridgeRecordTest {
  /// The cells of a solved file that are written by a sweep or a part, with no block expected.
  private static Set<Position> set(Solved solved) {
    var laid = solved.cells().stream().filter(cell -> cell.expected() == null).toList();
    var lowered =
        (org.assemblyengine.authoring.api.Lowered)
            BridgeSite.lower(
                urban_infrastructure.StructureForms.forms(solved.line().sweep(), laid));
    return lowered.cells().keySet();
  }

  private static List<SolvedCell> expecting(Solved solved) {
    return solved.cells().stream().filter(cell -> cell.expected() != null).toList();
  }

  private static BridgeSite built(BridgeSite site) {
    site.build(site.accept(site.solved()));
    return site;
  }

  /// A valley with a flat bed of rock at 35 under 5 blocks of water, so that piers stand in it.
  private static BridgeSite overWater(String type) {
    BridgeSite site = BridgeSite.straight(type, 40);
    site.ground = (x, _) -> x <= 4 || x >= 36 ? 63 : 35;
    for (long x = 5; x <= 35; x++) {
      for (long y = 36; y <= 40; y++) {
        for (long z = -6; z <= 6; z++) {
          site.blocks.put(new Position(x, y, z), "minecraft:water");
        }
      }
    }
    site.bridge.put("in_water", 1);
    return site;
  }

  @Test
  void solvesToTheSameFileOnceItIsBuilt() {
    for (String type : List.of("std_piers", "std_bents", "std_beam")) {
      BridgeSite site = BridgeSite.straight(type, type.equals("std_beam") ? 14 : 40);
      // Ground that steps from column to column, so that a footing takes rock beside its leg.
      long length = type.equals("std_beam") ? 14 : 40;
      site.ground =
          (x, z) -> Math.max(40, Math.max(63 - x, x + 63 - length)) - Math.floorMod(x + z, 3L);
      Solution first = site.solved();
      site.build(site.accept(first));

      Solution again = site.solved();

      assertEquals(first.data(), again.data(), type);
      assertEquals(first.others().getFirst().data(), again.others().getFirst().data(), type);
      assertEquals(first.summary(), again.summary(), type);
    }
  }

  @Test
  void givesBackWhatAPierThatMovedHadTaken() {
    BridgeSite site = built(overWater("std_piers"));
    Set<Position> first = site.changes().keySet();

    site.bridge.put("span", 13L);
    Solved moved = site.accept(site.solved());
    site.build(moved);

    assertTrue(expecting(moved).stream().anyMatch(cell -> cell.part() != null), "nothing is back");
    // Nothing differs from the world as it was made but what the bridge stands in now.
    assertTrue(set(moved).containsAll(site.changes().keySet()), site.changes().toString());
    assertTrue(!first.equals(site.changes().keySet()));
  }

  @Test
  void givesBackEveryCellWhenTheLineLeavesIt() {
    BridgeSite site = built(overWater("std_bents"));

    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));
    Solved moved = site.accept(site.solved());
    site.build(moved);

    assertTrue(set(moved).containsAll(site.changes().keySet()), site.changes().toString());
    assertTrue(site.changes().keySet().stream().allMatch(at -> at.z() >= 16), "old cells remain");
  }

  @Test
  void leavesTheGroundAsItFoundItAfterOneMoveAndAnother() {
    for (String type : List.of("std_piers", "std_bents", "std_beam")) {
      long length = type.equals("std_beam") ? 14 : 40;
      BridgeSite site = BridgeSite.straight(type, length);
      // Ground that steps from column to column, with a river over the low part.
      site.ground =
          (x, z) -> Math.max(40, Math.max(63 - x, x + 63 - length)) - Math.floorMod(x + z, 3L);
      for (long x = -4; x <= length + 4; x++) {
        for (long z = -8; z <= 30; z++) {
          for (long y = site.ground.applyAsLong(x, z) + 1; y <= 52; y++) {
            site.blocks.put(new Position(x, y, z), "minecraft:water");
          }
        }
      }
      site.bridge.put("in_water", 1);
      built(site);

      // A few blocks to one side, over some of what it stood on.
      site.bridge.put("path", List.of(new Position(0, 64, 2), new Position(length, 64, 2)));
      site.build(site.accept(site.solved()));
      // Then well away.
      site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(length, 64, 20)));
      site.build(site.accept(site.solved()));

      assertEquals(
          List.of(), site.changes().keySet().stream().filter(at -> at.z() < 14).toList(), type);
    }
  }

  @Test
  void stopsOverABlockThatSomebodyPutInPlaceOfItsOwn() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40).valley(40));
    Position own =
        site.changes().keySet().stream().filter(at -> at.y() < 60).findFirst().orElseThrow();
    site.blocks.put(own, "minecraft:oak_planks");
    site.demolish(own);

    Stopped stopped = site.stopped();

    assertTrue(stopped.summary().contains("minecraft:oak_planks"), stopped.summary());
    assertEquals(own, stopped.stops().getFirst().box().min());
  }

  @Test
  void givesBackTheGroundOfAPierThatAKeepBoxNowHolds() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40).valley(40));
    // The lowest block of a pier near the middle.
    Position pier =
        site.changes().keySet().stream()
            .filter(at -> at.x() > 10 && at.x() < 30 && at.z() == 0)
            .min(java.util.Comparator.comparingLong(Position::y))
            .orElseThrow();
    site.bridge.put("keep", List.of(new Box(pier, pier)));

    Solved moved = site.accept(site.solved());

    assertTrue(
        expecting(moved).stream().anyMatch(cell -> cell.at().equals(pier)), "not given back");
    site.build(moved);
    assertEquals(null, site.changes().get(pier));
  }

  @Test
  void solvesAgainAfterItsSolvedFileIsDamaged() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40).valley(40));
    ByteBuffer saved = site.files.get("solved");
    byte[] damaged = new byte[saved.remaining()];
    saved.duplicate().get(damaged);
    damaged[damaged.length / 2] ^= 1;
    site.files.put("solved", ByteBuffer.wrap(damaged));

    assertTrue(site.solve() instanceof Solution);
  }

  @Test
  void leavesAPlantInACarriedDeckToTheElementThatLaysIt() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    var plant = new Position(20, 64, 0);
    site.blocks.put(plant, "minecraft:moss_carpet");

    Solved solved = site.accept(site.solved());

    assertTrue(expecting(solved).stream().noneMatch(cell -> cell.at().equals(plant)));
  }

  @Test
  void namesTheBuiltBlockInAFootingsCell() {
    BridgeSite clear = BridgeSite.straight("std_piers", 40).valley(40);
    Position footing =
        set(clear.accept(clear.solved())).stream()
            .filter(at -> at.x() > 10 && at.x() < 30 && at.z() == 0)
            .min(java.util.Comparator.comparingLong(Position::y))
            .orElseThrow();
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.blocks.put(footing, "minecraft:oak_planks");

    Stopped stopped = site.stopped();

    String cell = "[" + footing.x() + ", " + footing.y() + ", " + footing.z() + "]";
    assertTrue(
        stopped
            .summary()
            .endsWith(
                "the minecraft:oak_planks at "
                    + cell
                    + " is neither known natural ground nor named in crosses."),
        stopped.summary());
  }

  @Test
  void clearsTheOtherHalfOfATallPlantThatAFootingCoversHalfOf() {
    BridgeSite bare = BridgeSite.straight("std_piers", 40).valley(40);
    Set<Position> set = set(bare.accept(bare.solved()));
    Position low =
        set.stream()
            .filter(at -> at.y() == bare.ground.applyAsLong(at.x(), at.z()) + 1)
            .filter(at -> !set.contains(new Position(at.x(), at.y() + 1, at.z())))
            .min(java.util.Comparator.comparingLong(Position::x).thenComparingLong(Position::z))
            .orElseThrow();
    var high = new Position(low.x(), low.y() + 1, low.z());
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.plants.put(low, new BlockState("minecraft:tall_grass", Map.of("half", "lower")));
    site.plants.put(high, new BlockState("minecraft:tall_grass", Map.of("half", "upper")));

    Solved solved = site.accept(site.solved());

    assertEquals(
        List.of(high), expecting(solved).stream().map(SolvedCell::at).collect(Collectors.toList()));
  }

  @Test
  void leavesAirWhereAFelledLogWouldComeBackIntoTheHeadroom() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x <= 0 || x >= 40 ? 55 : 40;
    for (long y = 41; y <= 66; y++) {
      site.blocks.put(new Position(12, y, 0), "minecraft:oak_log");
    }
    built(site);
    var deck = new Position(12, 64, 0);
    assertTrue(site.changes().containsKey(deck), "the deck takes the trunk's cell");

    site.bridge.put("path", List.of(new Position(0, 60, 0), new Position(40, 60, 0)));
    site.build(site.accept(site.solved()));

    assertEquals("minecraft:air", site.block(12, 64, 0));
  }
}
