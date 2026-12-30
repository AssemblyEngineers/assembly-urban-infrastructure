package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureRoles;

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
  void aCellOutsideTheCaptureIsNoneOfItsOwn() {
    BridgeSite site = built(BridgeSite.straight("std_beam", 14));
    Position far =
        site.changes().keySet().stream().filter(at -> at.x() > 10).findFirst().orElseThrow();
    assertTrue(StructureRecord.open(site.problem()).owns(far));

    site.captured = new Box(BridgeSite.BOUNDS.min(), new Position(10, 127, 63));
    StructureRecord record = StructureRecord.open(site.problem());

    assertFalse(record.owns(far));
    assertTrue(record.leftOfItsOwn(Set.of()).isEmpty());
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

  /// A block of the bridge is broken, and its cell fills, before the plan that moves the bridge is
  /// built. The ground there is still owed, until a plan has given it back.
  @Test
  void givesBackGroundThatWaterTookBeforeThePlanWasBuilt() {
    var water = new BlockState("minecraft:water", Map.of("level", "0"));
    var ground = new Position(20, 64, 0);
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.blocks.put(ground, "minecraft:dirt");
    built(site);
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));
    site.accept(site.solved());
    site.put(ground, water);

    site.build(site.accept(site.solved()));

    assertEquals("minecraft:dirt", site.now(ground).block());
    site.put(ground, water);
    assertTrue(
        expecting(site.accept(site.solved())).stream().noneMatch(cell -> cell.at().equals(ground)));
  }

  @Test
  void writesNoPlantIntoWaterThatTookItsCellBeforeThePlan() {
    var plant = new Position(20, 64, 0);
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.blocks.put(plant, "minecraft:poppy");
    built(site);
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));
    site.accept(site.solved());
    site.put(plant, new BlockState("minecraft:water", Map.of("level", "0")));

    Solved again = site.accept(site.solved());

    assertTrue(expecting(again).stream().noneMatch(cell -> cell.at().equals(plant)));
  }

  private static final BlockState WATER = new BlockState("minecraft:water", Map.of("level", "0"));

  /// A bridge on ground that rises to its deck at both ends.
  private static BridgeSite flush() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> Math.max(40, Math.max(64 - Math.max(0, x), 64 - Math.max(0, 40 - x)));
    return site;
  }

  private static void move(BridgeSite site, long z) {
    site.bridge.put("path", List.of(new Position(0, 64, z), new Position(40, 64, z)));
  }

  /// Where a solve gives ground back.
  private static List<Position> ground(Solved solved) {
    return expecting(solved).stream()
        .filter(cell -> cell.part() != null && cell.part().role().equals(StructureRoles.GROUND))
        .map(SolvedCell::at)
        .toList();
  }

  private static boolean writes(Solved solved, Position at) {
    return expecting(solved).stream().anyMatch(cell -> cell.at().equals(at));
  }

  /// Snow that falls again where a plan took it is no sign that the plan was not built.
  @Test
  void leavesAChannelAfterSnowHasFallenAgainWhereItsPlanTookIt() {
    var snow = new BlockState("minecraft:snow", Map.of("layers", "1"));
    for (boolean taken : new boolean[] {false, true}) {
      BridgeSite site = flush();
      for (long x = -6; x <= 46; x++) {
        for (long z = -6; z <= 26; z++) {
          site.plants.put(new Position(x, site.ground.applyAsLong(x, z) + 1, z), snow);
        }
      }
      built(site);
      move(site, 20);
      Solved moved = site.accept(site.solved());
      Position channel = ground(moved).getFirst();
      if (taken) {
        // Water takes the cell before the plan is built, so the history counts its ground.
        site.put(channel, WATER);
        moved = site.accept(site.solved());
      }
      site.build(moved);
      expecting(moved).stream()
          .filter(cell -> cell.part() == null && cell.expected().block().equals(snow.block()))
          .forEach(cell -> site.put(cell.at(), snow));
      site.put(channel, WATER);

      assertFalse(writes(site.accept(site.solved()), channel), "taken " + taken);
    }
  }

  @Test
  void leavesAChannelInTheBuiltPartOfAPlanThatIsBuiltInPart() {
    BridgeSite site = built(flush());
    move(site, 20);
    Solved moved = site.accept(site.solved());
    for (SolvedCell cell : expecting(moved)) {
      if (cell.at().x() < 20) {
        site.put(
            cell.at(),
            cell.part() == null
                ? new BlockState("minecraft:air", Map.of())
                : cell.part().content());
      }
    }
    Position channel = ground(moved).stream().filter(at -> at.x() < 20).findFirst().orElseThrow();
    site.put(channel, WATER);

    assertFalse(writes(site.accept(site.solved()), channel));
  }

  @Test
  void stillWritesGroundThatWaterTookWhereItsPlanIsBuiltInPart() {
    BridgeSite site = built(flush());
    move(site, 20);
    List<Position> back = ground(site.accept(site.solved()));
    Position channel = back.getFirst();
    site.put(channel, WATER);
    Solved rewritten = site.accept(site.solved());
    assertTrue(writes(rewritten, channel));
    SolvedCell other =
        expecting(rewritten).stream()
            .filter(cell -> back.contains(cell.at()) && !cell.at().equals(channel))
            .findFirst()
            .orElseThrow();
    site.put(other.at(), other.part().content());

    assertTrue(writes(site.accept(site.solved()), channel));
  }

  @Test
  void givesBackGroundThatFlowingWaterTookBeforeThePlanWasBuilt() {
    BridgeSite site = built(flush());
    move(site, 20);
    Position channel = ground(site.accept(site.solved())).getFirst();
    site.put(channel, new BlockState("minecraft:water", Map.of("level", "3")));

    assertTrue(writes(site.accept(site.solved()), channel));
  }

  /// The solver reads the water that stands in a cell, though the history is shown its ground, so a
  /// line that comes back before any plan is built is judged at its first solve.
  @Test
  void stopsAtOnceWhereItComesBackOverWaterThatItMayNotDisplace() {
    BridgeSite site = built(flush());
    move(site, 20);
    Position channel = ground(site.accept(site.solved())).getFirst();
    site.put(channel, WATER);
    move(site, 0);

    String reason = site.stopped().summary();

    assertTrue(reason.contains("would displace water"), reason);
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

  private static BridgeSite carrying() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    return site;
  }

  @Test
  void leavesTheCarriedDeckAndTheRoomOverItToTheElementThatLaysIt() {
    BridgeSite site = carrying();
    var over = new Position(20, 65, 0);
    site.blocks.put(over, "minecraft:moss_carpet");
    // Trunks from the valley's floor up through the carried deck, which the supports fell.
    for (long x = 8; x <= 32; x += 2) {
      for (long y = 41; y <= 64; y++) {
        site.blocks.put(new Position(x, y, 0), "minecraft:oak_log");
      }
      site.blocks.put(new Position(x, 50, 1), "minecraft:oak_leaves");
    }

    Solved solved = site.accept(site.solved());

    assertTrue(expecting(solved).stream().anyMatch(cell -> cell.at().y() < 60), "nothing felled");
    assertEquals(
        List.of(),
        expecting(solved).stream().map(SolvedCell::at).filter(at -> at.y() >= 64).toList());
  }

  @Test
  void leavesAPlantThatTheCarriedDeckLaysOverWhatItBuilds() {
    BridgeSite site = carrying();
    var deck = new HashSet<Position>();
    for (long x = 0; x <= 40; x++) {
      var at = new Position(x, 64, 0);
      site.blocks.put(at, "minecraft:moss_carpet");
      deck.add(at);
    }

    Solved solved = site.accept(site.solved());

    assertTrue(expecting(solved).stream().noneMatch(cell -> deck.contains(cell.at())));
  }

  /// Dirt beside the deck of a carried road touches nothing until the road is laid.
  @Test
  void leavesWhatWillTouchTheDeckThatItsHostIsStillToLay() throws IOException {
    BridgeSite site = carrying();
    var beside = new Position(20, 64, 3);
    var deck = new Position(20, 64, 2);
    site.blocks.put(beside, "minecraft:dirt");
    // Trunks that the supports fell, so that the solve takes blocks and asks what is left.
    for (long x = 8; x <= 32; x += 2) {
      trunk(site, x, 0, 41, 50);
      site.blocks.put(new Position(x, 51, 0), "minecraft:oak_leaves");
    }
    var counted = new ArrayList<Boolean>();
    site.stranded =
        (gone, put) -> {
          counted.add(put.containsKey(deck));
          boolean empty = !site.block(20, 64, 2).equals("minecraft:gray_concrete");
          return !put.isEmpty() && !put.containsKey(deck) && empty ? List.of(beside) : List.of();
        };
    assertEquals(1, at(site.accept(site.solved()), beside).size(), "the road claims nothing yet");

    var claims = Formation.builder();
    claims.hold(20, 2, 64, 64, new BlockState("minecraft:air", Map.of()));
    var bytes = new ByteArrayOutputStream();
    claims.writeTo(bytes);
    site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));
    Solved before = site.accept(site.solved());
    site.blocks.put(deck, "minecraft:water");
    Solved flooded = site.accept(site.solved());
    site.put(deck, new BlockState("minecraft:gray_concrete", Map.of()));
    counted.clear();
    Solved after = site.accept(site.solved());

    assertEquals(List.of(), at(before, beside));
    assertEquals(List.of(), at(flooded, beside));
    assertEquals(List.of(), at(after, beside));
    assertFalse(counted.contains(true), "the road's own block stands for itself");
  }

  @Test
  void leavesTheLogsItBuiltWhereTheyComeToBeInTheDeckItCarries() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.relaid = BridgeRecordTest::ofLogs;
    // Trunks in every column of the deck at x 12, which the bridge builds over with its own logs.
    for (long z = -1; z <= 1; z++) {
      trunk(site, 12, z, 41, 66);
      site.blocks.put(new Position(12, 67, z), "minecraft:oak_leaves");
    }
    built(site);
    // Then it carries a road that crosses its old line in those columns.
    site.road.put("line", List.of(new Position(12, 64, -20), new Position(12, 64, 20)));
    site.road.put("width", 1L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");

    Solved solved = site.accept(site.solved());

    assertEquals(
        List.of(),
        expecting(solved).stream()
            .map(SolvedCell::at)
            .filter(at -> at.x() == 12 && at.y() == 64 && Math.abs(at.z()) <= 1)
            .toList());
  }

  @Test
  void takesNoHalfOfATallPlantFromTheDeckItCarries() {
    BridgeSite bare = carrying();
    Set<Position> set = set(bare.accept(bare.solved()));
    // A cell that the bridge sets directly under a block of the carried deck.
    Position low =
        set.stream()
            .filter(at -> at.y() == 63 && Math.abs(at.z()) <= 2)
            .min(java.util.Comparator.comparingLong(Position::x).thenComparingLong(Position::z))
            .orElseThrow();
    var high = new Position(low.x(), 64, low.z());
    BridgeSite site = carrying();
    site.plants.put(low, new BlockState("minecraft:tall_grass", Map.of("half", "lower")));
    site.plants.put(high, new BlockState("minecraft:tall_grass", Map.of("half", "upper")));

    // The half in the deck is the host's, so the bridge stops rather than take it.
    assertEquals(
        "The structure would leave half of minecraft:tall_grass. Cover both of its blocks or neither.",
        site.stopped().summary());
  }

  @Test
  void clearsThePlantsThatARemovalLeavesOnNothing() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    // A plant in the room over the deck, and one out of it that stands on the first.
    var low = new Position(12, 72, 0);
    var high = new Position(12, 90, 0);
    site.blocks.put(low, "minecraft:moss_carpet");
    site.blocks.put(high, "minecraft:moss_carpet");
    site.stranded =
        (gone, _) -> gone.contains(low) && !gone.contains(high) ? List.of(high) : List.of();

    Solved solved = site.accept(site.solved());

    assertEquals(
        Set.of(low, high),
        expecting(solved).stream().map(SolvedCell::at).collect(Collectors.toSet()));
  }

  @Test
  void stopsWhereARemovalWouldLeaveABlockOnNothing() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    var low = new Position(12, 72, 0);
    var sign = new Position(12, 90, 0);
    site.blocks.put(low, "minecraft:moss_carpet");
    site.blocks.put(sign, "minecraft:oak_sign");
    site.stranded = (gone, _) -> gone.contains(low) ? List.of(sign) : List.of();

    Stopped stopped = site.stopped();

    assertEquals(
        "The bridge arch cannot clear its plants or snow: the minecraft:oak_sign at [12, 90, 0]"
            + " would be left on nothing.",
        stopped.summary());
  }

  @Test
  void namesTheTreesWhereCuttingOneWouldLeaveABlockOnNothing() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    var low = new Position(12, 72, 0);
    var sign = new Position(12, 90, 0);
    // A leaf in the room over the deck, on a branch whose trunk is beside it.
    site.blocks.put(new Position(12, 72, 3), "minecraft:oak_log");
    for (long z = 1; z <= 2; z++) {
      site.blocks.put(new Position(12, 72, z), "minecraft:oak_leaves");
    }
    site.blocks.put(low, "minecraft:oak_leaves");
    site.blocks.put(sign, "minecraft:oak_sign");
    site.stranded = (gone, _) -> gone.contains(low) ? List.of(sign) : List.of();

    Stopped stopped = site.stopped();

    assertTrue(stopped.summary().contains(" cannot clear its trees: "), stopped.summary());
  }

  @Test
  void leavesOutALeafWhoseTreeAMoveFells() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    // A tree beside the deck whose leaves reach into its edge, with a branch on the other side.
    for (long y = 41; y <= 66; y++) {
      site.blocks.put(new Position(12, y, 5), "minecraft:oak_log");
    }
    site.blocks.put(new Position(12, 66, 6), "minecraft:oak_log");
    for (long z = 1; z <= 4; z++) {
      site.blocks.put(new Position(12, 64, z), "minecraft:oak_leaves");
    }
    built(site);
    var covered = new Position(12, 64, 1);
    assertTrue(site.changes().containsKey(covered), "the deck takes the leaf's cell");

    // The bridge moves to the branch, which fells the tree but writes nothing in its trunk.
    site.bridge.put("path", List.of(new Position(0, 64, 7), new Position(40, 64, 7)));
    site.build(site.accept(site.solved()));

    assertEquals("minecraft:air", site.block(12, 64, 1));
  }

  /// Two trunks that go up through the deck of a built bridge, which then moves away.
  private static BridgeSite movedOffTwoTrunks() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    for (long x = 12; x <= 16; x += 4) {
      trunk(site, x, 0, 41, 66);
      site.blocks.put(new Position(x, 67, 0), "minecraft:oak_leaves");
    }
    built(site);
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));
    return site;
  }

  @Test
  void givesBackNothingOfATreeThatItFelledWhereItBuilt() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    // Two trunks that go up through the deck, so a pier stands where one of them did at most.
    for (long x = 12; x <= 16; x += 4) {
      for (long y = 41; y <= 66; y++) {
        site.blocks.put(new Position(x, y, 0), "minecraft:oak_log");
      }
      site.blocks.put(new Position(x, 67, 0), "minecraft:oak_leaves");
    }
    built(site);
    assertTrue(site.changes().containsKey(new Position(12, 64, 0)), "the deck takes a log's cell");

    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));
    site.build(site.accept(site.solved()));

    assertEquals(
        List.of(),
        site.changes().entrySet().stream()
            .filter(change -> change.getKey().z() < 14)
            .filter(change -> !change.getValue().equals("minecraft:air"))
            .toList());
    for (long x = 12; x <= 16; x += 4) {
      for (long y = 41; y <= 66; y++) {
        assertEquals("minecraft:air", site.block(x, y, 0), "trunk at " + x + ", " + y);
      }
    }
  }

  @Test
  void owesTheCellsOfATreeThatItDoesNotGiveBack() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    var taken = new Position(12, 64, 0);
    for (long y = 41; y <= 66; y++) {
      site.blocks.put(new Position(12, y, 0), "minecraft:oak_log");
    }
    site.blocks.put(new Position(12, 67, 0), "minecraft:oak_leaves");
    built(site);
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));

    Solved moved = site.accept(site.solved());

    // An earthwork that felled the same tree puts back a cell that is owed, and leaves one that is
    // given back to the bridge.
    Formation.Claim claim =
        claims(site).stream()
            .filter(one -> one.x() == taken.x() && one.z() == taken.z())
            .filter(one -> one.fromY() <= taken.y() && taken.y() <= one.toY())
            .findFirst()
            .orElseThrow();
    assertEquals(Formation.Holding.OWED, claim.holding());
    assertEquals("minecraft:oak_log", claim.original().block());
    assertTrue(expecting(moved).stream().anyMatch(cell -> cell.at().equals(taken)));
  }

  private static List<Formation.Claim> claims(BridgeSite site) {
    return Formation.decode(site.solved().others().getFirst().data()).claims();
  }

  /// The block that a solve's claim on a cell names as the one there before the bridge.
  private static String claimed(Solution solution, Position at) {
    return Formation.decode(solution.others().getFirst().data()).claims().stream()
        .filter(claim -> claim.x() == at.x() && claim.z() == at.z())
        .filter(claim -> claim.fromY() <= at.y() && at.y() <= claim.toY())
        .findFirst()
        .orElseThrow()
        .original()
        .block();
  }

  @Test
  void claimsAirWhereItHasBuiltOverATreeThatItFelled() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    trunk(site, 12, 0, 41, 66);
    site.blocks.put(new Position(12, 67, 0), "minecraft:oak_leaves");
    var deck = new Position(12, 64, 0);
    Solution first = site.solved();
    // The tree still stands, so an earthwork solved now fells it too and saves its log.
    assertEquals("minecraft:oak_log", claimed(first, deck));
    site.build(site.accept(first));

    Solution again = site.solved();
    // One added now never saw the tree, and must not put its log back.
    assertEquals("minecraft:air", claimed(again, deck));
    site.accept(again);
    assertEquals("minecraft:air", claimed(site.solved(), deck));
  }

  @Test
  void keepsItsClaimOnAWaterloggedLeafThatAFootingTook() {
    Position foot = footOverWater();
    BridgeSite site = overWater("std_piers");
    site.plants.put(
        foot,
        new BlockState(
            "minecraft:oak_leaves", Map.of("persistent", "true", "waterlogged", "true")));
    built(site);

    Solution again = site.solved();

    assertEquals("minecraft:oak_leaves", claimed(again, foot));
    site.accept(again);
    // The next solve reads the water of the cell from that claim, and so answers the same.
    assertEquals(again.data(), site.solved().data());
  }

  @Test
  void solvesAgainOverTreesThatAnAcceptedSolveWouldFellAndNeverDid() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    for (long x = 12; x <= 16; x += 4) {
      trunk(site, x, 0, 41, 66);
      site.blocks.put(new Position(x, 67, 0), "minecraft:oak_leaves");
    }
    site.accept(site.solved());

    // The same design again, one that would clear the trunks from beside them, and one well away.
    site.accept(site.solved());
    site.bridge.put("path", List.of(new Position(0, 64, 1), new Position(40, 64, 1)));
    site.accept(site.solved());
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));
    site.build(site.accept(site.solved()));

    for (long x = 12; x <= 16; x += 4) {
      for (long y = 41; y <= 66; y++) {
        assertEquals("minecraft:oak_log", site.block(x, y, 0), "trunk at " + x + ", " + y);
      }
    }
  }

  @Test
  void clearsAPlantThatCameToStandOnItsDeck() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40));
    var low = new Position(20, 65, 0);
    var high = new Position(20, 66, 0);
    site.plants.put(low, new BlockState("minecraft:tall_grass", Map.of("half", "lower")));
    site.plants.put(high, new BlockState("minecraft:tall_grass", Map.of("half", "upper")));

    Solved again = site.accept(site.solved());

    assertEquals(
        Set.of(low, high),
        expecting(again).stream().map(SolvedCell::at).collect(Collectors.toSet()));
  }

  /// A bridge whose every block is a log, with one trunk where a pier of it stands.
  private static BridgeSite pierInATrunk() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.relaid = BridgeRecordTest::ofLogs;
    trunk(site, 16, 0, 41, 66);
    site.blocks.put(new Position(16, 67, 0), "minecraft:oak_leaves");
    return site;
  }

  private static void moveTo(BridgeSite site, long z) {
    site.bridge.put("path", List.of(new Position(0, 64, z), new Position(40, 64, z)));
  }

  /// The cells of the trunk at x 16 that still hold a log.
  private static List<Long> logs(BridgeSite site) {
    return LongStream.rangeClosed(41, 66)
        .filter(y -> site.block(16, y, 0).equals("minecraft:oak_log"))
        .boxed()
        .toList();
  }

  /// A stone bridge that felled a trunk at x 16 and moved on, and a trunk of logs set where that
  /// one stood: none of them is a log that the bridge set.
  @Test
  void leavesTheLogsThatSomebodySetsWhereATrunkThatItFelledStood() {
    for (long by : new long[] {1, 2}) {
      BridgeSite site = BridgeSite.straight("std_piers", 40);
      trunk(site, 16, 0, 41, 66);
      site.blocks.put(new Position(16, 67, 0), "minecraft:oak_leaves");
      built(site);
      moveTo(site, by);
      site.build(site.accept(site.solved()));
      List<Long> put =
          LongStream.rangeClosed(41, 66)
              .filter(y -> site.block(16, y, 0).equals("minecraft:air"))
              .boxed()
              .toList();
      var log = new BlockState("minecraft:oak_log", Map.of());
      put.forEach(y -> site.put(new Position(16, y, 0), log));

      Outcome outcome = site.solve();

      assertFalse(put.isEmpty(), "moved by " + by);
      // The solve stops at a log that is in its way, and plans over none of the others.
      if (outcome instanceof Stopped stopped) {
        assertTrue(stopped.summary().contains("minecraft:oak_log"), stopped.summary());
      } else {
        site.build(site.accept((Solution) outcome));
        assertTrue(logs(site).containsAll(put), "moved by " + by + ": " + logs(site));
      }
    }
  }

  /// A tree grows beside a pier. A move fells it, is never built, and another follows. By two the
  /// move sets logs of its own where the tree stands, and by three it only fells the tree, which
  /// stands in the way of its deck.
  @Test
  void leavesATreeThatGrewBesideItsPiersWhereAMoveWasNeverBuilt() {
    for (long by : new long[] {2, 3}) {
      long x = by == 2 ? 16 : 17;
      BridgeSite site = built(pierInATrunk());
      // Over the footing, which reaches the cell below.
      trunk(site, x, 2, 42, 66);
      site.blocks.put(new Position(x, 67, 2), "minecraft:oak_leaves");
      moveTo(site, by);
      site.accept(site.solved());
      moveTo(site, 20);

      site.build(site.accept(site.solved()));

      assertEquals(
          LongStream.rangeClosed(42, 66).boxed().toList(),
          LongStream.rangeClosed(42, 66)
              .filter(y -> site.block(x, y, 2).equals("minecraft:oak_log"))
              .boxed()
              .toList(),
          "moved by " + by);
    }
  }

  /// Once a move is built, what somebody sets where the logs of the bridge's own stood is theirs,
  /// beside the new pier too.
  @Test
  void leavesTheLogsThatSomebodySetsBackOnceItsMoveIsBuilt() {
    for (long by : new long[] {1, 10}) {
      BridgeSite site = built(pierInATrunk());
      moveTo(site, by);
      site.build(site.accept(site.solved()));
      var log = new BlockState("minecraft:oak_log", Map.of());
      List<Long> put =
          LongStream.rangeClosed(42, 66)
              .filter(y -> site.block(16, y, 0).equals("minecraft:air"))
              .boxed()
              .toList();
      put.forEach(y -> site.put(new Position(16, y, 0), log));

      Outcome outcome = site.solve();

      assertFalse(put.isEmpty(), "moved by " + by);
      if (outcome instanceof Stopped stopped) {
        assertTrue(stopped.summary().contains("minecraft:oak_log"), stopped.summary());
      } else {
        site.build(site.accept((Solution) outcome));
        assertTrue(logs(site).containsAll(put), "moved by " + by + ": " + logs(site));
      }
    }
  }

  /// A kit without logs never takes one, where the plan that was never built only fells a tree.
  @Test
  void leavesATreeBesideStonePiersWhereAMoveThatFelledItWasNeverBuilt() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40));
    // A tree of two trunks. The move would set a pier in the far one, and so fell the near one,
    // which stands beside a pier of the bridge.
    for (long z = 2; z <= 3; z++) {
      trunk(site, 16, z, 42, 63);
      site.blocks.put(new Position(16, 64, z), "minecraft:oak_leaves");
    }
    moveTo(site, 3);
    site.accept(site.solved());
    moveTo(site, 20);

    site.build(site.accept(site.solved()));

    assertEquals(
        LongStream.rangeClosed(42, 63).boxed().toList(),
        LongStream.rangeClosed(42, 63)
            .filter(y -> site.block(16, y, 2).equals("minecraft:oak_log"))
            .boxed()
            .toList());
  }

  /// The trunks of a tree wider than the piers, so that most logs of the piers touch no block that
  /// a plan wrote.
  @Test
  void takesItsLogsThatTouchOnlyOthersOfItsOwn() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.relaid = BridgeRecordTest::ofLogs;
    for (long x = 15; x <= 18; x++) {
      for (long z = -1; z <= 2; z++) {
        trunk(site, x, z, 41, 66);
        site.blocks.put(new Position(x, 67, z), "minecraft:oak_leaves");
      }
    }
    built(site);
    moveTo(site, 10);
    site.accept(site.solved());
    moveTo(site, 20);

    site.build(site.accept(site.solved()));

    var left = new ArrayList<Position>();
    for (long x = 15; x <= 18; x++) {
      for (long z = -1; z <= 2; z++) {
        for (long y = 41; y <= 62; y++) {
          if (site.block(x, y, z).equals("minecraft:oak_log")) {
            left.add(new Position(x, y, z));
          }
        }
      }
    }
    assertEquals(List.of(), left);
  }

  @Test
  void expectsTheAirWhereABlockThatSomebodyTookOutOfAPierInATrunkWas() {
    BridgeSite ofStone = pierInATrunk();
    ofStone.relaid = lowered -> lowered;
    for (BridgeSite site : List.of(pierInATrunk(), ofStone)) {
      built(site);
      var at = new Position(16, 50, 0);
      site.put(at, new BlockState("minecraft:air", Map.of()));
      moveTo(site, 20);

      Solved moved = site.accept(site.solved());

      // A plan that expected the log or the stone there would not apply.
      assertEquals(
          List.of(),
          moved.cells().stream()
              .filter(cell -> cell.at().equals(at) && cell.expected() != null)
              .filter(cell -> !cell.expected().block().equals("minecraft:air"))
              .toList());
    }
  }

  @Test
  void stopsAtWaterThatSomebodySetsWhereALogOfItsOwnStoodInATrunk() {
    BridgeSite site = built(pierInATrunk());
    var at = new Position(16, 52, 0);
    site.put(at, new BlockState("minecraft:water", Map.of("level", "0")));

    Outcome outcome = site.solve();

    assertTrue(outcome instanceof Stopped, () -> "solved: " + ((Solution) outcome).summary());
  }

  /// A trunk that lay another way than the logs of the bridge's piers is not the block that the
  /// bridge set, so its own log goes, though an earthwork fits.
  @Test
  void takesItsLogFromATrunkThatLayAnotherWayThoughAnEarthworkFits() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.relaid = BridgeRecordTest::ofLogs;
    var lying = new BlockState("minecraft:oak_log", Map.of("axis", "x"));
    LongStream.rangeClosed(41, 66).forEach(y -> site.plants.put(new Position(16, y, 0), lying));
    site.blocks.put(new Position(16, 67, 0), "minecraft:oak_leaves");
    built(site);
    site.namers.put("fits", List.of(new Name("land")));
    moveTo(site, 10);

    site.build(site.accept(site.solved()));

    assertEquals(List.of(), logs(site));
  }

  @Test
  void keepsItsClaimOnATrunkThatTouchesABlockOfItsHostsAtAnEdge() throws IOException {
    BridgeSite site = carrying();
    var claims = Formation.builder();
    trunk(site, 16, 0, 48, 57);
    site.blocks.put(new Position(16, 58, 0), "minecraft:oak_leaves");
    // The host's block touches the trunk at a corner only, and the crown at an edge.
    claims.hold(17, 1, 58, 58, new BlockState("minecraft:oak_leaves", Map.of()));
    var bytes = new ByteArrayOutputStream();
    claims.writeTo(bytes);
    site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));
    site.build(site.accept(site.solved()));

    Solution again = site.solved();

    assertEquals("minecraft:oak_log", claimed(again, new Position(16, 52, 0)));
  }

  /// Ground that a follower's block took the place of, and that the bridge then built in, is back
  /// once the bridge moves on. The Engine tells which block stood there first.
  @Test
  void givesBackTheGroundThatAFollowersBlockStoodIn() {
    Position at = groundThatTheBridgeTakes();
    BridgeSite site = intoABank();
    fence(site, at, LAMPS);
    site.firstBlocks.put(at, new BlockState("minecraft:stone", Map.of()));
    built(site);
    site.builders.clear();
    moveTo(site, 30);

    site.build(site.accept(site.solved()));

    assertEquals("minecraft:stone", site.block(at.x(), at.y(), at.z()));
  }

  /// The accepted solve holds the cell, and the follower's block still stands in it.
  @Test
  void solvesAgainWhereTheSolveThatTookAFollowersCellIsNotBuilt() {
    Position at = groundThatTheBridgeTakes();
    BridgeSite site = intoABank();
    fence(site, at, LAMPS);
    site.firstBlocks.put(at, new BlockState("minecraft:stone", Map.of()));
    site.accept(site.solved());

    site.build(site.accept(site.solved()));
    site.builders.clear();
    moveTo(site, 30);
    site.build(site.accept(site.solved()));

    assertEquals("minecraft:stone", site.block(at.x(), at.y(), at.z()));
  }

  /// The other half of such a plant may not be a cell of the follower's, so no half comes back.
  @Test
  void givesBackNoHalfOfATallPlantThatStoodUnderAFollowersBlock() {
    Position at = groundThatTheBridgeTakes();
    for (String plant : List.of("minecraft:tall_grass", "minecraft:tall_seagrass")) {
      BridgeSite site = intoABank();
      fence(site, at, LAMPS);
      site.firstBlocks.put(at, new BlockState(plant, Map.of("half", "lower")));
      built(site);
      site.builders.clear();
      moveTo(site, 30);

      site.build(site.accept(site.solved()));

      assertEquals("minecraft:air", site.block(at.x(), at.y(), at.z()), plant);
    }
  }

  /// A bridge on piers whose start is cut into a bank of rock.
  private static BridgeSite intoABank() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x <= 4 ? 66 : 40;
    return site;
  }

  /// The lowest cell of the ground that such a bridge builds in.
  private static Position groundThatTheBridgeTakes() {
    BridgeSite site = built(intoABank());
    return site.changes().keySet().stream()
        .filter(cell -> cell.y() <= site.ground.applyAsLong(cell.x(), cell.z()))
        .min(FixtureChanges.ORDER)
        .orElseThrow();
  }

  private static final Builder LAMPS = new Builder(new Name("lamps"), true);

  /// A fence that an element put into a cell, as the Engine tells it.
  private static void fence(BridgeSite site, Position at, Builder builder) {
    site.put(at, new BlockState("minecraft:oak_fence", Map.of()));
    site.builders.put(at, builder);
  }

  @Test
  void takesACellThatAnElementThatFollowsItBuiltIn() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    fence(site, new Position(20, 64, 0), LAMPS);

    Outcome outcome = site.solve();

    assertTrue(outcome instanceof Solution, () -> ((Stopped) outcome).summary() + " " + site.asked);
  }

  @Test
  void takesTheRoomOfASupportThatAFollowerBuiltIn() {
    // No layout can place a support through the fence, so the solve never comes to its cells.
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    for (long x = 1; x < 40; x++) {
      fence(site, new Position(x, 50, 0), LAMPS);
    }

    Outcome outcome = site.solve();

    assertTrue(outcome instanceof Solution, () -> ((Stopped) outcome).summary() + " " + site.asked);
  }

  @Test
  void leavesTheWaterWhereAFollowersBlockStoodInIt() {
    Position at =
        built(overWater("std_piers")).changes().keySet().stream()
            .filter(cell -> cell.y() >= 36 && cell.y() <= 40)
            .min(FixtureChanges.ORDER)
            .orElseThrow();
    BridgeSite site = overWater("std_piers");
    site.put(at, new BlockState("minecraft:oak_fence", Map.of("waterlogged", "true")));
    site.builders.put(at, LAMPS);
    Solution first = site.solved();
    // An earthwork reads from the claim what was there before the bridge.
    assertEquals("minecraft:water", claimed(first, at));
    site.build(site.accept(first));
    site.builders.clear();
    moveTo(site, 30);

    site.build(site.accept(site.solved()));

    assertEquals("minecraft:water", site.block(at.x(), at.y(), at.z()));
  }

  @Test
  void namesTheFollowersBlockThatClearingATreeWouldLeaveOnNothing() {
    BridgeSite site = pierInATrunk();
    var lamp = new Position(20, 65, 0);
    fence(site, lamp, LAMPS);
    site.stranded = (_, _) -> List.of(lamp);

    Stopped stopped = site.stopped();

    assertTrue(
        stopped.summary().contains("the minecraft:oak_fence at [20, 65, 0]"), stopped.summary());
  }

  @Test
  void namesTheFollowersBlockThatAMoveWouldLeaveOnNothing() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40));
    var lamp = new Position(20, 65, 10);
    fence(site, lamp, LAMPS);
    // Where the deck goes, so that the solve stops there and is made again without the lamps.
    fence(site, new Position(20, 64, 10), LAMPS);
    moveTo(site, 10);
    site.stranded = (_, _) -> List.of(lamp);

    Solution solution = site.solved();

    assertTrue(
        solution.summary().contains("the minecraft:oak_fence at [20, 65, 10]"), solution.summary());
  }

  @Test
  void keepsOutOfACellThatNoElementThatFollowsItBuiltIn() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    var at = new Position(20, 64, 0);
    fence(site, at, new Builder(new Name("grade"), false));
    BridgeSite placed = BridgeSite.straight("std_piers", 40);
    placed.put(at, new BlockState("minecraft:oak_fence", Map.of()));

    assertTrue(site.stopped().summary().contains("cells_allowed"), site.stopped().summary());
    assertTrue(placed.stopped().summary().contains("cells_allowed"), placed.stopped().summary());
  }

  @Test
  void solvesOverAFollowersBlockWhereItBuiltBefore() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40));
    var at = new Position(20, 64, 0);
    fence(site, at, LAMPS);

    assertTrue(site.solve() instanceof Solution);
    site.builders.clear();
    assertTrue(site.solve() instanceof Stopped);
  }

  @Test
  void expectsTheFollowersBlockWhereItGivesTheGroundBack() {
    // A bore with a fixture in it, which is rock again once the tunnel has moved away.
    BridgeSite site = TunnelCoverTest.tunnel("std_bored", 84);
    site.build(TunnelCoverTest.accept(site, bored(site)));
    Position at =
        site.changes().entrySet().stream()
            .filter(cell -> cell.getValue().equals("minecraft:air"))
            .map(Map.Entry::getKey)
            .min(FixtureChanges.ORDER)
            .orElseThrow();
    fence(site, at, LAMPS);
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));

    Solved moved = TunnelCoverTest.accept(site, bored(site));

    assertEquals(
        List.of("minecraft:oak_fence to minecraft:stone"),
        moved.cells().stream()
            .filter(cell -> cell.at().equals(at))
            .map(cell -> cell.expected().block() + " to " + cell.part().content().block())
            .toList(),
        at + " " + site.asked);
  }

  /// The structure remembers the ground of a cell that it holds, so it writes that ground back
  /// although the Engine names the same block as the first one there.
  @Test
  void givesBackTheGroundInACellOfItsOwnThoughTheEngineNamesItsFirstBlock() {
    // A bore with a fixture in it, which is rock again once the tunnel has moved away.
    BridgeSite site = TunnelCoverTest.tunnel("std_bored", 84);
    site.build(TunnelCoverTest.accept(site, bored(site)));
    Position at =
        site.changes().entrySet().stream()
            .filter(cell -> cell.getValue().equals("minecraft:air"))
            .map(Map.Entry::getKey)
            .min(FixtureChanges.ORDER)
            .orElseThrow();
    fence(site, at, LAMPS);
    site.firstBlocks.put(at, new BlockState("minecraft:stone", Map.of()));
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));

    site.build(TunnelCoverTest.accept(site, bored(site)));

    assertEquals("minecraft:stone", site.block(at.x(), at.y(), at.z()));
  }

  /// A move that was not built still owes the ground of a bore that a follower's block stands in,
  /// so the solve after it gives that ground back as the first one did.
  @Test
  void owesTheGroundUnderAFollowersBlockThoughTheMoveWasNotBuilt() {
    BridgeSite site = TunnelCoverTest.tunnel("std_bored", 84);
    site.build(TunnelCoverTest.accept(site, bored(site)));
    Position at =
        site.changes().entrySet().stream()
            .filter(cell -> cell.getValue().equals("minecraft:air"))
            .map(Map.Entry::getKey)
            .min(FixtureChanges.ORDER)
            .orElseThrow();
    fence(site, at, LAMPS);
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));
    TunnelCoverTest.accept(site, bored(site));

    site.build(TunnelCoverTest.accept(site, bored(site)));

    assertEquals("minecraft:stone", site.block(at.x(), at.y(), at.z()));
  }

  private static Solution bored(BridgeSite site) {
    Outcome outcome = new StructureSolver(TunnelStructure::read).solve(site.problem(), null);
    assertTrue(outcome instanceof Solution, () -> ((Stopped) outcome).summary() + " " + site.asked);
    return (Solution) outcome;
  }

  @Test
  void asksWhoBuiltNothingWhereNothingStopsIt() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40));

    site.accept(site.solved());

    assertEquals(List.of(), site.asked);
  }

  @Test
  void asksNothingOfTheEngineBeforeAPlanIsBuilt() {
    BridgeSite site = pierInATrunk();
    site.accept(site.solved());

    site.accept(site.solved());

    assertEquals(List.of(), site.askedOwn);
  }

  @Test
  void takesItsLogsAlongAfterAMoveThatWasNeverBuilt() {
    BridgeSite site = built(pierInATrunk());
    moveTo(site, 10);
    site.accept(site.solved());
    moveTo(site, 20);

    site.build(site.accept(site.solved()));

    assertEquals(List.of(), logs(site));
  }

  @Test
  void leavesItsLogsInATrunkThatAnEarthworkMayPutBack() {
    BridgeSite site = built(pierInATrunk());
    site.namers.put("fits", List.of(new Name("land")));
    moveTo(site, 10);

    Solution moved = site.solved();
    site.build(site.accept(moved));

    assertTrue(
        logs(site).containsAll(LongStream.rangeClosed(41, 63).boxed().toList()),
        logs(site).toString());
    assertTrue(moved.summary().contains(" blocks of its own stay in the trunk"), moved.summary());
    // A log that stays is where it first was, so no claim owes it to anybody.
    assertEquals(
        List.of(),
        Formation.decode(moved.others().getFirst().data()).claims().stream()
            .filter(claim -> claim.x() == 16 && claim.z() == 0 && claim.fromY() <= 50)
            .filter(claim -> claim.toY() >= 50 && claim.holding() == Formation.Holding.OWED)
            .toList());
  }

  @Test
  void takesItsLogsAlongWhereItsPlanWasBuiltInPart() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.relaid = BridgeRecordTest::ofLogs;
    trunk(site, 16, 0, 41, 66);
    site.blocks.put(new Position(16, 67, 0), "minecraft:oak_leaves");
    site.build(site.accept(site.solved()));
    // The part past x 20 is not built, so some cells of the plan still show the air that was there.
    site.changes().keySet().stream().filter(at -> at.x() > 20).forEach(site::demolish);
    moveTo(site, 20);

    site.build(site.accept(site.solved()));

    assertEquals(List.of(), logs(site));
  }

  @Test
  void leavesTheLogsThatTheEngineCannotTellWhereItsPlanWasBuiltInPart() {
    BridgeSite site = built(pierInATrunk());
    site.changes().keySet().stream().filter(at -> at.x() > 20).forEach(site::demolish);
    site.receipts = false;
    moveTo(site, 20);

    site.build(site.accept(site.solved()));

    assertEquals("minecraft:oak_log", site.block(16, 64, 0), "the deck's cell is a trunk's");
  }

  @Test
  void solvesAgainOverALogOfItsOwnThatSomebodyTookOutOfATrunk() {
    BridgeSite site = built(pierInATrunk());
    var taken = new Position(16, 64, 0);
    site.put(taken, new BlockState("minecraft:air", Map.of()));

    site.build(site.accept(site.solved()));
    String again = site.block(16, 64, 0);
    moveTo(site, 20);
    site.build(site.accept(site.solved()));

    assertEquals("minecraft:oak_log", again);
    assertEquals(List.of(), logs(site));
  }

  @Test
  void keepsItsClaimOnATrunkWhoseLeafItsHostClaims() throws IOException {
    BridgeSite site = carrying();
    var claims = Formation.builder();
    // A trunk in a pier's column, with a leaf over it that the road claims as part of its deck.
    trunk(site, 16, 0, 48, 57);
    site.blocks.put(new Position(16, 58, 0), "minecraft:oak_leaves");
    claims.hold(16, 0, 58, 58, new BlockState("minecraft:oak_leaves", Map.of()));
    var bytes = new ByteArrayOutputStream();
    claims.writeTo(bytes);
    site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));
    Solved solved = site.accept(site.solved());
    site.build(solved);
    var felled = new Position(16, 52, 0);

    Solution again = site.solved();

    assertEquals("minecraft:oak_log", claimed(again, felled));
  }

  @Test
  void claimsAirOverATreeInTheCellsThatItEmptiesOnceItIsLowered() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    trunk(site, 12, 0, 41, 68);
    site.blocks.put(new Position(12, 69, 0), "minecraft:oak_leaves");
    site.bridge.put("path", List.of(new Position(0, 66, 0), new Position(40, 66, 0)));
    built(site);
    moveTo(site, 0);

    Solution lowered = site.solved();

    assertEquals("minecraft:air", claimed(lowered, new Position(12, 66, 0)));
  }

  @Test
  void claimsAirWhereItsDeckTookTheLeavesAndVinesOfAFelledTree() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    trunk(site, 12, 0, 41, 63);
    var leaf = new Position(13, 64, 0);
    var vine = new Position(14, 64, 0);
    site.blocks.put(new Position(12, 64, 0), "minecraft:oak_leaves");
    site.blocks.put(leaf, "minecraft:oak_leaves");
    site.blocks.put(vine, "minecraft:vine");
    built(site);

    Solution again = site.solved();

    assertEquals("minecraft:air", claimed(again, leaf));
    assertEquals("minecraft:air", claimed(again, vine));
  }

  @Test
  void claimsAirOverAFelledTreeInTheBuiltPartOfItsPlan() {
    BridgeSite site = built(pierInATrunk());
    site.changes().keySet().stream().filter(at -> at.x() > 20).forEach(site::demolish);
    var deck = new Position(16, 64, 0);

    Solution again = site.solved();

    assertEquals("minecraft:air", claimed(again, deck));
  }

  /// A kit every block of which is a log.
  private static Lowering ofLogs(Lowering lowering) {
    return of(lowering, new BlockState("minecraft:oak_log", Map.of()));
  }

  /// A kit every block of which is the given one.
  private static Lowering of(Lowering lowering, BlockState block) {
    var lowered = (Lowered) lowering;
    var cells = new LinkedHashMap<Position, LoweredCell>();
    lowered.cells().forEach((at, cell) -> cells.put(at, new LoweredCell(block, cell.part())));
    return new Lowered(cells, lowered.slots());
  }

  @Test
  void leavesTheLogsOfItsOwnKitStanding() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.relaid = BridgeRecordTest::ofLogs;
    built(site);

    Solved again = site.accept(site.solved());

    assertEquals(List.of(), expecting(again));
  }

  @Test
  void takesNoLogOfItsOwnKitForPartOfATreeOnItsDeck() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.relaid = BridgeRecordTest::ofLogs;
    built(site);
    trunk(site, 20, 0, 65, 66);
    site.blocks.put(new Position(20, 67, 0), "minecraft:oak_leaves");

    Solution again = site.solved();

    assertTrue(again.summary().contains(" Fells 1 tree, at [20, 65, 0]."), again.summary());
  }

  @Test
  void refusesToCarryARoadOverItsOwnBlocks() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40).valley(40));
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.road.put("width", 3L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");

    Stopped stopped = site.stopped();

    assertTrue(
        stopped.summary().startsWith("The bridge arch cannot carry road over its own blocks at ["),
        stopped.summary());
    assertTrue(
        stopped
            .summary()
            .endsWith("Roll back or move the bridge first, then let it carry the road."),
        stopped.summary());
    assertEquals("carries", stopped.stops().getFirst().subject().orElseThrow().member().text());
  }

  /// A bridge that is built, with a block on its deck, and then moved away. What the Engine says is
  /// left on nothing is that block, once the cell under it is emptied.
  private static BridgeSite movedFromUnder(String block, Position on) {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40));
    site.blocks.put(on, block);
    var under = new Position(on.x(), on.y() - 1, on.z());
    site.stranded =
        (gone, _) -> gone.contains(under) && !gone.contains(on) ? List.of(on) : List.of();
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));
    return site;
  }

  @Test
  void clearsTheSnowThatACellItGivesBackWouldLeaveOnNothing() {
    var snow = new Position(20, 65, 0);
    BridgeSite site = movedFromUnder("minecraft:snow", snow);

    Solution solution = site.solved();

    assertFalse(solution.summary().contains("what holds"), solution.summary());
    Solved moved = site.accept(solution);
    assertTrue(
        expecting(moved).stream().anyMatch(cell -> cell.at().equals(snow) && cell.part() == null));
  }

  /// A bridge that is built, with blocks over its deck, moved away from them, where the Engine
  /// reports nothing as left on nothing.
  private static BridgeSite movedUnheard(String block, Position on) {
    BridgeSite site = movedFromUnder(block, on);
    site.stranded = (_, _) -> List.of();
    return site;
  }

  private static List<SolvedCell> at(Solved solved, Position cell) {
    return solved.cells().stream().filter(it -> it.at().equals(cell)).toList();
  }

  @Test
  void takesTheSnowOffADeckThatMovesThoughTheEngineReportsNoneOfIt() {
    var snow = new Position(20, 65, 0);
    BridgeSite site = movedUnheard("minecraft:snow", snow);

    Solved moved = site.accept(site.solved());

    assertTrue(at(moved, snow).stream().allMatch(cell -> cell.part() == null));
    assertEquals(1, at(moved, snow).size());
  }

  @Test
  void keepsTheSnowOnABridgeThatStaysWhereItIs() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40));
    // On a footing, out of the room that the bridge clears over its deck.
    Position footing =
        site.changes().keySet().stream()
            .filter(cell -> cell.y() <= 41)
            .filter(
                cell -> !site.changes().containsKey(new Position(cell.x(), cell.y() + 1, cell.z())))
            .min(FixtureChanges.ORDER)
            .orElseThrow();
    var snow = new Position(footing.x(), footing.y() + 1, footing.z());
    site.blocks.put(snow, "minecraft:snow");

    Solved again = site.accept(site.solved());

    assertEquals(List.of(), at(again, snow));
  }

  @Test
  void tellsTheEngineThatThePlantsAreGone() {
    var snow = new Position(20, 65, 0);
    BridgeSite site = movedUnheard("minecraft:snow", snow);
    var asked = new ArrayList<List<Position>>();
    site.stranded =
        (gone, _) -> {
          asked.add(gone);
          return List.of();
        };

    site.solved();

    assertTrue(asked.stream().anyMatch(gone -> gone.contains(snow)));
  }

  @Test
  void leavesWaterWhereAPlantThatStoodInItGoesWithItsBlock() {
    var grass = new Position(20, 65, 0);
    BridgeSite site = movedUnheard("minecraft:seagrass", grass);

    Solved moved = site.accept(site.solved());

    assertEquals(
        List.of("minecraft:water"),
        at(moved, grass).stream().map(cell -> cell.part().content().block()).toList());
  }

  @Test
  void takesSnowInAKeepBoxOffTheDeckThatMovesButNoneInAProtection() {
    var kept = new Position(20, 65, 0);
    var protect = new Position(24, 65, 0);
    BridgeSite site = movedUnheard("minecraft:snow", kept);
    site.blocks.put(protect, "minecraft:snow");
    site.bridge.put("keep", List.of(new Box(kept, kept)));
    site.protections.add(new Box(protect, protect));

    Solved moved = site.accept(site.solved());

    assertEquals(1, at(moved, kept).size());
    assertEquals(List.of(), at(moved, protect));
  }

  @Test
  void takesWhatGrewByItselfOnTheDeckThatMoves() {
    var rose = new Position(20, 65, 0);
    BridgeSite site = movedUnheard("minecraft:wither_rose", rose);

    Solved moved = site.accept(site.solved());

    assertEquals(1, at(moved, rose).size());
  }

  @Test
  void countsNoBlockInACellOfACarriedDeckThatWasNotCaptured() {
    var outside = new Position(BridgeSite.BOUNDS.max().x() + 1, 64, 0);

    assertFalse(StructureChanges.empty(carrying().problem().world(), outside));
  }

  @Test
  void takesThePlantsOnGroundThatRestsOnNothing() {
    var dirt = new Position(20, 65, 0);
    var snow = new Position(20, 66, 0);
    BridgeSite site = movedFromUnder("minecraft:dirt", dirt);
    site.blocks.put(snow, "minecraft:snow");
    var under = new Position(20, 64, 0);
    // The snow touches something that stands, so the Engine does not report it.
    site.stranded =
        (gone, _) -> gone.contains(under) && !gone.contains(dirt) ? List.of(dirt) : List.of();

    Solved moved = site.accept(site.solved());

    assertEquals(1, at(moved, snow).size());
  }

  @Test
  void leavesABuiltBlockThatItWouldLeaveOnNothingToThePlan() {
    var torch = new Position(20, 65, 0);
    BridgeSite site = movedFromUnder("minecraft:torch", torch);

    Solution moved = site.solved();

    assertTrue(
        moved
            .summary()
            .endsWith(
                " 1 block that is not its own would lose what holds it here, the minecraft:torch at"
                    + " [20, 65, 0]. The plan judges it."),
        moved.summary());
    assertTrue(site.accept(moved).cells().stream().noneMatch(cell -> cell.at().equals(torch)));
  }

  @Test
  void countsTheBuiltBlocksItWouldLeaveOnNothingAndNamesTheFirstAlongX() {
    var high = new Position(10, 70, 1);
    var low = new Position(30, 65, -1);
    BridgeSite site = movedFromUnder("minecraft:torch", low);
    site.blocks.put(high, "minecraft:oak_fence");
    // In the Engine's order, by y and then z and x.
    site.stranded = (gone, _) -> gone.isEmpty() ? List.of() : List.of(low, high);

    String summary = site.solved().summary();

    assertTrue(
        summary.endsWith(
            " 2 blocks that are not its own would lose what holds them here, the first the"
                + " minecraft:oak_fence at [10, 70, 1]. The plan judges them."),
        summary);
  }

  @Test
  void keepsTheNaturalBlocksThatHangTogetherWithABuiltBlock() {
    var fence = new Position(20, 65, 0);
    var snow = new Position(20, 66, 0);
    BridgeSite site = movedFromUnder("minecraft:oak_fence", fence);
    site.blocks.put(snow, "minecraft:snow");
    var under = new Position(20, 64, 0);
    site.stranded = (gone, _) -> gone.contains(under) ? List.of(fence, snow) : List.of();

    Solution moved = site.solved();

    assertTrue(
        moved
            .summary()
            .endsWith(
                " 2 blocks that are not its own would lose what holds them here, the first the"
                    + " minecraft:oak_fence at [20, 65, 0]. The plan judges them."),
        moved.summary());
    List<SolvedCell> cells = expecting(site.accept(moved));
    assertTrue(cells.stream().noneMatch(cell -> cell.at().equals(fence) || cell.at().equals(snow)));
  }

  @Test
  void takesSnowOffADeckThatGoesThoughABuiltBlockStandsBesideIt() {
    var torch = new Position(20, 65, 0);
    var snow = new Position(21, 65, 0);
    BridgeSite site = movedFromUnder("minecraft:torch", torch);
    site.blocks.put(snow, "minecraft:snow");
    var under = new Position(20, 64, 0);
    site.stranded = (gone, _) -> gone.contains(under) ? List.of(torch, snow) : List.of();

    Solution moved = site.solved();

    assertTrue(moved.summary().contains(" 1 block that is not its own "), moved.summary());
    List<SolvedCell> cells = expecting(site.accept(moved));
    assertTrue(cells.stream().anyMatch(cell -> cell.at().equals(snow)));
    assertTrue(cells.stream().noneMatch(cell -> cell.at().equals(torch)));
  }

  @Test
  void namesTheFirstBlockThatStaysWhereSnowOfAnEarlierPieceGoes() {
    var snow = new Position(20, 65, 0);
    var beside = new Position(21, 65, 0);
    var apart = new Position(20, 65, 2);
    BridgeSite site = movedFromUnder("minecraft:snow", snow);
    site.blocks.put(beside, "minecraft:torch");
    site.blocks.put(apart, "minecraft:torch");
    var under = new Position(20, 64, 0);
    site.stranded = (gone, _) -> gone.contains(under) ? List.of(snow, beside, apart) : List.of();

    String summary = site.solved().summary();

    assertTrue(summary.contains(" the first the minecraft:torch at [20, 65, 2]."), summary);
  }

  @Test
  void takesNoBlockBeforeItKnowsWhatElseHangsTogetherWithIt() {
    var dirt = new Position(20, 65, 0);
    var fence = new Position(20, 66, 0);
    BridgeSite site = movedFromUnder("minecraft:dirt", dirt);
    site.blocks.put(fence, "minecraft:oak_fence");
    var under = new Position(20, 64, 0);
    // The fence is found only once the dirt under it has been.
    site.stranded =
        (gone, _) ->
            gone.contains(dirt) ? List.of(fence) : gone.contains(under) ? List.of(dirt) : List.of();

    Solved moved = site.accept(site.solved());

    assertTrue(expecting(moved).stream().noneMatch(cell -> cell.at().equals(dirt)));
  }

  @Test
  void goesOnAskingAfterItFindsABuiltBlock() {
    var torch = new Position(10, 70, 0);
    var snow = new Position(20, 65, 0);
    var moss = new Position(30, 70, 0);
    BridgeSite site = movedFromUnder("minecraft:snow", snow);
    site.blocks.put(torch, "minecraft:torch");
    site.blocks.put(moss, "minecraft:moss_carpet");
    var under = new Position(20, 64, 0);
    site.stranded =
        (gone, _) ->
            gone.contains(snow)
                ? List.of(torch, moss)
                : gone.contains(under) ? List.of(torch, snow) : List.of();

    Solved moved = site.accept(site.solved());

    assertTrue(expecting(moved).stream().anyMatch(cell -> cell.at().equals(moss)));
  }

  @Test
  void joinsBlocksByTheirFacesAlone() {
    var torch = new Position(20, 65, 0);
    var across = new Position(21, 66, 0);
    BridgeSite site = movedFromUnder("minecraft:torch", torch);
    site.blocks.put(across, "minecraft:snow");
    var under = new Position(20, 64, 0);
    site.stranded = (gone, _) -> gone.contains(under) ? List.of(torch, across) : List.of();

    Solution moved = site.solved();

    assertTrue(moved.summary().contains(" 1 block that is not its own "), moved.summary());
    assertTrue(expecting(site.accept(moved)).stream().anyMatch(cell -> cell.at().equals(across)));
  }

  /// A bridge on piers that was built dry, with water that has since risen round them, and a span
  /// that moves the piers.
  private static BridgeSite movedInRisenWater() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x <= 4 || x >= 36 ? 63 : 35;
    site.bridge.put("in_water", 1);
    built(site);
    for (long x = 5; x <= 35; x++) {
      for (long y = 36; y <= 40; y++) {
        for (long z = -6; z <= 6; z++) {
          var at = new Position(x, y, z);
          if (!site.changes().containsKey(at)) {
            site.blocks.put(at, "minecraft:water");
          }
        }
      }
    }
    site.bridge.put("span", 13L);
    return site;
  }

  @Test
  void asksWithTheWaterThatTakesTheCellsItEmpties() {
    BridgeSite site = movedInRisenWater();
    var asked = new ArrayList<Map<Position, BlockState>>();
    site.stranded =
        (_, put) -> {
          asked.add(put);
          return List.of();
        };

    Solved moved = site.accept(site.solved());

    List<Position> flooded =
        expecting(moved).stream()
            .filter(cell -> cell.part() != null)
            .filter(cell -> cell.part().content().block().equals("minecraft:water"))
            .filter(cell -> !cell.expected().block().equals("minecraft:water"))
            .map(SolvedCell::at)
            .toList();
    assertFalse(flooded.isEmpty());
    Map<Position, BlockState> last = asked.getLast();
    assertTrue(
        flooded.stream()
            .allMatch(at -> last.containsKey(at) && last.get(at).block().equals("minecraft:water")),
        flooded.toString());
  }

  @Test
  void theWaterThatTakesANaturalBlocksCellHoldsWhatRestedOnIt() {
    var dirt = new Position(20, 38, 5);
    var torch = new Position(20, 90, 0);
    BridgeSite site = movedInRisenWater();
    site.blocks.put(dirt, "minecraft:dirt");
    site.blocks.put(torch, "minecraft:torch");
    site.stranded =
        (gone, put) ->
            !gone.contains(dirt)
                ? List.of(dirt)
                : put.containsKey(dirt) ? List.of() : List.of(torch);

    String summary = site.solved().summary();

    assertFalse(summary.contains("what holds"), summary);
  }

  @Test
  void neverCountsABlockThatItSetsItself() {
    BridgeSite bare = BridgeSite.straight("std_piers", 40);
    Position own = set(bare.accept(bare.solved())).iterator().next();
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    var under = new Position(20, 40, 20);
    site.blocks.put(under, "minecraft:short_grass");
    site.stranded = (_, _) -> List.of(own);
    // A first build empties nothing but where the old line stood.
    built(site);
    site.bridge.put("span", 13L);

    String summary = site.solved().summary();

    assertFalse(summary.contains("what holds"), summary);
  }

  @Test
  void neverCountsABlockOfTheDeckItCarries() {
    var deck = new Position(11, 64, 0);
    BridgeSite site = carrying();
    built(site);
    site.bridge.put("span", 13L);
    site.stranded = (_, _) -> List.of(deck);

    String summary = site.solved().summary();

    assertFalse(summary.contains("what holds"), summary);
  }

  /// A bridge built in water, with a span that moves its piers, so that the next plan gives back
  /// what the old ones took.
  private static BridgeSite movedPiersInWater() {
    BridgeSite site = built(overWater("std_piers"));
    site.bridge.put("span", 13L);
    return site;
  }

  @Test
  void seesToWhatRestedOnGroundThatStaysAway() {
    var torch = new Position(20, 90, 0);
    BridgeSite bare = BridgeSite.straight("std_piers", 40);
    // A plant in a cell that the bridge takes, which the move gives back.
    Position back =
        set(bare.accept(bare.solved())).stream()
            .filter(at -> at.x() == 20 && at.y() == 64 && at.z() == 0)
            .findFirst()
            .orElseThrow();
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.plants.put(back, new BlockState("minecraft:short_grass", Map.of()));
    built(site);
    site.blocks.put(torch, "minecraft:torch");
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));
    // The plant cannot stand where it comes back, and the torch stood on it.
    site.stranded =
        (gone, put) ->
            !gone.contains(back)
                ? List.of(back)
                : put.containsKey(back) ? List.of() : List.of(torch);

    String summary = site.solved().summary();

    assertTrue(summary.contains(" 1 block that is not its own "), summary);
  }

  @Test
  void keepsWhatTheGroundThatItGivesBackWillHold() {
    var torch = new Position(20, 90, 0);
    // A first site finds a cell that the move gives a block back in.
    BridgeSite first = movedPiersInWater();
    Position back =
        expecting(first.accept(first.solved())).stream()
            .filter(cell -> cell.part() != null)
            .findFirst()
            .orElseThrow()
            .at();
    BridgeSite site = movedPiersInWater();
    site.blocks.put(torch, "minecraft:torch");
    site.stranded = (_, put) -> put.containsKey(back) ? List.of() : List.of(torch);

    String summary = site.solved().summary();

    assertFalse(summary.contains("what holds"), summary);
  }

  @Test
  void keepsWhatADeckThatStaysWillHold() {
    var torch = new Position(20, 65, 0);
    var under = new Position(20, 64, 0);
    BridgeSite site = built(BridgeSite.straight("std_piers", 40));
    site.blocks.put(torch, "minecraft:torch");
    // Held only by a plan that puts a block under it, as the Engine sees supports that change.
    site.stranded = (_, put) -> put.containsKey(under) ? List.of() : List.of(torch);
    site.bridge.put("type", "std_bents");

    Solved changed = site.accept(site.solved());

    assertTrue(expecting(changed).stream().noneMatch(cell -> cell.at().equals(torch)));
  }

  @Test
  void clearsWhatRestsOnWhatItClears() {
    var snow = new Position(20, 65, 0);
    var far = new Position(20, 90, 0);
    BridgeSite site = movedFromUnder("minecraft:snow", snow);
    // Far over the box that the bridge declares, and reported once the snow is taken.
    site.blocks.put(far, "minecraft:moss_carpet");
    var under = new Position(20, 64, 0);
    site.stranded =
        (gone, _) ->
            gone.contains(snow) ? List.of(far) : gone.contains(under) ? List.of(snow) : List.of();

    Solved moved = site.accept(site.solved());

    assertEquals(
        Set.of(snow, far),
        expecting(moved).stream()
            .filter(cell -> cell.at().x() == 20 && cell.at().y() > 64 && cell.at().z() == 0)
            .map(SolvedCell::at)
            .collect(Collectors.toSet()));
  }

  @Test
  void leavesTheCellsOfItsPartsToTheCheck() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40));
    var laid = new Position(20, 64, 20);
    site.stranded = (gone, _) -> gone.isEmpty() ? List.of() : List.of(laid);
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));

    Solved moved = site.accept(site.solved());

    assertTrue(expecting(moved).stream().noneMatch(cell -> cell.at().equals(laid)));
  }

  @Test
  void keepsAwayAndOwesTheGroundThatCouldNotStandOnceGivenBack() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    var snow = new Position(20, 64, 0);
    site.blocks.put(snow, "minecraft:snow");
    built(site);
    site.stranded = (_, put) -> put.containsKey(snow) ? List.of(snow) : List.of();
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));

    Solved moved = site.accept(site.solved());

    assertTrue(
        expecting(moved).stream().anyMatch(cell -> cell.at().equals(snow) && cell.part() == null));
    assertTrue(
        claims(site).stream()
            .anyMatch(claim ->
                claim.x() == snow.x()
                    && claim.z() == snow.z()
                    && claim.holding() == Formation.Holding.OWED));
  }

  @Test
  void keepsWhatGroundGivenBackWillHold() {
    var under = new Position(20, 64, 0);
    var torch = new Position(20, 65, 0);
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.blocks.put(under, "minecraft:stone");
    built(site);
    site.blocks.put(torch, "minecraft:torch");
    site.stranded = (_, put) -> put.containsKey(under) ? List.of() : List.of(torch);
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));

    Solved moved = site.accept(site.solved());

    assertTrue(expecting(moved).stream().noneMatch(cell -> cell.at().equals(torch)));
  }

  @Test
  void leavesGroundOfItsKitsKindWhereItMovesAway() {
    var ground = new Position(20, 64, 0);
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    var stone = new BlockState("minecraft:stone", Map.of());
    site.relaid = lowering -> of(lowering, stone);
    site.blocks.put(ground, "minecraft:stone");
    built(site);
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));

    Solved moved = site.accept(site.solved());

    assertTrue(expecting(moved).stream().noneMatch(cell -> cell.at().equals(ground)));
  }

  @Test
  void leavesTheLogsThatAnEarthworkPutBackWhereTheyWereOwed() {
    BridgeSite site = movedOffTwoTrunks();
    site.build(site.accept(site.solved()));
    for (long y = 41; y <= 66; y++) {
      site.blocks.put(new Position(12, y, 0), "minecraft:oak_log");
      site.demolish(new Position(12, y, 0));
    }

    Solved again = site.accept(site.solved());

    assertEquals(List.of(), expecting(again).stream().filter(cell -> cell.at().z() == 0).toList());
  }

  @Test
  void takesNoTreeForItsOwnWhereALaterSolveWasNeverBuilt() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40).valley(40));
    // Beside the deck that is built, under the one that is only solved.
    trunk(site, 20, 4, 41, 66);
    site.blocks.put(new Position(20, 67, 4), "minecraft:oak_leaves");
    site.bridge.put("path", List.of(new Position(0, 64, 3), new Position(40, 64, 3)));
    site.accept(site.solved());
    site.bridge.put("path", List.of(new Position(0, 64, 4), new Position(40, 64, 4)));

    Solution again = site.solved();

    assertTrue(again.summary().contains(" Fells 1 tree, at [20, 41, 4]."), again.summary());
  }

  @Test
  void takesNothingFromACarriedDeck() {
    BridgeSite site = built(carrying());
    var deck = new Position(20, 64, 0);
    site.stranded = (gone, _) -> List.of(deck);
    site.bridge.put("type", "std_bents");

    Solved changed = site.accept(site.solved());

    assertTrue(expecting(changed).stream().noneMatch(cell -> cell.at().equals(deck)));
  }

  @Test
  void countsLogsThatNoGrownLeafTouchesAsBuiltWhereItWouldLeaveThemOnNothing() {
    var log = new Position(20, 65, 0);
    BridgeSite site = movedFromUnder("minecraft:oak_log", log);

    Solution moved = site.solved();

    assertTrue(
        moved.summary().contains("the minecraft:oak_log at [20, 65, 0]. The plan judges it."),
        moved.summary());
    assertTrue(site.accept(moved).cells().stream().noneMatch(cell -> cell.at().equals(log)));
  }

  @Test
  void clearsATreeThatGrewOnItsDeckWhenItMovesAway() {
    var log = new Position(20, 65, 0);
    BridgeSite site = movedFromUnder("minecraft:oak_log", log);
    site.blocks.put(new Position(20, 66, 0), "minecraft:oak_leaves");

    Solved moved = site.accept(site.solved());

    assertTrue(
        expecting(moved).stream().anyMatch(cell -> cell.at().equals(log) && cell.part() == null));
  }

  /// A bridge all of logs that fells an oak where it builds, built and solved over itself.
  private static BridgeSite ofLogsOverAnOak() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.relaid = BridgeRecordTest::ofLogs;
    for (long x = 12; x <= 28; x += 4) {
      trunk(site, x, 0, 41, 66);
      site.blocks.put(new Position(x, 67, 0), "minecraft:oak_leaves");
    }
    built(site);
    return site;
  }

  @Test
  void knowsTheLogsOfItsKitWhereItFelledLogsOfTheirKind() {
    BridgeSite site = ofLogsOverAnOak();

    Solved again = site.accept(site.solved());

    assertEquals(List.of(), expecting(again));
  }

  @Test
  void takesTheLogsOfItsKitFromTheTrunksThatItFelledOnceItMovesAway() {
    BridgeSite site = ofLogsOverAnOak();
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));

    Solution moved = site.solved();
    // The deck's log in a trunk is owed, so an earthwork that felled the oak puts it back.
    assertTrue(
        Formation.decode(moved.others().getFirst().data()).claims().stream()
            .anyMatch(claim ->
                claim.x() == 12
                    && claim.z() == 0
                    && claim.fromY() <= 64
                    && 64 <= claim.toY()
                    && claim.holding() == Formation.Holding.OWED));

    site.build(site.accept(moved));

    for (long x = 12; x <= 28; x += 4) {
      for (long y = 41; y <= 66; y++) {
        assertEquals("minecraft:air", site.block(x, y, 0), "log at " + x + ", " + y);
      }
    }
  }

  @Test
  void takesItsOwnLogFromAFelledTrunkThoughTheTrunkLayAnotherWay() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.relaid = BridgeRecordTest::ofLogs;
    trunk(site, 14, 0, 41, 66);
    // The trunk's log stands, and the kit's has no axis, so the history would give the trunk's
    // back.
    site.plants.put(
        new Position(14, 64, 0), new BlockState("minecraft:oak_log", Map.of("axis", "y")));
    site.blocks.put(new Position(14, 67, 0), "minecraft:oak_leaves");
    built(site);
    assertEquals("minecraft:oak_log", site.block(14, 64, 0));
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));

    site.build(site.accept(site.solved()));

    assertEquals("minecraft:air", site.block(14, 64, 0));
  }

  /// A trunk of logs in one column, from `bottom` to `top`.
  private static void trunk(BridgeSite site, long x, long z, long bottom, long top) {
    for (long y = bottom; y <= top; y++) {
      site.blocks.put(new Position(x, y, z), "minecraft:oak_log");
    }
  }

  @Test
  void stopsAtLogsThatNoGrownLeafTouches() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    // A hut's wall over the deck, with a leaf that somebody placed against it.
    for (long x = 12; x <= 14; x++) {
      trunk(site, x, 0, 65, 67);
    }
    site.plants.put(
        new Position(12, 68, 0),
        new BlockState("minecraft:oak_leaves", Map.of("persistent", "true")));

    Stopped stopped = site.stopped();

    assertEquals(
        "The bridge arch would take the minecraft:oak_log at [12, 65, 0], which no grown leaf"
            + " touches, so it counts as built. Take those logs away or move the line.",
        stopped.summary());
  }

  @Test
  void namesTheTreesThatItFells() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    for (long x = 12; x <= 28; x += 16) {
      trunk(site, x, 0, 41, 66);
      site.blocks.put(new Position(x, 67, 0), "minecraft:oak_leaves");
    }

    Solution solution = site.solved();

    assertTrue(
        solution.summary().contains(" Fells 2 trees, at [12, 41, 0], [28, 41, 0]."),
        solution.summary());
  }

  @Test
  void namesEightTreesAndCountsTheRest() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    for (long x = 11; x <= 29; x += 2) {
      trunk(site, x, 0, 41, 66);
      site.blocks.put(new Position(x, 67, 0), "minecraft:oak_leaves");
    }

    Solution solution = site.solved();

    assertTrue(solution.summary().contains(" Fells 10 trees, at [11, 41, 0]"), solution.summary());
    assertTrue(solution.summary().contains("[25, 41, 0] and 2 more."), solution.summary());
  }

  @Test
  void takesABranchThatStepsAsPartOfTheTree() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    // The leaves grew on the upper part, which meets the lower one by an edge only.
    trunk(site, 12, 0, 41, 64);
    trunk(site, 13, 0, 65, 66);
    site.blocks.put(new Position(13, 67, 0), "minecraft:oak_leaves");

    assertTrue(site.solved().summary().contains(" Fells 1 tree, at [12, 41, 0]."));
  }

  @Test
  void fellsATreeWhoseEveryLeafItTakes() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    // Its only leaf reaches into the deck, so a cut would leave the trunk bare.
    trunk(site, 12, 2, 41, 64);
    site.blocks.put(new Position(12, 64, 1), "minecraft:oak_leaves");

    Solved solved = site.accept(site.solved());

    assertTrue(
        expecting(solved).stream().anyMatch(cell -> cell.at().equals(new Position(12, 50, 2))));
  }

  @Test
  void fellsATreeThatReachesPastTheBoxItDeclares() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    for (long y = 41; y <= 90; y++) {
      site.blocks.put(new Position(12, y, 0), "minecraft:oak_log");
    }
    site.blocks.put(new Position(13, 45, 0), "minecraft:oak_leaves");
    assertTrue(site.design().declared().max().y() < 90);

    Solved solved = site.accept(site.solved());

    assertTrue(expecting(solved).stream().anyMatch(cell -> cell.at().y() == 90));
  }

  @Test
  void stopsWhereFellingATreeWouldTakeALogFromAKeepBox() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    for (long y = 41; y <= 90; y++) {
      site.blocks.put(new Position(12, y, 0), "minecraft:oak_log");
    }
    site.blocks.put(new Position(13, 45, 0), "minecraft:oak_leaves");
    var kept = new Position(12, 90, 0);
    site.bridge.put("keep", List.of(new Box(kept, kept)));

    Stopped stopped = site.stopped();

    assertTrue(stopped.summary().contains("cells_allowed"), stopped.summary());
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

  /// A cell that a bridge over water sets at the bed, with open water over it.
  private static Position footOverWater() {
    BridgeSite bare = overWater("std_piers");
    Set<Position> set = set(bare.accept(bare.solved()));
    return set.stream()
        .filter(at -> at.y() == 36 && !set.contains(new Position(at.x(), 37, at.z())))
        .min(java.util.Comparator.comparingLong(Position::x).thenComparingLong(Position::z))
        .orElseThrow();
  }

  @Test
  void leavesWaterInTheHalfOfATallSeagrassThatItDoesNotCover() {
    Position low = footOverWater();
    var high = new Position(low.x(), low.y() + 1, low.z());
    BridgeSite site = overWater("std_piers");
    site.plants.put(low, new BlockState("minecraft:tall_seagrass", Map.of("half", "lower")));
    site.plants.put(high, new BlockState("minecraft:tall_seagrass", Map.of("half", "upper")));
    // No water beside it, as where it stands in a hole: it is water itself.
    for (long step : new long[] {-1, 1}) {
      site.blocks.put(new Position(high.x() + step, high.y(), high.z()), "minecraft:stone");
      site.blocks.put(new Position(high.x(), high.y(), high.z() + step), "minecraft:stone");
    }

    Solved solved = site.accept(site.solved());

    assertEquals(
        List.of("minecraft:water"),
        solved.cells().stream()
            .filter(cell -> cell.at().equals(high))
            .map(cell -> cell.part().content().block())
            .toList());

    site.build(solved);
    site.bridge.put("path", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));
    site.build(site.accept(site.solved()));

    assertEquals("minecraft:tall_seagrass", site.block(low.x(), low.y(), low.z()));
    assertEquals("minecraft:tall_seagrass", site.block(high.x(), high.y(), high.z()));
  }

  @Test
  void stopsWhereTheOtherHalfOfATallSeagrassIsKept() {
    Position low = footOverWater();
    var high = new Position(low.x(), low.y() + 1, low.z());
    BridgeSite site = overWater("std_piers");
    site.plants.put(low, new BlockState("minecraft:tall_seagrass", Map.of("half", "lower")));
    site.plants.put(high, new BlockState("minecraft:tall_seagrass", Map.of("half", "upper")));
    site.bridge.put("keep", List.of(new Box(high, high)));

    Stopped stopped = site.stopped();

    assertTrue(stopped.summary().contains("cells_allowed"), stopped.summary());
  }

  @Test
  void buildsOverAPlantThatStandsInWater() {
    BridgeSite site = overWater("std_piers");
    site.plants.put(
        footOverWater(), new BlockState("minecraft:big_dripleaf", Map.of("waterlogged", "true")));

    site.solved();
  }

  @Test
  void stopsAtASolvedFileThatTheStoreWasNotSavedWith() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40));
    ByteBuffer first = site.files.get("solved");
    site.bridge.put("path", List.of(new Position(0, 64, 2), new Position(40, 64, 2)));
    site.build(site.accept(site.solved()));

    site.files.put("solved", first);

    site.stopped();
  }

  @Test
  void solvesAgainOverASolvedFileThatIsCutShortOrEmpty() {
    BridgeSite site = built(BridgeSite.straight("std_piers", 40));
    ByteBuffer whole = site.files.get("solved");

    for (int length : new int[] {0, whole.remaining() - 1}) {
      site.files.put("solved", whole.duplicate().limit(whole.position() + length).slice());
      site.solved();
    }
  }

  /// Two blocks of soil over rock, which a footing is dug through.
  private static BridgeSite onSoil() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    for (long x = -4; x <= 44; x++) {
      for (long z = -6; z <= 6; z++) {
        site.blocks.put(new Position(x, 39, z), "minecraft:dirt");
        site.blocks.put(new Position(x, 40, z), "minecraft:dirt");
      }
    }
    return site;
  }

  @Test
  void buildsInPlaceOfBedrock() {
    BridgeSite bare = built(onSoil());
    Position at =
        bare.changes().keySet().stream()
            .filter(cell -> cell.y() <= 40)
            .min(java.util.Comparator.comparingLong(Position::x).thenComparingLong(Position::z))
            .orElseThrow();
    BridgeSite site = onSoil();
    site.blocks.put(at, "minecraft:bedrock");

    site.build(site.accept(site.solved()));

    assertTrue(!site.block(at.x(), at.y(), at.z()).equals("minecraft:bedrock"));
  }

  @Test
  void leavesAPlantThatIsKeptOrProtectedOverItsDeck() {
    var kept = new Position(20, 65, 0);
    var protect = new Position(24, 65, 0);
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.blocks.put(kept, "minecraft:short_grass");
    site.blocks.put(protect, "minecraft:short_grass");
    // One block over the room that the bridge clears.
    var above = new Position(28, 73, 0);
    site.blocks.put(above, "minecraft:short_grass");
    site.bridge.put("keep", List.of(new Box(kept, kept)));
    site.protections.add(new Box(protect, protect));

    Solved solved = site.accept(site.solved());

    assertTrue(
        expecting(solved).stream()
            .noneMatch(cell -> Set.of(kept, protect, above).contains(cell.at())));
  }

  @Test
  void readsTheGroundBeforeItWithItsProperties() {
    var placed = new Position(12, 30, 0);
    BridgeSite site = built(BridgeSite.straight("std_piers", 40));
    site.plants.put(placed, new BlockState("minecraft:oak_leaves", Map.of("persistent", "true")));

    var before = StructureRecord.open(site.problem()).before();

    assertEquals("true", before.blockState(12, 30, 0).property("persistent", "false"));
    // Where the bridge built, what stood there is named without the bridge's own properties.
    Position slab =
        site.changes().keySet().stream()
            .filter(at -> !site.block(at.x(), at.y(), at.z()).equals("minecraft:air"))
            .findFirst()
            .orElseThrow();
    var was = before.blockState((int) slab.x(), (int) slab.y(), (int) slab.z());
    assertEquals(Map.of(), was.properties());
  }

  @Test
  void leavesAirWhereAFelledLogWouldComeBackIntoTheHeadroom() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x <= 0 || x >= 40 ? 55 : 40;
    for (long y = 41; y <= 66; y++) {
      site.blocks.put(new Position(12, y, 0), "minecraft:oak_log");
    }
    site.blocks.put(new Position(12, 67, 0), "minecraft:oak_leaves");
    built(site);
    var deck = new Position(12, 64, 0);
    assertTrue(site.changes().containsKey(deck), "the deck takes the trunk's cell");

    site.bridge.put("path", List.of(new Position(0, 60, 0), new Position(40, 60, 0)));
    site.build(site.accept(site.solved()));

    assertEquals("minecraft:air", site.block(12, 64, 0));
  }
}
