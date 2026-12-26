package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.check.HandBuilt.BEAM;
import static urban_infrastructure.authoring.check.HandBuilt.DECK;
import static urban_infrastructure.authoring.check.HandBuilt.assertOnly;
import static urban_infrastructure.authoring.check.HandBuilt.assertSound;
import static urban_infrastructure.authoring.check.HandBuilt.at;
import static urban_infrastructure.authoring.check.HandBuilt.box;
import static urban_infrastructure.authoring.check.HandBuilt.failed;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.authoring.KeepOut;

/// The deck over its stations.
final class CheckDeckTest {
  private static final String DECK_ROW = "deck_is_continuous";

  @Test
  void aStationThatTheDeckDoesNotCoverBreaksTheDeck() {
    assertOnly(HandBuilt.bridge().covers(11, 10, 1).check(), DECK_ROW, at(11, 10, 1));
  }

  @Test
  void anEndOfTheDeckThatIsMissingIsSeenByItsStations() {
    HandBuilt bridge = HandBuilt.bridge();
    for (long x = 0; x < 3; x++) {
      for (long y = 1; y <= 10; y++) {
        for (long z = 0; z <= 2; z++) {
          bridge.without(x, y, z);
        }
      }
    }

    assertOnly(bridge.check(), DECK_ROW, at(0, 10, 1), at(1, 10, 1), at(2, 10, 1));
  }

  @Test
  void aNotchInOneSideOfTheDeckIsNotSeen() {
    assertSound(HandBuilt.bridge().without(3, 10, 0));
  }

  @Test
  void aStructureWithNoDeckFailsWithItsCellsAndItsStations() {
    HandBuilt bridge = HandBuilt.bridge().set(0, 10, 0, 10, 10, 2, BEAM);

    var failed = failed(bridge.check());

    assertEquals(List.of(DECK_ROW), List.copyOf(failed.keySet()));
    // 33 cells where the deck was, 9 more of the beam, 54 of the abutments and 17 of the pier. The
    // stations are among the first of these.
    assertEquals(113, failed.get(DECK_ROW).size());
  }

  @Test
  void aStructureThatSetsNothingPassesOnTheDeckItCarries() {
    assertSound(standing().covers(0, 10, 1));
    assertOnly(standing().covers(1, 10, 1).check(), DECK_ROW, at(1, 10, 1));
  }

  /// A structure that sets nothing and carries one block, which lies on a post of rock.
  private static HandBuilt standing() {
    HandBuilt bridge = HandBuilt.nothing().carries(0, 10, 1);
    for (long y = 1; y <= 9; y++) {
      bridge.world(0, y, 1, "minecraft:stone");
    }
    return bridge;
  }

  @Test
  void aStructureThatSetsNothingAndCarriesNothingFails() {
    assertOnly(HandBuilt.nothing().covers(0, 10, 1).check(), DECK_ROW, at(0, 10, 1));
  }

  @Test
  void aGapTheDesignAsksForLeavesTwoPiecesOfDeck() {
    HandBuilt broken = gapped(HandBuilt.bridge(), false);
    assertEquals(List.of(DECK_ROW), List.copyOf(failed(broken.check()).keySet()));

    assertSound(gapped(HandBuilt.bridge(), true));
  }

  @Test
  void noDeckStandsInAColumnThatAGapTakes() {
    HandBuilt bridge = gapped(HandBuilt.bridge(), true).set(4, 10, 1, DECK);

    assertEquals(List.of(at(4, 10, 1)), failed(bridge.check()).get(DECK_ROW));
  }

  @Test
  void aColumnOutsideAGapStillHasToHaveADeck() {
    HandBuilt bridge = gapped(HandBuilt.bridge(), true).without(8, 10, 1).covers(8, 10, 1);

    assertTrue(failed(bridge.check()).get(DECK_ROW).contains(at(8, 10, 1)));
  }

  @Test
  void aStepIsAsLargeAsTheDesignAllows() {
    // The deck beyond x 5 is two blocks higher, with a face of the beam between.
    HandBuilt bridge = HandBuilt.bridge();
    for (long x = 6; x <= 10; x++) {
      for (long z = 0; z <= 2; z++) {
        bridge.without(x, 10, z).set(x, 12, z, DECK);
      }
      bridge.set(x, 10, 1, x, 11, 1, BEAM);
    }

    assertEquals(List.of(DECK_ROW), List.copyOf(failed(bridge.check()).keySet()));
    assertSound(bridge.maxStep(2));
  }

  /// The bridge with no deck at x 3, 4 and 5, which its stations there do not ask for.
  ///
  /// @param told whether the check is told that a gap takes those columns
  private static HandBuilt gapped(HandBuilt bridge, boolean told) {
    for (long x = 3; x <= 5; x++) {
      for (long z = 0; z <= 2; z++) {
        bridge.without(x, 10, z);
        if (told) {
          bridge.gap(x, z);
        }
      }
      bridge.covers(x, 10, 1, false);
    }
    return bridge;
  }

  @Test
  void aBridgeHasToGiveTheColumnsOfItsDeck() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new CheckRequest(
                CheckKind.BRIDGE,
                new KeepOut(HandBuilt.ARCH, List.of(), List.of()),
                java.util.Map.of(),
                Set.of(),
                box(0, 0, 0, 0, 0, 0),
                new CheckWorld(HandBuilt.bridge().snapshot(), _ -> false, _ -> false, -64),
                List.of(),
                List.of(),
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of()));
  }

  @Test
  void theDeckOfTheStretchIsPartOfTheWholeCarriedDeck() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new CheckRequest(
                CheckKind.BRIDGE,
                new KeepOut(HandBuilt.ARCH, List.of(), List.of()),
                java.util.Map.of(),
                Set.of(),
                box(0, 0, 0, 0, 0, 0),
                new CheckWorld(HandBuilt.bridge().snapshot(), _ -> false, _ -> false, -64),
                List.of(),
                List.of(),
                Set.of(at(0, 0, 0)),
                Set.of(at(0, 0, 0)),
                Set.of(at(0, 0, 1)),
                Set.of(),
                Set.of(),
                Set.of()));
  }

  @Test
  void theDeckBeyondTheStretchIsNotJudged() {
    // Two blocks over the deck, in a column that the structure's own deck covers.
    assertSound(HandBuilt.bridge().carriesBeyond(3, 12, 1));
  }

  @Test
  void theCarriedDeckIsTheDeckThatIsJudged() {
    assertSound(carrying(null));
    assertOnly(carrying(at(3, 10, 1)).check(), DECK_ROW, at(3, 10, 1));
  }

  @Test
  void theEdgeOfADeckIsNoStep() {
    assertSound(HandBuilt.bridge().set(3, 11, 0, HandBuilt.edge()).set(3, 12, 0, HandBuilt.edge()));
  }

  @Test
  void theHighestCellOfAColumnIsTheOneThatIsWalkedOn() {
    // The deck climbs a block at x 3, where it is two thick, and another at x 4.
    HandBuilt bridge = HandBuilt.bridge().set(3, 11, 0, 3, 11, 2, DECK);
    bridge.set(4, 11, 0, 4, 11, 2, BEAM).set(4, 12, 0, 4, 12, 2, DECK);

    assertSound(bridge.set(5, 11, 0, 5, 11, 2, DECK));
  }

  @Test
  void aDeckCellHighOverTheDeckIsTheOneThatItsColumnIsJudgedBy() {
    HandBuilt bridge = HandBuilt.bridge().set(3, 11, 1, BEAM).set(3, 12, 1, DECK);

    assertOnly(
        bridge.check(),
        DECK_ROW,
        at(3, 10, 0),
        at(2, 10, 1),
        at(4, 10, 1),
        at(3, 10, 2),
        at(3, 12, 1));
  }

  @Test
  void aHoleOfOneColumnBesideTheLineIsAHole() {
    HandBuilt bridge = HandBuilt.bridge().set(0, 10, -2, 10, 10, -1, DECK);

    assertOnly(bridge.without(3, 10, -1).check(), DECK_ROW, at(3, 10, -1));
  }

  @Test
  void aHoleOfFourColumnsIsAHole() {
    HandBuilt bridge = HandBuilt.bridge().set(0, 10, -2, 10, 10, -1, DECK);
    bridge.without(3, 10, -1).without(3, 10, 0).without(4, 10, -1).without(4, 10, 0);

    assertOnly(bridge.check(), DECK_ROW, at(3, 10, -1), at(4, 10, -1), at(3, 10, 0), at(4, 10, 0));
  }

  @Test
  void theInsideOfALoopIsNoHole() {
    // A ring of deck beside the bridge, around 81 columns.
    HandBuilt bridge = HandBuilt.bridge().declares(box(-1, -5, -2, 11, 20, 12));
    bridge.set(0, 10, 3, 0, 10, 12, DECK).set(10, 10, 3, 10, 10, 12, DECK);

    assertSound(bridge.set(1, 10, 12, 9, 10, 12, DECK));
  }

  /// The bridge as one that carries its deck, which the structure then does not set.
  private static HandBuilt carrying(Position missing) {
    HandBuilt bridge = HandBuilt.bridge();
    var deck = new ArrayList<Position>();
    for (long x = 0; x <= 10; x++) {
      for (long z = 0; z <= 2; z++) {
        deck.add(at(x, 10, z));
      }
    }
    for (Position at : deck) {
      bridge.without(at.x(), at.y(), at.z());
      if (!at.equals(missing)) {
        bridge.carries(at.x(), at.y(), at.z());
      }
    }
    return bridge;
  }
}
