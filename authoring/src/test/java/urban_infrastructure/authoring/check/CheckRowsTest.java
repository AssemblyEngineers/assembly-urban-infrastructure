package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.check.HandBuilt.BEAM;
import static urban_infrastructure.authoring.check.HandBuilt.DECK;
import static urban_infrastructure.authoring.check.HandBuilt.assertOnly;
import static urban_infrastructure.authoring.check.HandBuilt.assertSound;
import static urban_infrastructure.authoring.check.HandBuilt.at;
import static urban_infrastructure.authoring.check.HandBuilt.box;
import static urban_infrastructure.authoring.check.HandBuilt.failed;
import static urban_infrastructure.authoring.check.HandBuilt.surface;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Each row on a solved file written by hand that breaks exactly that row.
final class CheckRowsTest {
  private static final List<String> ROWS =
      List.of(
          "supports_reach_bearing",
          "fixed_supports_on_bearing",
          "supports_keep_their_size",
          "nothing_floats",
          "guides_are_continuous",
          "braces_reach_both_ends",
          "roadway_is_clear",
          "fixed_supports_are_apart",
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
    // And the station of the row that is gone.
    smallerPiece.add(at(3, 10, 1));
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
    assertTrue(
        report.failures().getFirst().sentence().endsWith(" over a road, which needs 4."),
        report.failures().getFirst().sentence());
  }

  @Test
  void aBeamOverWaterBreaksOnlyTheClearanceAndAPierStandsInIt() {
    HandBuilt bridge = HandBuilt.bridge().water(surface(5, 0), 4);

    CheckReport report = bridge.set(7, 8, 1, BEAM).check();

    assertOnly(report, "clearance_below", at(7, 8, 1));
    assertTrue(
        report.failures().getFirst().sentence().contains(" over water, which needs "),
        report.failures().getFirst().sentence());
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
  void aTreeThatIsFelledMayReachPastTheDeclaredBox() {
    CheckReport report = HandBuilt.bridge().fells(2, 21, 1, "minecraft:oak_leaves").check();

    assertEquals(Map.of(), failed(report));
  }

  @Test
  void anyOtherCellClearedOutsideTheDeclaredBoxBreaksTheBox() {
    HandBuilt bridge = HandBuilt.bridge().world(2, 21, 1, "minecraft:dirt");

    CheckReport report = bridge.removes(2, 21, 1, "minecraft:dirt").check();

    assertOnly(report, "inside_declared_box", at(2, 21, 1));
  }

  @Test
  void waterMayTakeThePlaceOfHalfAPlant() {
    CheckReport report = HandBuilt.bridge().floods(2, 1, 1, "minecraft:kelp").check();

    assertEquals(Map.of(), failed(report));
  }

  @Test
  void anOwnCellThatIsSetOutsideTheDeclaredBoxBreaksTheBox() {
    HandBuilt bridge = HandBuilt.bridge().set(-2, 9, 1, BEAM).set(-1, 9, 1, BEAM);

    CheckReport report = bridge.owns(-2, 9, 1).check();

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
  void aDeckOrACapThatDisplacesWaterBreaksOnlyTheWater() {
    CheckReport report =
        HandBuilt.bridge()
            .world(3, 9, 1, "minecraft:water")
            .world(5, 8, 1, "minecraft:water")
            .check();

    assertOnly(report, "water_unchanged", at(5, 8, 1), at(3, 9, 1));
  }

  @Test
  void aColumnMayBeDryWhereItsBlockCannotBeWaterloggedOrTheWaterWasFlowing() {
    Part wall = wall("false", "");
    Part slab = wall("false", "double");

    assertSound(
        HandBuilt.bridge()
            .set(0, 1, 1, slab)
            .world(0, 1, 1, water(0))
            .set(0, 2, 1, wall)
            .world(0, 2, 1, water(3)));
  }

  @Test
  void aColumnThatLeavesAWaterSourceDryThoughItCouldHoldItBreaksOnlyTheWater() {
    CheckReport report =
        HandBuilt.bridge()
            .set(0, 1, 1, wall("false", ""))
            .world(0, 1, 1, water(0))
            .set(0, 2, 1, wall("false", ""))
            .world(0, 2, 1, "minecraft:kelp")
            .check();

    assertOnly(report, "water_unchanged", at(0, 1, 1), at(0, 2, 1));
  }

  @Test
  void aColumnMayBeDryInItsOwnCellsSinceTheRecordKeepsNoLevel() {
    assertSound(
        HandBuilt.bridge()
            .set(0, 1, 1, wall("false", ""))
            .world(0, 1, 1, "minecraft:water")
            .owns(0, 1, 1));
  }

  @Test
  void aWaterloggedBlockKeepsASourceAndMakesNoneOfFlowingWater() {
    Part wall = wall("true", "");
    assertSound(HandBuilt.bridge().set(0, 1, 1, wall).world(0, 1, 1, water(0)));

    CheckReport report = HandBuilt.bridge().set(0, 1, 1, wall).world(0, 1, 1, water(2)).check();

    assertOnly(report, "water_unchanged", at(0, 1, 1));
  }

  @Test
  void aRibABraceOrAJointThatDipsIntoWaterBreaksOnlyTheWaterThoughItKeepsIt() {
    BlockState wall = wall("true", "").content();

    CheckReport report =
        HandBuilt.bridge()
            .set(0, 1, 1, Part.of(BEAM.role(), "t800", wall))
            .world(0, 1, 1, water(0))
            .set(0, 2, 1, Part.of(BEAM.role(), "t400", wall))
            .world(0, 2, 1, water(0))
            .set(0, 3, 1, Part.of(BEAM.role(), "t999", wall))
            .world(0, 3, 1, water(0))
            .check();

    assertOnly(report, "water_unchanged", at(0, 1, 1), at(0, 2, 1), at(0, 3, 1));
  }

  private static Part wall(String waterlogged, String type) {
    Map<String, String> properties =
        type.isEmpty()
            ? Map.of("waterlogged", waterlogged)
            : Map.of("waterlogged", waterlogged, "type", type);
    return Part.of(
        HandBuilt.ABUTMENT.role(),
        HandBuilt.ABUTMENT.tag(),
        new BlockState("minecraft:stone_brick_wall", properties));
  }

  private static BlockState water(int level) {
    return new BlockState("minecraft:water", Map.of("level", Integer.toString(level)));
  }

  @Test
  void theStopNamesEveryFailedRowAndTheFirstWithItsLowestSixteenCells() {
    HandBuilt bridge = HandBuilt.bridge().world(2, 1, 1, "minecraft:water");
    bridge.set(0, 15, 0, 9, 15, 1, BEAM).removes(2, 1, 1, "minecraft:water");

    Stopped stopped = bridge.check().stopped().orElseThrow();

    String reason =
        "The finished cells of arch fail the check nothing_floats. Unless the type lets its cells"
            + " float, every cell and every block of the carried deck along the stretch connects"
            + " through the structure and the deck it carries to a support that stands on the"
            + " ground, an abutment, or a piece of a deck that lies on natural ground. Cells"
            + " [0, 15, 0],"
            + " [1, 15, 0], [2, 15, 0], [3, 15, 0], [4, 15, 0], [5, 15, 0], [6, 15, 0],"
            + " [7, 15, 0], [8, 15, 0], [9, 15, 0], [0, 15, 1], [1, 15, 1], [2, 15, 1],"
            + " [3, 15, 1], [4, 15, 1], [5, 15, 1] and 4 more. Also failed: water_unchanged.";
    assertEquals(reason, stopped.summary());
    assertEquals(List.of(new Stop(reason, box(0, 15, 0, 9, 15, 1))), stopped.stops());
  }

  @Test
  void givesTheWorstPlaceAsTheLeastRoom() {
    // The beam is one block over the first road and two over the second, which is read later.
    CheckReport report =
        HandBuilt.bridge()
            .road(HandBuilt.surface(2, 7), 4)
            .road(HandBuilt.surface(6, 6), 4)
            .check();

    String sentence =
        report.failures().stream()
            .filter(failure -> failure.row().equals("clearance_below"))
            .findFirst()
            .orElseThrow()
            .sentence();
    assertTrue(sentence.contains("The least room is 1"), sentence);
  }
}
