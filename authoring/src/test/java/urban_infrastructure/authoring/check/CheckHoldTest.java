package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static urban_infrastructure.authoring.check.HandBuilt.BEAM;
import static urban_infrastructure.authoring.check.HandBuilt.CAP;
import static urban_infrastructure.authoring.check.HandBuilt.PIER;
import static urban_infrastructure.authoring.check.HandBuilt.assertOnly;
import static urban_infrastructure.authoring.check.HandBuilt.assertSound;
import static urban_infrastructure.authoring.check.HandBuilt.at;
import static urban_infrastructure.authoring.check.HandBuilt.failed;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/// What holds a structure up: the columns of its supports and abutments, its caps, and what joins
/// the rest to them.
final class CheckHoldTest {
  private static final String SUPPORTS = "supports_reach_bearing";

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
  void aPartOfAnotherClassIsNoSupportWhateverItsTag() {
    assertSound(HandBuilt.bridge().set(2, 11, 1, BEAM).set(2, 12, 1, HandBuilt.edge()));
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
  void aSupportThatIsOnlyACapIsNotHeldByTheDeck() {
    HandBuilt bridge = HandBuilt.bridge().set(7, 9, 0, HandBuilt.part("t598c"));

    assertOnly(bridge.check(), SUPPORTS, at(7, 9, 0));
  }

  @Test
  void aCapThatLiesOnRockNeedsNoColumn() {
    assertSound(HandBuilt.bridge().set(2, 1, 1, HandBuilt.part("t598c")));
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
  void cellsThatShareOnlyAnEdgeAreNotJoined() {
    HandBuilt bridge = HandBuilt.bridge().set(2, 11, 3, BEAM);

    assertOnly(bridge.check(), "nothing_floats", at(2, 11, 3));
  }

  @Test
  void aDeckThatLiesOnRockRimsNeedsNoSupportAndNoAbutment() {
    assertSound(rims(7));
  }

  @Test
  void aDeckOnRimsTooThinToBearFloats() {
    CheckReport report = rims(9).check();

    assertEquals(List.of("nothing_floats"), List.copyOf(failed(report).keySet()));
    assertEquals(44, failed(report).get("nothing_floats").size());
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
