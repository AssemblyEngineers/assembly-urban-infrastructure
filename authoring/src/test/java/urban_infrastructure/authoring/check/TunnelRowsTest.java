package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.authoring.KeepOut;

/// The rows of a tunnel over a bore written by hand, which a test changes in one place. It runs
/// from x 0 to 10, 3 wide from z -1 to 1 and 3 high from y 10, in a lining one block thick, through
/// stone that reaches y 100.
final class TunnelRowsTest {
  private final Map<Position, Part> lining = new HashMap<>();
  private final Set<Position> removed = new HashSet<>();
  private final Map<Position, BlockState> world = new HashMap<>();
  private final List<CheckBore.Column> columns = new ArrayList<>();
  private final Set<Position> planned = new HashSet<>();

  private final List<CheckBore.Mouth> mouths =
      new ArrayList<>(
          List.of(
              new CheckBore.Mouth(at(0, 9, 0), -1, 0), new CheckBore.Mouth(at(10, 9, 0), 1, 0)));
  private final Map<Position, CheckBore.Covered> covered = new HashMap<>();
  private final Set<Position> flooded = new HashSet<>();
  private final Set<Position> carried = new HashSet<>();
  private CheckBore.Road road = new CheckBore.Road(List.of(), 0, 0, 0);
  private final Set<Position> uncovered = new HashSet<>();
  private final List<CheckBore.Portal> portals = new ArrayList<>();
  private Optional<Box> guard = Optional.empty();

  private TunnelRowsTest bored() {
    for (long x = 0; x <= 10; x++) {
      for (long z = -2; z <= 2; z++) {
        for (long y = 9; y <= 13; y++) {
          if (Math.abs(z) == 2 || y == 9 || y == 13) {
            lining.put(at(x, y, z), HandBuilt.part("t"));
          } else {
            removed.add(at(x, y, z));
          }
        }
        if (Math.abs(z) < 2) {
          columns.add(new CheckBore.Column(at(x, 10, z), 10, 10, 0));
        }
      }
    }
    return this;
  }

  /// Takes the bore as the first ten stations of a road that goes on for ten more, with a deck 3
  /// wide past the far end, the road's alone for four stations.
  private TunnelRowsTest onARoad() {
    var stations = new ArrayList<Position>();
    for (long x = 0; x <= 20; x++) {
      stations.add(at(x, 9, 0));
    }
    road = new CheckBore.Road(stations, 0, 10, 4);
    for (long x = 11; x <= 16; x++) {
      for (long z = -1; z <= 1; z++) {
        carried.add(at(x, 9, z));
      }
    }
    return this;
  }

  private CheckReport check() {
    var cells = new HashMap<Position, LoweredCell>();
    lining.forEach(
        (where, part) -> cells.put(where, new LoweredCell(part.content(), Optional.of(part))));
    var bore =
        new CheckBore(
            columns,
            3,
            mouths,
            5,
            2,
            planned,
            List.copyOf(covered.values()),
            road,
            uncovered,
            portals,
            guard);
    var natural =
        Set.of(
            "minecraft:air",
            "minecraft:stone",
            "minecraft:water",
            "minecraft:gravel",
            "minecraft:sand",
            "minecraft:short_grass");
    return StructureCheck.run(
        new CheckRequest(
            CheckKind.TUNNEL,
            new KeepOut(HandBuilt.ARCH, List.of(), List.of()),
            cells,
            removed,
            HandBuilt.box(-1, 0, -3, 16, 40, 3),
            new CheckWorld(
                snapshot(), natural::contains, natural::contains, -64, natural::contains),
            List.of(),
            List.of(),
            Set.of(),
            carried,
            Set.of(),
            Set.of(),
            Set.of(),
            flooded,
            Set.of(),
            Set.of(),
            Optional.of(bore),
            Set.of()));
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

  private static TunnelRowsTest tunnel() {
    return new TunnelRowsTest().bored();
  }

  @Test
  void aLinedBoreThroughStonePasses() {
    assertEquals(Map.of(), failed(tunnel().check()));
  }

  @Test
  void aBlockLeftInTheClearSpaceFailsIt() {
    TunnelRowsTest test = tunnel();
    test.removed.remove(at(5, 11, 0));

    assertOnly(test.check(), "clear_space", at(5, 11, 0));
  }

  @Test
  void aColumnWhereTheLineStepsMayStartABlockHigher() {
    TunnelRowsTest test = tunnel();
    test.columns.removeIf(column -> column.floor().equals(at(5, 10, 0)));
    test.columns.add(new CheckBore.Column(at(5, 10, 0), 10, 11, 0));
    test.removed.remove(at(5, 10, 0));
    test.lining.put(at(5, 10, 0), HandBuilt.part("t"));
    test.removed.add(at(5, 13, 0));
    test.lining.remove(at(5, 13, 0));
    test.lining.put(at(5, 14, 0), HandBuilt.part("t"));

    assertEquals(Map.of(), failed(test.check()));
  }

  @Test
  void aBlockOfTheLiningOutsideTheProtectionFailsIt() {
    TunnelRowsTest test = tunnel();
    test.lining.put(at(5, 13, 0), HandBuilt.part("t280"));
    test.lining.put(at(5, 9, 0), HandBuilt.part("t200"));
    test.guard = Optional.of(HandBuilt.box(0, 10, -2, 10, 13, 2));

    assertEquals(Map.of(), failed(test.check()), "a portal's block may stand outside");

    test.guard = Optional.of(HandBuilt.box(0, 9, -2, 10, 12, 2));
    assertOnly(test.check(), "guard_holds_lining", at(5, 13, 0));
  }

  @Test
  void theRowOfTheProtectionRunsOnlyWhereTheTunnelHasOne() {
    TunnelRowsTest test = tunnel();

    assertFalse(test.check().ran().contains("guard_holds_lining"));

    test.guard = Optional.of(HandBuilt.box(0, 9, -2, 10, 13, 2));
    assertTrue(test.check().ran().contains("guard_holds_lining"));
  }

  @Test
  void aHoleInTheLiningFailsIt() {
    TunnelRowsTest test = tunnel();
    test.lining.remove(at(5, 11, -2));

    assertOnly(test.check(), "lining_continuous", at(5, 11, -2));
  }

  @Test
  void theStairOfASlantedMouthNeedsNoLining() {
    TunnelRowsTest test = tunnel();
    test.columns.add(new CheckBore.Column(at(-1, 10, 1), 10, 10, 0));
    for (long y = 10; y <= 12; y++) {
      test.removed.add(at(-1, y, 1));
      test.lining.put(at(-1, y, 2), HandBuilt.part("t"));
    }
    test.lining.put(at(-1, 9, 1), HandBuilt.part("t"));
    test.lining.put(at(-1, 13, 1), HandBuilt.part("t"));

    assertEquals(Map.of(), failed(test.check()));
  }

  @Test
  void waterAndATorchEndTheCount() {
    for (String block : List.of("water", "torch")) {
      TunnelRowsTest test = tunnel();
      test.world.put(at(5, 14, 0), state("minecraft:" + block));

      assertOnly(test.check(), "cover", at(5, 13, 0));
    }
  }

  @Test
  void dripstoneIsPassedOverAndWaterInItEndsTheCount() {
    TunnelRowsTest dry = tunnel();
    dry.world.put(at(5, 14, 0), state("minecraft:pointed_dripstone"));

    assertEquals(Map.of(), failed(dry.check()));

    TunnelRowsTest wet = tunnel();
    wet.world.put(
        at(5, 14, 0), new BlockState("minecraft:pointed_dripstone", Map.of("waterlogged", "true")));

    assertOnly(wet.check(), "cover", at(5, 13, 0));
  }

  @Test
  void airLeavesAndPlantsUpToTheSkyOverOneBlockAreNoCover() {
    for (String block : List.of("air", "oak_leaves", "short_grass")) {
      TunnelRowsTest test = tunnel();
      for (long y = 15; y <= 127; y++) {
        test.world.put(at(5, y, 0), state("minecraft:" + block));
      }

      assertOnly(test.check(), "cover", at(5, 13, 0));
    }
  }

  @Test
  void aBuiltBlockIsCover() {
    TunnelRowsTest test = tunnel();
    test.world.put(at(5, 14, 0), state("minecraft:oak_planks"));

    assertEquals(Map.of(), failed(test.check()));
  }

  @Test
  void theSurfaceOfACrossedRoadIsCoverBeforeItIsBuilt() {
    TunnelRowsTest test = tunnel();
    test.world.put(at(5, 14, 0), state("minecraft:air"));
    test.planned.add(at(5, 14, 0));

    assertOnly(test.check(), "cover", at(5, 13, 0));

    test.world.remove(at(5, 14, 0));
    test.world.put(at(5, 15, 0), state("minecraft:air"));
    test.planned.clear();
    test.planned.add(at(5, 15, 0));
    assertEquals(Map.of(), failed(test.check()));
  }

  @Test
  void cavesOverTheTunnelArePassedOver() {
    TunnelRowsTest test = tunnel();
    for (long y : new long[] {14, 16, 17, 18}) {
      test.world.put(at(5, y, 0), state("minecraft:air"));
    }

    assertEquals(Map.of(), failed(test.check()));
  }

  @Test
  void blocksThatACavePartsAreNotCountedTogether() {
    TunnelRowsTest test = tunnel();
    test.world.put(at(5, 15, 0), state("minecraft:air"));
    for (long y = 17; y <= 127; y++) {
      test.world.put(at(5, y, 0), state("minecraft:air"));
    }

    assertOnly(test.check(), "cover", at(5, 13, 0));
  }

  /// The far mouth of a line on a slant: the block one short of the end lies behind it.
  @Test
  void aBlockOpenBesideASlantedMouthFailsIt() {
    TunnelRowsTest test = tunnel();
    test.mouths.set(1, new CheckBore.Mouth(at(10, 9, 0), 2, 1));
    test.lining.remove(at(9, 11, 2));

    assertOnly(test.check(), "lining_continuous", at(9, 11, 2));
  }

  @Test
  void twoPassesWithNoBlockBetweenThemFailIt() {
    TunnelRowsTest test = tunnel();
    for (long x = 0; x <= 10; x++) {
      for (long z = -2; z <= 2; z++) {
        for (long y = 13; y <= 16; y++) {
          if (Math.abs(z) == 2 || y == 16) {
            test.lining.put(at(x, y, z), HandBuilt.part("t"));
          } else {
            test.lining.remove(at(x, y, z));
            test.removed.add(at(x, y, z));
          }
        }
        if (Math.abs(z) < 2) {
          test.columns.add(new CheckBore.Column(at(x, 13, z), 13, 13, 1));
        }
      }
    }

    assertEquals(Set.of("lining_continuous"), failed(test.check()).keySet());
  }

  @Test
  void lavaBesideAMouthGetsIn() {
    TunnelRowsTest test = tunnel();
    test.world.put(at(-1, 11, 0), state("minecraft:lava"));

    assertOnly(test.check(), "liquid_kept_out", at(-1, 11, 0));
  }

  @Test
  void waterBesideAMouthGetsIn() {
    TunnelRowsTest test = tunnel();
    test.world.put(at(-1, 11, 0), state("minecraft:water"));

    assertOnly(test.check(), "liquid_kept_out", at(-1, 11, 0));
  }

  @Test
  void waterUnderTheMouthDoesNotRunUp() {
    TunnelRowsTest test = tunnel();
    test.world.put(at(-1, 9, 0), state("minecraft:water"));

    assertEquals(Map.of(), failed(test.check()));
  }

  @Test
  void aBlockThatFallsAndIsTakenFailsTheRow() {
    TunnelRowsTest test = tunnel();
    test.world.put(at(5, 30, 0), state("minecraft:sand"));
    test.removed.add(at(5, 30, 0));

    assertOnly(test.check(), "falling_blocks_stay", at(5, 30, 0));
  }

  @Test
  void aBlockThatFallsOverAnEmptiedCellFailsTheRow() {
    TunnelRowsTest test = tunnel();
    test.removed.add(at(5, 30, 0));
    test.world.put(at(5, 31, 0), state("minecraft:gravel"));

    assertOnly(test.check(), "falling_blocks_stay", at(5, 31, 0));
  }

  @Test
  void aBlockThatFallsRestsOnTheLining() {
    TunnelRowsTest test = tunnel();
    test.world.put(at(5, 14, 0), state("minecraft:gravel"));
    test.world.put(at(5, 15, 0), state("minecraft:gravel"));

    assertEquals(Map.of(), failed(test.check()));
  }

  @Test
  void aThinColumnPassesWhereTheGroundItAsksForMakesUpTheCover() {
    TunnelRowsTest test = tunnel().ground(14).cover(15);

    assertEquals(Map.of(), failed(test.check()));
  }

  @Test
  void aColumnThatAsksForTooLittleGroundFailsTheCover() {
    TunnelRowsTest test = tunnel().ground(14).cover(15);
    test.covered.put(at(5, 0, 0), new CheckBore.Covered(at(5, 0, 0), 14, 10, 12));

    assertOnly(test.check(), "cover", at(5, 13, 0));
  }

  @Test
  void aColumnWithoutAnAskIsHeldToTheGroundThatStands() {
    TunnelRowsTest test = tunnel().ground(14).cover(15);
    test.covered.remove(at(5, 0, 0));

    assertOnly(test.check(), "cover", at(5, 13, 0));
  }

  @Test
  void waterOverTheRoofIsFilledOnlyWhereNoGroundLiesOverIt() {
    TunnelRowsTest pond = tunnel().ground(13).cover(15);
    pond.world.put(at(5, 14, 0), state("minecraft:water"));
    assertEquals(Map.of(), failed(pond.check()));

    TunnelRowsTest pocket = tunnel().ground(16).cover(17);
    pocket.world.put(at(5, 14, 0), state("minecraft:water"));
    assertOnly(pocket.check(), "cover", at(5, 13, 0));
  }

  @Test
  void aCoveredColumnPassesNothingOverThatABoredOneDoes() {
    TunnelRowsTest test = tunnel().ground(16);
    test.world.put(at(5, 14, 0), state("minecraft:air"));
    assertEquals(Map.of(), failed(test.check()));

    test.cover(16);
    assertOnly(test.check(), "cover", at(5, 13, 0));
  }

  @Test
  void aLeafOrAPlantInACoveredColumnIsFilledLikeAir() {
    for (String block : List.of("oak_leaves", "short_grass")) {
      TunnelRowsTest test = tunnel().ground(14).cover(15);
      test.world.put(at(5, 15, 0), state("minecraft:" + block));
      assertEquals(Map.of(), failed(test.check()), block);
    }
  }

  @Test
  void waterThatTheTunnelLetIntoTheOpeningIsNoneOfAForeignBlock() {
    TunnelRowsTest test = tunnel().ground(17).cover(17);
    test.covered.put(at(5, 0, 0), new CheckBore.Covered(at(5, 0, 0), 17, 10, 14));
    test.flooded.add(at(5, 14, 0));
    test.world.put(at(5, 14, 0), state("minecraft:water"));

    assertFalse(failed(test.check()).containsKey("opening_kept"));
  }

  @Test
  void theLowestCellOfAnOpeningIsLookedAt() {
    TunnelRowsTest test = tunnel().ground(16).cover(16);
    test.covered.put(at(5, 0, 0), new CheckBore.Covered(at(5, 0, 0), 16, 8, 12));
    test.lining.remove(at(5, 9, 0));
    test.world.put(at(5, 8, 0), state("minecraft:stone_bricks"));

    assertTrue(failed(test.check()).getOrDefault("opening_kept", List.of()).contains(at(5, 8, 0)));
  }

  @Test
  void aBlockInTheOpeningThatIsNoneOfTheTunnelsFailsIt() {
    TunnelRowsTest test = tunnel().ground(17).cover(17);
    test.covered.put(at(5, 0, 0), new CheckBore.Covered(at(5, 0, 0), 17, 10, 14));

    assertOnly(test.check(), "opening_kept", at(5, 14, 0));
  }

  /// A column that asks nothing has no opening, and still nothing but the tunnel's own may stand in
  /// its clear space. It needs no roof of two.
  @Test
  void aColumnThatAsksForNothingStillHasItsClearSpaceLookedAt() {
    TunnelRowsTest thin = tunnel().ground(17).cover(17);
    thin.covered.put(
        at(5, 0, 0), new CheckBore.Covered(at(5, 0, 0), 13, 10, 12, List.of(), false, false));
    assertFalse(failed(thin.check()).containsKey("opening_kept"));

    TunnelRowsTest built = tunnel().ground(17).cover(17);
    built.covered.put(
        at(5, 0, 0), new CheckBore.Covered(at(5, 0, 0), 13, 10, 14, List.of(), false, false));
    assertOnly(built.check(), "opening_kept", at(5, 14, 0));
  }

  @Test
  void theCheckLooksAtEachRoomIndependently() {
    TunnelRowsTest test = tunnel().ground(16).cover(16);
    test.covered.put(at(5, 0, 0), new CheckBore.Covered(at(5, 0, 0), 16, 10, 11));

    assertFalse(failed(test.check()).containsKey("opening_kept"));
  }

  @Test
  void aSingleClearCellIsAllowedButARoofOfOneFailsIt() {
    TunnelRowsTest low = tunnel().ground(16).cover(16);
    low.covered.put(at(5, 0, 0), new CheckBore.Covered(at(5, 0, 0), 16, 12, 12));
    assertFalse(failed(low.check()).containsKey("opening_kept"));

    TunnelRowsTest roof = tunnel().ground(16).cover(16);
    roof.covered.put(at(5, 0, 0), new CheckBore.Covered(at(5, 0, 0), 13, 10, 12));
    assertEquals(Set.of("cover", "opening_kept"), failed(roof.check()).keySet());
  }

  /// A column that a road completes asks for nothing: what an earthwork fills again on it counts,
  /// and the ground over its top is not cut.
  @Test
  void aColumnThatAsksForNothingCountsWhatIsFilledAgain() {
    TunnelRowsTest test = tunnel().ground(14).cover(15);
    var place = at(5, 0, 0);
    test.covered.put(place, new CheckBore.Covered(place, 13, 1, 0, List.of(15L), false, false));
    assertEquals(Map.of(), failed(test.check()));

    test.covered.put(place, new CheckBore.Covered(place, 13, 1, 0, List.of(), false, false));
    assertOnly(test.check(), "cover", at(5, 13, 0));

    test.world.remove(at(5, 15, 0));
    assertEquals(Map.of(), failed(test.check()));
  }

  /// A bored column that asks for the ground of a road keeps the cover that stands, over a cave
  /// too. A covered column is held to the ground that an earthwork leaves.
  @Test
  void onlyABoredColumnThatAsksForGroundPassesACaveOverItsRoof() {
    TunnelRowsTest test = tunnel().ground(17);
    test.world.put(at(5, 14, 0), state("minecraft:air"));
    var place = at(5, 0, 0);
    test.covered.put(place, new CheckBore.Covered(place, 17, 10, 12, List.of(), true, true));
    assertEquals(Map.of(), failed(test.check()));

    test.covered.put(place, new CheckBore.Covered(place, 17, 10, 12, List.of(), true, false));
    assertOnly(test.check(), "cover", at(5, 13, 0));
  }

  /// Ends the stone at a height, with air over it.
  private TunnelRowsTest ground(long top) {
    for (long x = 0; x <= 10; x++) {
      for (long z = -2; z <= 2; z++) {
        for (long y = top + 1; y <= 101; y++) {
          world.put(at(x, y, z), state("minecraft:air"));
        }
      }
    }
    return this;
  }

  /// Asks for ground up to a height over every column, with the clear space open.
  private TunnelRowsTest cover(long top) {
    for (long x = 0; x <= 10; x++) {
      for (long z = -2; z <= 2; z++) {
        boolean open = Math.abs(z) < 2;
        covered.put(
            at(x, 0, z), new CheckBore.Covered(at(x, 0, z), top, open ? 10 : 1, open ? 12 : 0));
      }
    }
    return this;
  }

  @Test
  void aBlockOverTheRoadPastAnEndFailsIt() {
    TunnelRowsTest test = tunnel().onARoad();
    test.lining.put(at(14, 10, 0), HandBuilt.part("t"));

    assertOnly(test.check(), "road_gets_out", at(14, 10, 0));
  }

  @Test
  void aBlockOverTheRoadFurtherOnIsAllowed() {
    TunnelRowsTest test = tunnel().onARoad();
    test.lining.put(at(15, 10, 0), HandBuilt.part("t"));

    assertEquals(Map.of(), failed(test.check()));
  }

  /// A road that turns at the end, so that its deck straight ahead is in no mouth.
  @Test
  void aFaceToTheRoadPastAnEndIsNoHole() {
    TunnelRowsTest test = tunnel().onARoad();
    test.mouths.set(1, new CheckBore.Mouth(at(10, 9, 0), 0, 1));

    assertEquals(Map.of(), failed(test.check()));
  }

  /// A headwall at the near mouth: a column at each side of the lining, from two blocks under the
  /// floor to two over the roof, and the mouth kept clear one station out.
  private TunnelRowsTest headwall() {
    var columns = new LinkedHashSet<Position>();
    for (long z : new long[] {-3, 3}) {
      columns.add(at(0, 0, z));
      for (long y = 8; y <= 14; y++) {
        lining.put(at(0, y, z), HandBuilt.part("t200"));
      }
    }
    var mouth = new LinkedHashSet<Position>();
    for (long y = 10; y <= 12; y++) {
      for (long z = -1; z <= 1; z++) {
        mouth.add(at(0, y, z));
        mouth.add(at(-1, y, z));
      }
    }
    var wall =
        new CheckMembers.Wall(
            List.of(new CheckMembers.Station(columns, 14, Set.of(), Map.of())),
            List.of(),
            CheckMembers.Bearing.ROCK,
            3,
            1,
            false,
            0);
    var cover = new LinkedHashSet<Position>();
    for (long z : new long[] {-3, 3}) {
      for (long y = 13; y <= 14; y++) {
        cover.add(at(0, y, z));
      }
    }
    portals.add(new CheckBore.Portal(Optional.of(wall), cover, mouth));
    return this;
  }

  @Test
  void aHeadwallAndAnOpenMouthPass() {
    assertEquals(Map.of(), failed(tunnel().headwall().check()));
  }

  @Test
  void aHeadwallWithAHoleFailsPortalWalls() {
    TunnelRowsTest test = tunnel().headwall();
    test.lining.remove(at(0, 10, 3));

    assertOnly(test.check(), "portal_walls", at(0, 10, 3));
  }

  @Test
  void aHeadwallOfTwoCoursesFailsPortalWalls() {
    TunnelRowsTest test = tunnel().headwall();
    for (long y = 8; y <= 12; y++) {
      test.lining.remove(at(0, y, 3));
    }

    assertOnly(test.check(), "portal_walls", at(0, 13, 3));
  }

  @Test
  void aHeadwallOverWhatDoesNotBearFailsPortalWalls() {
    TunnelRowsTest test = tunnel().headwall();
    test.world.put(at(0, 7, -3), state("minecraft:oak_planks"));

    assertOnly(test.check(), "portal_walls", at(0, 8, -3));
  }

  @Test
  void aCellThatAPortalHasToFillAndDoesNotFailsPortalWalls() {
    TunnelRowsTest test = tunnel().headwall();
    test.lining.remove(at(0, 14, 3));

    assertOnly(test.check(), "portal_walls", at(0, 14, 3));
  }

  @Test
  void aRibOrLightInTheFaceFailsPortalRim() {
    for (String tag : List.of("t290", "t700", "t637x")) {
      TunnelRowsTest test = tunnel().headwall();
      test.lining.put(at(0, 14, 3), HandBuilt.part(tag));

      assertOnly(test.check(), "portal_rim", at(0, 14, 3));
    }
  }

  @Test
  void aRibOrLightOnTheThresholdFailsPortalRim() {
    for (String tag : List.of("t290", "t700")) {
      TunnelRowsTest test = tunnel().headwall();
      var portal = test.portals.getFirst();
      Position floor = at(0, 9, 0);
      test.portals.set(
          0, new CheckBore.Portal(portal.wall(), portal.cover(), portal.mouth(), Set.of(floor)));
      test.lining.put(floor, HandBuilt.part(tag));

      assertOnly(test.check(), "portal_rim", floor);
    }
  }

  @Test
  void aBlockInTheMouthFailsMouthOpen() {
    TunnelRowsTest test = tunnel().headwall();
    test.lining.put(at(-1, 10, 0), HandBuilt.part("t200"));

    assertOnly(test.check(), "mouth_open", at(-1, 10, 0));
  }

  @Test
  void aColumnOfACollarNeedsNoCover() {
    TunnelRowsTest test = tunnel();
    test.world.put(at(0, 14, 0), state("minecraft:water"));
    test.uncovered.add(at(0, 0, 0));

    assertEquals(Map.of(), failed(test.check()));
  }
}
