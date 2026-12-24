package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static urban_infrastructure.authoring.check.HandBuilt.BEAM;
import static urban_infrastructure.authoring.check.HandBuilt.assertOnly;
import static urban_infrastructure.authoring.check.HandBuilt.assertSound;
import static urban_infrastructure.authoring.check.HandBuilt.at;
import static urban_infrastructure.authoring.check.HandBuilt.box;
import static urban_infrastructure.authoring.check.HandBuilt.failed;
import static urban_infrastructure.authoring.check.HandBuilt.state;
import static urban_infrastructure.authoring.check.HandBuilt.surface;
import static urban_infrastructure.authoring.check.HandBuilt.waterlogged;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.extension.api.lowering.Part;
import org.junit.jupiter.api.Test;

/// Which blocks a structure may take, where, and what happens to water.
final class CheckTakenTest {
  private static final String ALLOWED = "cells_allowed";
  private static final String WATER = "water_unchanged";

  @Test
  void naturalGroundAndAirOfEveryKindMayBeTaken() {
    HandBuilt bridge = HandBuilt.bridge().world(0, 3, 1, "minecraft:dirt");
    bridge.world(0, 4, 1, "minecraft:cave_air");
    bridge.world(2, 1, 1, "minecraft:cave_air").removes(2, 1, 1, "minecraft:cave_air");

    assertSound(bridge.removes(2, 2, 1, "minecraft:air"));
  }

  @Test
  void aWaterloggedBlockThatSomebodyBuiltMayNotBeReplaced() {
    HandBuilt bridge = HandBuilt.bridge().world(0, 3, 1, waterlogged("minecraft:chest"));

    assertOnly(bridge.check(), ALLOWED, at(0, 3, 1));
  }

  @Test
  void aWaterloggedBlockThatSomebodyBuiltMayNotBeRemoved() {
    HandBuilt bridge = HandBuilt.bridge().world(2, 1, 1, waterlogged("minecraft:oak_stairs"));

    var failed = failed(bridge.removes(2, 1, 1, waterlogged("minecraft:oak_stairs")).check());

    assertEquals(
        Map.of("removals_allowed", List.of(at(2, 1, 1)), WATER, List.of(at(2, 1, 1))), failed);
  }

  @Test
  void theStructureMayClearItsOwnWater() {
    HandBuilt bridge = HandBuilt.bridge().world(2, 1, 1, waterlogged("minecraft:stone_brick_wall"));
    bridge.owns(2, 1, 1);

    assertSound(bridge.removes(2, 1, 1, waterlogged("minecraft:stone_brick_wall")));
  }

  @Test
  void waterHeldByABlockOrAPlantIsWater() {
    HandBuilt kelp = HandBuilt.bridge().world(2, 1, 1, "minecraft:kelp");
    HandBuilt wet = HandBuilt.bridge().world(2, 1, 1, waterlogged("minecraft:dirt"));

    assertOnly(kelp.removes(2, 1, 1, "minecraft:kelp").check(), WATER, at(2, 1, 1));
    assertOnly(wet.removes(2, 1, 1, waterlogged("minecraft:dirt")).check(), WATER, at(2, 1, 1));
  }

  @Test
  void aWaterloggedBlockSetInADryOneAddsWater() {
    Part wall = Part.of(BEAM.role(), "t800", waterlogged("minecraft:stone_brick_wall"));

    assertOnly(HandBuilt.bridge().set(0, 3, 1, wall).check(), WATER, at(0, 3, 1));
  }

  @Test
  void waterSetWhereThereIsWaterChangesNothing() {
    Part water = Part.of(BEAM.role(), "t800", state("minecraft:water"));

    assertSound(HandBuilt.bridge().world(0, 3, 1, "minecraft:water").set(0, 3, 1, water));
  }

  @Test
  void aCellThatTheSnapshotLacksPassesNothing() {
    HandBuilt set = HandBuilt.bridge().lacks(0, 3, 1);
    HandBuilt own = HandBuilt.bridge().lacks(0, 3, 1).owns(0, 3, 1);
    HandBuilt removed = HandBuilt.bridge().lacks(2, 1, 1).removes(2, 1, 1, "minecraft:air");

    assertOnly(set.check(), ALLOWED, at(0, 3, 1));
    assertOnly(own.check(), ALLOWED, at(0, 3, 1));
    assertEquals(
        Map.of(ALLOWED, List.of(at(2, 1, 1)), "removals_allowed", List.of(at(2, 1, 1))),
        failed(removed.check()));
  }

  @Test
  void aCellThatTheLoweringClearsIsARemoval() {
    HandBuilt bridge = HandBuilt.bridge().world(2, 1, 1, "minecraft:oak_planks").clears(2, 1, 1);

    assertOnly(bridge.check(), "removals_allowed", at(2, 1, 1));
  }

  @Test
  void aClearedCellKeepsOutOfKeepBoxesAndInsideTheDeclaredBox() {
    HandBuilt kept = HandBuilt.bridge().keeps(box(2, 1, 1, 2, 1, 1));
    HandBuilt outside = HandBuilt.bridge().removes(-2, 1, 1, "minecraft:air");

    assertOnly(kept.removes(2, 1, 1, "minecraft:air").check(), ALLOWED, at(2, 1, 1));
    assertOnly(outside.check(), "inside_declared_box", at(-2, 1, 1));
  }

  @Test
  void aBlockOfTheCarriedDeckMayNotBeClearedThoughNothingStandsThereYet() {
    HandBuilt bridge = HandBuilt.bridge().carries(2, 11, 1);

    assertOnly(bridge.removes(2, 11, 1, "minecraft:air").check(), ALLOWED, at(2, 11, 1));
  }

  @Test
  void aBlockOfTheCarriedDeckBeyondTheStretchMayNotBeTaken() {
    HandBuilt bridge = HandBuilt.bridge().set(2, 11, 1, BEAM).carriesBeyond(2, 11, 1);

    assertOnly(bridge.check(), ALLOWED, at(2, 11, 1));
  }

  @Test
  void everyRoadIsMeasuredAndASupportStandsInNone() {
    HandBuilt bridge = HandBuilt.bridge().road(surface(5, 0), 2);

    assertOnly(
        bridge.check(), "clearance_below", at(5, 1, 0), at(5, 1, 2), at(5, 2, 0), at(5, 2, 2));
  }

  @Test
  void aClearHeightBelowNothingIsAFaultOfTheCaller() {
    assertThrows(IllegalArgumentException.class, () -> new CheckClearance(Set.of(), -1));
  }
}
