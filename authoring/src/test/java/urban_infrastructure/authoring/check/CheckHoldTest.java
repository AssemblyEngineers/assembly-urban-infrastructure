package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static urban_infrastructure.authoring.check.HandBuilt.BEAM;
import static urban_infrastructure.authoring.check.HandBuilt.CAP;
import static urban_infrastructure.authoring.check.HandBuilt.PIER;
import static urban_infrastructure.authoring.check.HandBuilt.assertOnly;
import static urban_infrastructure.authoring.check.HandBuilt.assertSound;
import static urban_infrastructure.authoring.check.HandBuilt.at;
import static urban_infrastructure.authoring.check.HandBuilt.failed;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/// What holds a structure up: the columns of its supports and abutments, its caps, and what joins
/// the rest to them.
final class CheckHoldTest {
  private static final String SUPPORTS = "supports_reach_bearing";

  @Test
  void aPierDoesNotStandOnWhatAnotherElementBuilt() {
    HandBuilt bridge = HandBuilt.bridge().builtByAnother(5, 0, 0, "minecraft:stone");

    assertOnly(bridge.check(), SUPPORTS, at(5, 1, 0));
  }

  /// A column of an abutment may end on natural ground of any kind beside one that reaches rock.
  @ParameterizedTest
  @ValueSource(strings = {"minecraft:stone", "minecraft:dirt"})
  void anAbutmentDoesNotLeanOnWhatAnotherElementBuilt(String block) {
    HandBuilt bridge = HandBuilt.bridge().builtByAnother(0, 0, 0, block);

    assertOnly(bridge.check(), SUPPORTS, at(0, 1, 0));
  }

  @Test
  void rockThatIsExactlyThreeBlocksBears() {
    assertSound(HandBuilt.bridge().world(5, -3, 0, "minecraft:air"));
  }

  @Test
  void rockThatTheStructureClearsDoesNotBear() {
    HandBuilt bridge = HandBuilt.bridge().removes(5, 0, 0, "minecraft:stone");

    assertOnly(bridge.check(), SUPPORTS, at(5, 1, 0));
  }

  @Test
  void whatLiesBelowTheBottomOfTheWorldBears() {
    assertSound(HandBuilt.bridge().world(5, 0, 0, "minecraft:dirt").bottomAt(1));
  }

  @Test
  void theLowestLayerOfTheWorldHasToBearItself() {
    HandBuilt bridge = HandBuilt.bridge().world(5, 0, 0, "minecraft:dirt").bottomAt(0);

    assertOnly(bridge.check(), SUPPORTS, at(5, 1, 0));
  }

  @Test
  void aColumnGoesThroughTheDeckThatIsCarriedBeyondTheStretch() {
    assertSound(HandBuilt.bridge().without(5, 3, 0).carriesBeyond(5, 3, 0));
  }

  @Test
  void anAbutmentStandsInTheClearHeightOverWater() {
    assertSound(HandBuilt.bridge().water(HandBuilt.surface(0, 0), 4));
  }

  @Test
  void aFootingIsAColumnAndAColumnBesideItHoldsNoneUp() {
    // The footing stands on rock and the leg beside it does not.
    HandBuilt bridge = HandBuilt.bridge().set(4, 1, 0, PIER).world(5, 0, 0, "minecraft:dirt");

    assertOnly(bridge.check(), SUPPORTS, at(5, 1, 0));
  }

  @Test
  void aSecondEntryOfSupportsIsJudgedToo() {
    HandBuilt bridge = HandBuilt.bridge().set(7, 8, 1, HandBuilt.part("t599"));

    assertOnly(bridge.water(HandBuilt.surface(7, -9), 1).check(), SUPPORTS, at(7, 8, 1));
  }

  @Test
  void aStepThatNothingHoldsReachesNoBearing() {
    HandBuilt bridge = HandBuilt.bridge().set(7, 5, 5, 7, 5, 6, HandBuilt.part("t499"));

    assertEquals(List.of(at(7, 5, 5), at(7, 5, 6)), failed(bridge.check()).get(SUPPORTS));
  }

  @Test
  void aStepIsHeldByAColumnBesideItAndHoldsTheStepThatItTouches() {
    assertSound(HandBuilt.bridge().set(6, 5, 0, 6, 5, 1, HandBuilt.part("t499")));
  }

  @Test
  void aPartOfAnotherClassIsNoSupportWhateverItsTag() {
    assertSound(HandBuilt.bridge().set(2, 11, 1, BEAM).set(2, 12, 1, HandBuilt.edge()));
  }

  @Test
  void aLegThatEndsInTheAirReachesAsFarDownAsItsSupportSays() {
    Set<Position> leg = Set.of(at(2, 6, 1), at(2, 7, 1), at(2, 8, 1));
    HandBuilt whole = HandBuilt.bridge().hanging(leg, 2, 6);
    HandBuilt cut = HandBuilt.bridge().hanging(leg, 2, 4);
    for (Position block : leg) {
      whole.set(block.x(), block.y(), block.z(), HandBuilt.part("t599"));
      cut.set(block.x(), block.y(), block.z(), HandBuilt.part("t599"));
    }

    assertSound(whole);
    assertOnly(cut.check(), SUPPORTS, at(2, 6, 1));
  }

  @Test
  void aLegThatEndsInTheAirMayEndSoonerOnFirmGround() {
    HandBuilt bridge = HandBuilt.bridge();
    bridge.hanging(Set.of(at(2, 8, 1)), 2, 3).set(2, 8, 1, HandBuilt.part("t599"));
    bridge.world(2, 7, 1, "minecraft:dirt");

    assertSound(bridge);
  }

  @Test
  void aLegThatTookTheBlockOfTheFirmGroundThatEndedItIsNotCutShort() {
    // The ground was one block thick, and the leg or a guide stands where it was.
    HandBuilt leg = HandBuilt.bridge();
    leg.hanging(Set.of(at(2, 7, 1), at(2, 8, 1)), 2, 4)
        .set(2, 7, 1, 2, 8, 1, HandBuilt.part("t599"))
        .world(2, 7, 1, "minecraft:dirt");
    HandBuilt guide = HandBuilt.bridge();
    guide
        .hanging(Set.of(at(2, 8, 1)), 2, 4)
        .set(2, 8, 1, HandBuilt.part("t599"))
        .set(2, 7, 1, HandBuilt.BEAM)
        .world(2, 7, 1, "minecraft:dirt");

    assertSound(leg);
    assertSound(guide);
  }

  @Test
  void aLegThatEndsInTheAirKeepsTheClearHeightOverWaterInTheCheckToo() {
    HandBuilt bridge = HandBuilt.bridge();
    bridge.hanging(Set.of(at(2, 8, 1)), 2, 8).set(2, 8, 1, HandBuilt.part("t599"));
    for (long z = 0; z <= 2; z++) {
      bridge.world(2, 6, z, "minecraft:water");
    }

    assertOnly(bridge.water(HandBuilt.surface(2, 6), 2).check(), "clearance_below", at(2, 8, 1));
  }

  @Test
  void aCapThatReachesPastItsLegsAndAFootingAreSound() {
    // The footing is wider than the leg, the cap reaches two columns out past one, and a brace
    // hangs under the cap between the legs.
    HandBuilt bridge = HandBuilt.bridge().set(4, 1, 0, PIER).set(6, 1, 0, PIER);

    assertSound(bridge.set(5, 8, 3, 5, 8, 4, CAP).set(5, 7, 1, BEAM));
  }

  @Test
  void aStretchOfACapIsHeldByWhatStandsAboveIt() {
    // Directly under the deck, away from the columns of its support.
    assertSound(HandBuilt.bridge().set(7, 9, 0, CAP));
  }

  @Test
  void aStretchOfACapIsHeldByAColumnOfItsSupportUnderItOrBesideIt() {
    // A column beside the deck, with a cap on it above everything else and one beside its top.
    HandBuilt bridge = HandBuilt.bridge().set(5, 1, 3, 5, 11, 3, PIER);

    assertSound(bridge.set(5, 12, 3, CAP).set(5, 11, 4, CAP));
  }

  @Test
  void aStretchOfACapThatNothingHoldsBreaksOnlyTheSupports() {
    // It stands on a post, above the deck, with no column and nothing over it.
    HandBuilt bridge = HandBuilt.bridge().set(2, 11, 1, BEAM).set(2, 12, 1, CAP);

    assertOnly(bridge.check(), SUPPORTS, at(2, 12, 1));
  }

  @Test
  void aCapOfTwoCellsOneOnTheOtherDoesNotHoldItself() {
    HandBuilt bridge = HandBuilt.bridge().set(2, 11, 1, BEAM).set(2, 12, 1, 2, 13, 1, CAP);

    assertOnly(bridge.check(), SUPPORTS, at(2, 12, 1), at(2, 13, 1));
  }

  @Test
  void aColumnOfAnotherSupportHoldsNoCap() {
    HandBuilt bridge = HandBuilt.bridge().set(5, 1, 3, 5, 11, 3, HandBuilt.part("t599"));

    assertOnly(bridge.set(5, 12, 3, CAP).check(), SUPPORTS, at(5, 12, 3));
  }

  @Test
  void aSupportThatIsOnlyACapIsNotHeldByTheDeckOverADeepGap() {
    HandBuilt bridge = HandBuilt.bridge().set(7, 9, 0, HandBuilt.part("t598c"));

    assertOnly(bridge.check(), SUPPORTS, at(7, 9, 0));
  }

  @Test
  void aSupportThatIsOnlyACapHangsFromTheDeckWhereRockIsCloseBy() {
    // The cap is at y 9. Rock beside it or under it counts at y 8 and y 7.
    assertSound(legless(8, -1, 8));
    assertSound(legless(8, -1, 7));
    assertSound(legless(6, 1, 8));
    assertSound(legless(7, 0, 7));
    assertOnly(legless(8, -1, 6).check(), SUPPORTS, at(7, 9, 0));
    assertOnly(legless(9, 0, 8).check(), SUPPORTS, at(7, 9, 0));
    assertOnly(legless(7, 2, 8).check(), SUPPORTS, at(7, 9, 0));
  }

  @Test
  void rockThatTheRoadsDeckTakesHoldsNoCapWithoutColumns() {
    HandBuilt bridge = legless(8, -1, 8).carriesBeyond(8, 8, -1);

    assertOnly(bridge.check(), SUPPORTS, at(7, 9, 0));
  }

  @Test
  void aSupportThatIsOnlyACapIsNotHeldOverWater() {
    HandBuilt bridge = legless(8, -1, 8).world(7, 1, 0, "minecraft:water");

    assertOnly(bridge.check(), SUPPORTS, at(7, 9, 0));
  }

  @Test
  void rockBesideACapWithoutColumnsHoldsItOnlyWhereItHangs() {
    // It shares a side with a beam that stands on the deck, and nothing is above it.
    HandBuilt bridge = HandBuilt.bridge().set(2, 11, 1, BEAM);
    bridge.set(2, 11, 2, HandBuilt.part("t598c"));
    for (long y = 8; y <= 10; y++) {
      bridge.world(3, y, 3, "minecraft:stone");
    }

    assertOnly(bridge.check(), SUPPORTS, at(2, 11, 2));
  }

  /// A support that is only a cap under the deck, with a needle of rock that ends at the given
  /// block.
  private static HandBuilt legless(long x, long z, long top) {
    HandBuilt bridge = HandBuilt.bridge().set(7, 9, 0, HandBuilt.part("t598c"));
    for (long y = top - 2; y <= top; y++) {
      bridge.world(x, y, z, "minecraft:stone");
    }
    return bridge;
  }

  @Test
  void aCapThatLiesOnRockNeedsNoColumn() {
    // It lies on a needle of rock and shares a side with a beam that hangs from the deck.
    HandBuilt bridge = HandBuilt.bridge().set(2, 9, 2, BEAM);
    bridge.set(2, 9, 3, HandBuilt.part("t598c"));
    for (long y = 6; y <= 8; y++) {
      bridge.world(2, y, 3, "minecraft:stone");
    }

    assertSound(bridge);
  }

  @Test
  void aCapThatLiesOnRockAndJoinsNothingFloats() {
    HandBuilt bridge = HandBuilt.bridge().set(2, 1, 1, HandBuilt.part("t598c"));

    assertOnly(bridge.check(), "nothing_floats", at(2, 1, 1));
  }

  @Test
  void aCapInTheAirIsHeldByNothingAndStartsNothing() {
    HandBuilt bridge = HandBuilt.bridge().set(2, 5, 1, CAP);

    assertEquals(
        Map.of(SUPPORTS, List.of(at(2, 5, 1)), "nothing_floats", List.of(at(2, 5, 1))),
        failed(bridge.check()));
  }

  @Test
  void aCapOverWaterStandsInTheClearHeight() {
    HandBuilt bridge = HandBuilt.bridge().water(HandBuilt.surface(5, 4), 4);

    assertOnly(bridge.check(), "clearance_below", at(5, 8, 0), at(5, 8, 1), at(5, 8, 2));
  }

  @Test
  void aColumnOfAnAbutmentThatLeansOnGroundBesideOneOnRockIsLetOff() {
    assertSound(HandBuilt.bridge().world(0, 0, 1, "minecraft:dirt"));
  }

  @Test
  void aColumnOfAnAbutmentLeansOnNothingButNaturalGround() {
    // The first three are in the table of natural blocks and grow or lie on the ground.
    for (String block :
        List.of(
            "minecraft:short_grass",
            "minecraft:oak_leaves",
            "minecraft:snow",
            "minecraft:torch",
            "minecraft:cobweb",
            "minecraft:chest",
            "minecraft:oak_fence",
            "minecraft:lava")) {
      HandBuilt bridge = HandBuilt.bridge().world(0, 0, 1, block);

      assertOnly(bridge.check(), SUPPORTS, at(0, 1, 1));
    }
  }

  @Test
  void aColumnOfAnAbutmentOverWaterIsNotLetOff() {
    HandBuilt bridge = HandBuilt.bridge().world(0, 0, 1, "minecraft:water");

    assertOnly(bridge.check(), SUPPORTS, at(0, 1, 1));
  }

  @Test
  void aColumnOfAnAbutmentOverGroundThatIsClearedIsNotLetOff() {
    HandBuilt bridge =
        HandBuilt.bridge().world(0, 0, 1, "minecraft:dirt").removes(0, 0, 1, "minecraft:dirt");

    assertOnly(bridge.check(), SUPPORTS, at(0, 1, 1));
  }

  @Test
  void aColumnOfAnAbutmentLeansOnlyOnOneThatReachesRock() {
    HandBuilt bridge = HandBuilt.bridge();
    bridge.world(0, 0, 1, "minecraft:dirt").world(0, 0, 2, "minecraft:dirt");

    // The middle column has one on rock beside it. The last one has only the middle one.
    assertOnly(bridge.check(), SUPPORTS, at(0, 1, 2));
  }

  @Test
  void aDeckHeldByAPierAloneDoesNotFloat() {
    HandBuilt bridge = HandBuilt.bridge();
    for (long y = 1; y <= 9; y++) {
      for (long z = 0; z <= 2; z++) {
        bridge.without(0, y, z).without(10, y, z);
      }
    }

    assertSound(bridge);
    // A column that hangs is the business of the row about supports alone.
    bridge.without(5, 1, 0).without(5, 1, 2);
    assertOnly(bridge.check(), SUPPORTS, at(5, 2, 0), at(5, 2, 2));
  }

  @Test
  void aCarriedDeckThatLiesOnRockHoldsWhatHangsFromIt() {
    // Only the carried deck reaches the rims. The beam under it ends short of them.
    HandBuilt bridge = HandBuilt.nothing().set(1, 9, 1, 9, 9, 1, BEAM);
    for (long x = 0; x <= 10; x++) {
      bridge.covers(x, 10, 1);
      for (long z = 0; z <= 2; z++) {
        bridge.carries(x, 10, z);
      }
    }
    for (long x : new long[] {0, 10}) {
      for (long y = 7; y <= 9; y++) {
        for (long z = 0; z <= 2; z++) {
          bridge.world(x, y, z, "minecraft:stone");
        }
      }
    }

    assertSound(bridge);
  }

  @Test
  void aStretchOfTheCarriedDeckThatSharesOnlyAnEdgeFloats() {
    // One block beside the deck and one higher, so no face of it meets the deck.
    HandBuilt bridge = HandBuilt.bridge().carries(5, 11, 3).carries(6, 11, 3);

    assertOnly(bridge.check(), "nothing_floats", at(5, 11, 3), at(6, 11, 3));
    assertSound(bridge.floating());
  }

  @Test
  void aStretchOfTheCarriedDeckIsHeldByAFaceOfTheStructure() {
    assertSound(HandBuilt.bridge().carries(5, 11, 3).set(5, 11, 2, BEAM));
    // A block under the higher column closes the step to the deck beside it.
    assertSound(HandBuilt.bridge().carries(5, 11, 3).set(5, 10, 3, BEAM));
  }

  @Test
  void whatHangsWithAStretchThatTheWorldHoldsIsHeld() {
    // Far enough over the bridge's own deck that neither shares a face with it. The row on the
    // deck's steps has its own say about a block up there.
    HandBuilt bridge =
        HandBuilt.bridge().carries(5, 15, 3).set(5, 14, 3, BEAM).world(5, 15, 4, "minecraft:stone");

    assertNull(failed(bridge.check()).get("nothing_floats"));
  }

  @Test
  void theCarriedDecksOwnBlocksInTheWorldHoldNothing() {
    HandBuilt bridge =
        HandBuilt.bridge()
            .carries(5, 11, 3)
            .carries(6, 11, 3)
            .world(5, 11, 3, "minecraft:stone")
            .world(6, 11, 3, "minecraft:stone");

    assertOnly(bridge.check(), "nothing_floats", at(5, 11, 3), at(6, 11, 3));
  }

  @Test
  void aStretchThatGoesOnPastTheStationsOfTheStructureIsNotJudged() {
    assertSound(HandBuilt.bridge().carries(5, 11, 3).carriesBeyond(6, 11, 3));
  }

  @Test
  void aThickerDeckOfAHostIsNotStopped() {
    // The lower layer of the deck shares a face with the structure.
    assertSound(HandBuilt.bridge().carries(5, 11, 3).carries(5, 10, 3));
  }

  @Test
  void aStretchThatTheHostStandsOnTheGroundIsNotStopped() {
    assertSound(HandBuilt.bridge().carries(5, 11, 3).grounds(5, 11, 3));
  }

  @Test
  void aStretchIsHeldByABlockOfTheWorldThatStaysBesideIt() {
    HandBuilt bridge = HandBuilt.bridge().carries(5, 11, 3);

    assertSound(bridge.world(5, 11, 4, "minecraft:stone_bricks"));
    // The plan clears it.
    assertEquals(
        List.of(at(5, 11, 3)),
        failed(bridge.removes(5, 11, 4, "minecraft:stone_bricks").check()).get("nothing_floats"));
  }

  @Test
  void aBeamThatOnlyLiesOnTheBedFloats() {
    HandBuilt bridge = HandBuilt.bridge().set(0, 1, 4, 10, 1, 4, BEAM);

    CheckReport report = bridge.check();

    assertEquals(List.of("nothing_floats"), List.copyOf(failed(report).keySet()));
    assertEquals(11, failed(report).get("nothing_floats").size());
  }

  @Test
  void aBlockByItselfOnTheBedFloats() {
    HandBuilt bridge = HandBuilt.bridge().declares(HandBuilt.box(-1, -5, -2, 11, 20, 30));

    assertOnly(bridge.set(5, 1, 30, BEAM).check(), "nothing_floats", at(5, 1, 30));
  }

  @Test
  void aBeamThatBalancesOnANeedleOfRockFloats() {
    HandBuilt bridge = HandBuilt.bridge().set(3, 5, 4, 5, 5, 4, BEAM);
    for (long y = 2; y <= 4; y++) {
      bridge.world(4, y, 4, "minecraft:stone");
    }

    assertOnly(bridge.check(), "nothing_floats", at(3, 5, 4), at(4, 5, 4), at(5, 5, 4));
  }

  @Test
  void cellsThatShareOnlyAnEdgeAreNotJoined() {
    HandBuilt bridge = HandBuilt.bridge().set(2, 11, 3, BEAM);

    assertOnly(bridge.check(), "nothing_floats", at(2, 11, 3));
  }

  @Test
  void aDeckThatLiesOnRockRimsNeedsNoSupportAndNoAbutment() {
    assertSound(rims(7));
  }

  @Test
  void aDeckThatLiesOnNaturalGroundIsHeldHoweverThinOrSoftItIs() {
    assertSound(rims(9));
    assertSound(rimsOf(rims(9), 9, "minecraft:dirt"));
  }

  @Test
  void aDeckOnRimsThatSomebodyBuiltFloats() {
    CheckReport report = rimsOf(rims(9), 9, "minecraft:stone_bricks").check();

    assertEquals(44, failed(report).get("nothing_floats").size(), failed(report).toString());
  }

  private static HandBuilt rimsOf(HandBuilt bridge, long bottom, String block) {
    for (long x : new long[] {0, 10}) {
      for (long y = bottom; y <= 9; y++) {
        for (long z = 0; z <= 2; z++) {
          bridge.world(x, y, z, block);
        }
      }
    }
    return bridge;
  }

  /// A deck and its beam over a gorge, with rock from `bottom` to y 9 under each end.
  private static HandBuilt rims(long bottom) {
    HandBuilt bridge = HandBuilt.nothing().set(0, 10, 0, 10, 10, 2, HandBuilt.DECK);
    bridge.set(0, 9, 1, 10, 9, 1, BEAM);
    for (long x = 0; x <= 10; x++) {
      bridge.covers(x, 10, 1);
    }
    for (long x : new long[] {0, 10}) {
      for (long y = bottom; y <= 9; y++) {
        for (long z = 0; z <= 2; z++) {
          bridge.world(x, y, z, "minecraft:stone");
        }
      }
    }
    return bridge;
  }
}
