package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static urban_infrastructure.authoring.check.HandBuilt.BEAM;
import static urban_infrastructure.authoring.check.HandBuilt.DECK;
import static urban_infrastructure.authoring.check.HandBuilt.PIER;
import static urban_infrastructure.authoring.check.HandBuilt.box;
import static urban_infrastructure.authoring.check.HandBuilt.surface;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Each row on a solved file written by hand that breaks exactly that row.
final class CheckRowsTest {
  private static final List<String> ROWS =
      List.of(
          "supports_reach_bearing",
          "nothing_floats",
          "deck_is_continuous",
          "clearance_below",
          "cells_allowed",
          "inside_declared_box",
          "removals_allowed",
          "water_unchanged");

  @Test
  void aSoundBridgePassesEveryRow() {
    CheckReport report = HandBuilt.bridge().check();

    assertEquals(ROWS, report.ran());
    assertEquals(Map.of(), failed(report));
    assertEquals(true, report.stopped().isEmpty());
  }

  @Test
  void aPierLegShortOfTheGroundBreaksOnlyTheSupports() {
    CheckReport report = HandBuilt.bridge().without(5, 1, 0).check();

    assertOnly(report, "supports_reach_bearing", at(5, 2, 0));
  }

  @Test
  void anAbutmentShortOfTheGroundBreaksOnlyTheSupports() {
    CheckReport report = HandBuilt.bridge().without(0, 1, 2).check();

    assertOnly(report, "supports_reach_bearing", at(0, 2, 2));
  }

  @Test
  void rockThatIsThinnerThanThreeBlocksDoesNotBear() {
    CheckReport report = HandBuilt.bridge().world(5, -2, 0, "minecraft:air").check();

    assertOnly(report, "supports_reach_bearing", at(5, 1, 0));
  }

  @Test
  void soilDoesNotBear() {
    CheckReport report = HandBuilt.bridge().world(5, 0, 2, "minecraft:dirt").check();

    assertOnly(report, "supports_reach_bearing", at(5, 1, 2));
  }

  @Test
  void aCapThatReachesPastItsLegsAndAFootingAreNoGap() {
    // The footing is wider than the leg, the cap reaches two columns out past one, and a brace
    // hangs under the cap between the legs.
    HandBuilt bridge = HandBuilt.bridge().set(4, 1, 0, PIER).set(6, 1, 0, PIER);
    bridge.set(5, 8, 3, 5, 8, 4, PIER).set(5, 7, 1, BEAM);

    CheckReport report = bridge.check();

    assertEquals(Map.of(), failed(report));
  }

  @Test
  void aCellThatNothingJoinsBreaksOnlyTheFloating() {
    CheckReport report = HandBuilt.bridge().set(2, 5, 1, BEAM).check();

    assertOnly(report, "nothing_floats", at(2, 5, 1));
  }

  @Test
  void theCarriedDeckHoldsWhatHangsFromIt() {
    HandBuilt bridge = HandBuilt.bridge().set(2, 12, 1, BEAM);

    CheckReport report = bridge.carries(2, 11, 1).check();

    assertEquals(Map.of(), failed(report));
  }

  @Test
  void aRowOfTheDeckThatIsMissingBreaksOnlyTheDeck() {
    CheckReport report =
        HandBuilt.bridge().without(3, 10, 0).without(3, 10, 1).without(3, 10, 2).check();

    List<Position> smallerPiece = new ArrayList<>();
    for (long x = 0; x < 3; x++) {
      for (long z = 0; z < 3; z++) {
        smallerPiece.add(at(x, 10, z));
      }
    }
    assertOnly(
        report, "deck_is_continuous", smallerPiece.stream().sorted().toArray(Position[]::new));
  }

  @Test
  void aHoleInTheDeckBreaksOnlyTheDeck() {
    CheckReport report = HandBuilt.bridge().without(3, 10, 1).check();

    assertOnly(report, "deck_is_continuous", at(3, 10, 1));
  }

  @Test
  void aStepOfTwoBlocksInTheDeckBreaksOnlyTheDeck() {
    // The column at x 3 rises two blocks, on blocks that join it to the beam.
    CheckReport report =
        HandBuilt.bridge().set(3, 10, 0, BEAM).set(3, 11, 0, BEAM).set(3, 12, 0, DECK).check();

    assertEquals(List.of("deck_is_continuous"), List.copyOf(failed(report).keySet()));
    assertEquals(
        List.of(at(2, 10, 0), at(4, 10, 0), at(3, 10, 1), at(3, 12, 0)),
        failed(report).get("deck_is_continuous"));
  }

  @Test
  void aCellOverARoadBreaksOnlyTheClearance() {
    CheckReport report = HandBuilt.bridge().set(3, 8, 1, BEAM).check();

    assertOnly(report, "clearance_below", at(3, 8, 1));
  }

  @Test
  void aBeamOverWaterBreaksOnlyTheClearanceAndAPierStandsInIt() {
    HandBuilt bridge = HandBuilt.bridge().water(surface(5, 0), 4);

    CheckReport report = bridge.set(7, 8, 1, BEAM).check();

    assertOnly(report, "clearance_below", at(7, 8, 1));
  }

  @Test
  void aCellInAKeepBoxBreaksOnlyTheAllowedCells() {
    CheckReport report = HandBuilt.bridge().keeps(box(7, 9, 1, 7, 9, 1)).check();

    assertOnly(report, "cells_allowed", at(7, 9, 1));
  }

  @Test
  void aCellInAProtectionBreaksOnlyTheAllowedCells() {
    CheckReport report = HandBuilt.bridge().protects(box(10, 1, 0, 10, 1, 0)).check();

    assertOnly(report, "cells_allowed", at(10, 1, 0));
  }

  @Test
  void aCellInARoadwayBreaksOnlyTheAllowedCells() {
    CheckReport report = HandBuilt.bridge().road(Set.of(at(0, 1, 1)), 0).check();

    assertOnly(report, "cells_allowed", at(0, 1, 1));
  }

  @Test
  void aCellOverABuiltBlockBreaksOnlyTheAllowedCells() {
    CheckReport report = HandBuilt.bridge().world(0, 3, 1, "minecraft:chest").check();

    assertOnly(report, "cells_allowed", at(0, 3, 1));
  }

  @Test
  void theStructuresOwnBlockMayBeReplaced() {
    HandBuilt bridge = HandBuilt.bridge().world(0, 3, 1, "minecraft:chest");

    CheckReport report = bridge.owns(0, 3, 1).check();

    assertEquals(Map.of(), failed(report));
  }

  @Test
  void aCellOfTheCarriedDeckMayNotBeSet() {
    CheckReport report = HandBuilt.bridge().carries(5, 9, 1).check();

    assertOnly(report, "cells_allowed", at(5, 9, 1));
  }

  @Test
  void aCellOutsideTheDeclaredBoxBreaksOnlyTheBox() {
    CheckReport report = HandBuilt.bridge().set(-2, 9, 1, BEAM).set(-1, 9, 1, BEAM).check();

    assertOnly(report, "inside_declared_box", at(-2, 9, 1));
  }

  @Test
  void aRemovedBuiltBlockBreaksOnlyTheRemovals() {
    HandBuilt bridge = HandBuilt.bridge().world(2, 1, 1, "minecraft:oak_planks");

    CheckReport report = bridge.removes(2, 1, 1, "minecraft:oak_planks").check();

    assertOnly(report, "removals_allowed", at(2, 1, 1));
  }

  @Test
  void removedRockAndOwnBlocksAreAllowed() {
    HandBuilt bridge = HandBuilt.bridge().world(2, 1, 1, "minecraft:oak_planks").owns(2, 1, 1);

    CheckReport report =
        bridge.removes(2, 1, 1, "minecraft:oak_planks").removes(2, 0, 1, "minecraft:stone").check();

    assertEquals(Map.of(), failed(report));
  }

  @Test
  void removedWaterBreaksOnlyTheWater() {
    HandBuilt bridge = HandBuilt.bridge().world(2, 1, 1, "minecraft:water");

    CheckReport report = bridge.removes(2, 1, 1, "minecraft:water").check();

    assertOnly(report, "water_unchanged", at(2, 1, 1));
  }

  @Test
  void waterSetWhereThereIsNoneBreaksOnlyTheWater() {
    Part water = Part.of(BEAM.role(), "t800", HandBuilt.state("minecraft:water"));

    CheckReport report = HandBuilt.bridge().set(0, 3, 1, water).check();

    assertOnly(report, "water_unchanged", at(0, 3, 1));
  }

  @Test
  void aSetCellDisplacesWater() {
    CheckReport report = HandBuilt.bridge().world(0, 1, 1, "minecraft:water").check();

    assertEquals(Map.of(), failed(report));
  }

  @Test
  void theStopNamesEveryFailedRowAndTheFirstWithItsLowestSixteenCells() {
    HandBuilt bridge = HandBuilt.bridge().world(2, 1, 1, "minecraft:water");
    bridge.set(0, 15, 0, 9, 15, 1, BEAM).removes(2, 1, 1, "minecraft:water");

    Stopped stopped = bridge.check().stopped().orElseThrow();

    String reason =
        "The finished cells of arch fail the check nothing_floats. Every cell connects to a support"
            + " or an abutment through the structure and the deck it carries. Cells [0, 15, 0],"
            + " [1, 15, 0], [2, 15, 0], [3, 15, 0], [4, 15, 0], [5, 15, 0], [6, 15, 0],"
            + " [7, 15, 0], [8, 15, 0], [9, 15, 0], [0, 15, 1], [1, 15, 1], [2, 15, 1],"
            + " [3, 15, 1], [4, 15, 1], [5, 15, 1] and 4 more. Also failed: water_unchanged.";
    assertEquals(reason, stopped.summary());
    assertEquals(List.of(new Stop(reason, box(0, 15, 0, 9, 15, 1))), stopped.stops());
  }

  private static void assertOnly(CheckReport report, String row, Position... cells) {
    assertEquals(Map.of(row, List.of(cells)), failed(report));
  }

  private static Map<String, List<Position>> failed(CheckReport report) {
    var failed = new LinkedHashMap<String, List<Position>>();
    report.failures().forEach(failure -> failed.put(failure.row(), failure.cells()));
    return failed;
  }

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }
}
