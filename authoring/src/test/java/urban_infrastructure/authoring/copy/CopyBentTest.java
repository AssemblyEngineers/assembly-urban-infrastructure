package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.authoring.BridgeTrial;

/// The legs of a bent stay together on the bridges that are built from its copy.
class CopyBentTest {
  /// Bents 12 apart from station 5, which no even spacing does, with a leg to each side of the line
  /// and a haunch beside the left one only.
  private static SurveySite bents() {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 8, -4, 40, 8, 4), "smooth_stone");
    for (int x : new int[] {5, 17, 29}) {
      site.fill(box(x, 1, -3, x + 1, 7, -2), "stone_bricks");
      site.fill(box(x, 1, 2, x + 1, 7, 2), "stone_bricks");
      site.fill(box(x, 7, -1, x + 1, 7, -1), "polished_andesite");
    }
    return site.surveyed(box(0, -8, -8, 40, 16, 8));
  }

  private static BridgeProposal.Text written(SurveySite site) {
    var scene = BoxReader.read(site.problem(), SurveySite.job()).scene();
    return BridgeProposal.write(Shape.of(scene, () -> {}), "made", scene.usual());
  }

  /// The proposed type and kit solved on a line over flat ground, `length` being its last station.
  private static BridgeTrial.Result bridge(SurveySite site, int length) {
    var text = written(site);
    var result =
        BridgeTrial.run(
            new BridgeTrial.Proposal(
                new Name("made"),
                text.type(),
                text.trial(),
                new Name("deck_9"),
                length,
                8,
                8,
                flatGround()));
    assertEquals(Optional.empty(), result.reason());
    return result;
  }

  /// Flat stone at height zero under the trial.
  private static BridgeTrial.Terrain flatGround() {
    return new BridgeTrial.Terrain() {
      @Override
      public Optional<String> ground(Position at) {
        return at.y() <= 0 ? Optional.of("minecraft:stone") : Optional.empty();
      }

      @Override
      public boolean rock(String block) {
        return true;
      }
    };
  }

  /// The stations at which a block stands at a height and an offset from the line.
  private static List<Integer> stations(BridgeTrial.Result bridge, int length, int y, int across) {
    return IntStream.rangeClosed(0, length)
        .filter(station -> bridge.cells().containsKey(new Position(station, y, across)))
        .boxed()
        .toList();
  }

  @Test
  void aTrialBetweenTwoEndsKeepsItsOriginalHeightAccessors() {
    var text = written(bents());

    var proposal =
        new BridgeTrial.Proposal(
            new Name("made"),
            text.type(),
            text.trial(),
            new Name("deck_9"),
            40,
            8L,
            11L,
            flatGround());

    assertEquals(40, proposal.last());
    assertEquals(8L, proposal.startHeight());
    assertEquals(11L, proposal.endHeight());
    assertEquals(List.of(new Position(0, 8, 0), new Position(40, 11, 0)), proposal.corners());
  }

  @Test
  void legsOfUnlikeThicknessAreSpacedTogether() {
    var site = new SurveySite().fill(box(0, -8, -8, 23, 0, 8), "stone");
    site.fill(box(0, 8, -4, 23, 8, 4), "smooth_stone");
    // Middles 6 apart from station 5. An even spacing stands the legs of 2 there, not those of 3.
    for (int x : new int[] {5, 11, 17}) {
      site.fill(box(x, 1, -3, x + 1, 7, -2), "stone_bricks");
      site.fill(box(x - 1, 1, 2, x + 1, 7, 2), "stone_bricks");
    }

    var proposal = (SurveyProposal) site.surveyed(box(0, -8, -8, 23, 16, 8)).survey();

    String supports =
        proposal.elements().getFirst().members().stream()
            .filter(edit -> edit.member().text().equals("supports"))
            .findFirst()
            .orElseThrow()
            .text();
    assertEquals(3, supports.split("every = 6 spacing = fixed start = 5", -1).length, supports);
  }

  @Test
  void bothLegsOfABentAndItsHaunchStandTogetherOnALineOfAnyLength() {
    var wanted =
        List.of(
            List.of(5, 6, 17, 18),
            List.of(5, 6, 17, 18, 29, 30),
            List.of(5, 6, 17, 18, 29, 30, 41, 42, 53, 54));
    var lengths = List.of(25, 40, 61);
    for (int i = 0; i < lengths.size(); i++) {
      int length = lengths.get(i);
      var bridge = bridge(bents(), length);
      // Each column of each leg, low down, and the haunch under the deck.
      for (int across : new int[] {-3, -2, 2}) {
        assertEquals(wanted.get(i), stations(bridge, length, 3, across), length + " at " + across);
      }
      assertEquals(wanted.get(i), stations(bridge, length, 7, -1), "haunch of " + length);
      assertTrue(stations(bridge, length, 3, 1).isEmpty(), "" + length);
    }
  }

  /// Lines across between the two legs, at each of these stations.
  private static SurveySite across(SurveySite site, int height, int... stations) {
    for (int x : stations) {
      site.fill(box(x, height, -1, x, height, 1), "polished_deepslate");
    }
    return site;
  }

  @Test
  void aCrossheadAtTheBentsGoesWithThemOnALineOfAnyLength() {
    var site = across(bents(), 5, 5, 6, 17, 18, 29, 30);

    var proposal = (SurveyProposal) site.survey();

    assertTrue(proposal.summary().contains("braces: 0,"), proposal.summary());
    var text = written(site);
    assertFalse(text.type().containsKey("braces"), text.type().toString());
    // With the haunch it is one section of the kit.
    assertTrue(text.kit().contains("section crosshead_1 "), text.kit());
    assertFalse(text.kit().contains("section haunch_"), text.kit());
    for (int length : new int[] {25, 40, 61}) {
      var bridge = bridge(site, length);
      var bents = stations(bridge, length, 3, -3);
      for (int across = -1; across <= 1; across++) {
        assertEquals(bents, stations(bridge, length, 5, across), length + " at " + across);
      }
      assertEquals(bents, stations(bridge, length, 7, -1), "haunch of " + length);
    }
  }

  @Test
  void aLineAcrossThatIsNotAtJustTheBentsStaysABrace() {
    // Under the deck at all three bents and halfway besides, and lower down at two of the bents.
    var site = across(across(bents(), 7, 5, 6, 11, 12, 17, 18, 23, 24, 29, 30), 3, 5, 6, 17, 18);

    var text = written(site);

    assertTrue(text.type().get("braces").contains("crossbeam"), text.type().toString());
    assertFalse(text.kit().contains("crosshead"), text.kit());
    var bridge = bridge(site, 40);
    assertEquals(List.of(5, 6, 11, 12, 17, 18, 23, 24, 29, 30), stations(bridge, 40, 7, 0));
    assertEquals(List.of(5, 6, 17, 18), stations(bridge, 40, 3, 0));
  }

  @Test
  void aCrossheadGoesWithTheSupportsItStandsAtAmongOthers() {
    // Between the bents, legs of their own with a line across from one to the other.
    var site = bents();
    for (int x : new int[] {11, 23, 35}) {
      site.fill(box(x, 1, -4, x, 7, -4), "stone_bricks");
      site.fill(box(x, 1, 3, x, 7, 3), "stone_bricks");
      site.fill(box(x, 3, -3, x, 3, 2), "polished_deepslate");
    }

    var text = written(site);

    assertTrue(text.kit().contains("section crosshead_"), text.kit());
    for (int length : new int[] {40, 61}) {
      var bridge = bridge(site, length);
      assertEquals(stations(bridge, length, 3, -4), stations(bridge, length, 3, 0), "of " + length);
    }
  }

  @Test
  void aCrossheadAtSupportsOfAnEvenSpacingStaysBraces() {
    // A section of an even spacing would draw at the two ends of the line as well.
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 8, -4, 40, 8, 4), "smooth_stone");
    for (int x : new int[] {10, 20, 30}) {
      site.fill(box(x, 1, -3, x, 7, -2), "stone_bricks");
      site.fill(box(x, 1, 2, x, 7, 2), "stone_bricks");
    }
    across(site.surveyed(box(0, -8, -8, 40, 16, 8)), 5, 10, 20, 30);

    var text = written(site);

    assertFalse(text.type().get("supports").contains("fixed"), text.type().toString());
    assertTrue(text.type().get("braces").contains("crossbeam"), text.type().toString());
    assertFalse(text.kit().contains("crosshead"), text.kit());
    assertEquals(List.of(10, 20, 30), stations(bridge(site, 40), 40, 5, 0));
  }

  /// Bents whose crosshead is two courses high, the upper one in the lower course of the deck.
  private static SurveySite intoTheDeck(int... stations) {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 7, -4, 40, 8, 4), "smooth_stone");
    for (int x : stations) {
      site.fill(box(x, 1, -3, x, 5, -2), "stone_bricks");
      site.fill(box(x, 1, 2, x, 5, 2), "stone_bricks");
      site.fill(box(x, 6, -3, x, 7, 2), "polished_deepslate");
    }
    return site.surveyed(box(0, -8, -8, 40, 16, 8));
  }

  /// The stations at which a bridge has a block of a name at a height and an offset.
  private static List<Integer> of(
      BridgeTrial.Result bridge, int length, int y, int across, String block) {
    return stations(bridge, length, y, across).stream()
        .filter(station ->
            bridge.cells().get(new Position(station, y, across)).toString().contains(block))
        .toList();
  }

  @Test
  void aCrossheadThatGoesUpIntoTheDeckIsDrawnThereAsWell() {
    var site = intoTheDeck(5, 17, 29);

    var proposal = (SurveyProposal) site.survey();
    var text = written(site);

    assertTrue(text.type().get("sections").contains("into_deck = yes"), text.type().toString());
    assertFalse(proposal.summary().contains("Blocks of the deck"), proposal.summary());
    for (int length : new int[] {40, 61}) {
      var bridge = bridge(site, length);
      var bents = stations(bridge, length, 3, -3);
      for (int y : new int[] {6, 7}) {
        assertEquals(bents, of(bridge, length, y, 0, "deepslate"), length + " at " + y);
      }
      // The deck keeps its surface, and its lower course between the bents.
      assertTrue(of(bridge, length, 8, 0, "deepslate").isEmpty(), "" + length);
      assertEquals(length + 1 - bents.size(), of(bridge, length, 7, 0, "smooth_stone").size());
    }
  }

  @Test
  void aCrossheadUnderTheDeckSaysNothingOfIt() {
    var text = written(across(bents(), 5, 5, 6, 17, 18, 29, 30));

    assertFalse(text.type().get("sections").contains("into_deck"), text.type().toString());
  }

  @Test
  void blocksInTheDeckThatAreNotAtJustTheSupportsStayTheDecks() {
    // Another block at the three bents and halfway between the first two besides.
    var site = intoTheDeck(5, 17, 29);
    site.fill(box(11, 7, -3, 11, 7, 2), "polished_deepslate");

    var proposal = (SurveyProposal) site.survey();
    var text = written(site);

    assertFalse(text.type().toString().contains("into_deck"), text.type().toString());
    assertTrue(proposal.summary().contains("Blocks of the deck"), proposal.summary());
  }

  /// Lamps on a deck 41 long at some stations, on both sides.
  private static BridgeProposal.Text lamps(int... stations) {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 8, -4, 40, 8, 4), "smooth_stone");
    for (int x : stations) {
      site.fill(box(x, 9, -4, x, 9, -4), "lantern");
      site.fill(box(x, 9, 4, x, 9, 4), "lantern");
    }
    return written(site.surveyed(box(0, -8, -8, 40, 16, 8)));
  }

  @Test
  void aSmallThingAtOneSpacingGetsItInItsSlot() {
    var fixed = lamps(1, 11, 21, 31).type().get("slots");
    var even = lamps(0, 10, 20, 30, 40).type().get("slots");
    var uneven = lamps(1, 11, 18, 31).type().get("slots");
    var two = lamps(5, 25).type().get("slots");

    assertTrue(fixed.contains("up = 1 every = 10 spacing = fixed start = 1 }"), fixed);
    assertTrue(even.contains("up = 1 every = 10 spacing = even }"), even);
    assertFalse(uneven.contains("every"), uneven);
    assertFalse(two.contains("every"), two);
  }

  @Test
  void aTypeWithASpacedSlotIsBuiltOnItsOwnLine() {
    var site = bents();
    for (int x : new int[] {1, 11, 21, 31}) {
      site.fill(box(x, 9, -4, x, 9, -4), "lantern");
      site.fill(box(x, 9, 4, x, 9, 4), "lantern");
    }

    assertTrue(written(site).type().get("slots").contains("spacing = fixed"));
    bridge(site, 40);
  }

  /// Piers at some stations of a deck 41 long.
  private static SurveySite piers(int... stations) {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 8, -4, 40, 8, 4), "smooth_stone");
    for (int x : stations) {
      site.fill(box(x, 1, -3, x, 7, -2), "stone_bricks");
      site.fill(box(x, 1, 2, x, 7, 2), "stone_bricks");
    }
    return site.surveyed(box(0, -8, -8, 40, 16, 8));
  }

  @Test
  void piersOneDistanceApartAreNotMovedForTheRoomThatIsLeftPastThem() {
    var site = piers(10, 19, 28);

    var proposal = (SurveyProposal) site.survey();
    var text = written(site);

    assertTrue(
        text.type().get("supports").contains("every = 9 spacing = fixed start = 10"),
        text.type().get("supports"));
    assertTrue(proposal.summary().contains("supports at station 37, where"), proposal.summary());
    assertEquals(List.of(10, 19, 28, 37), stations(bridge(site, 40), 40, 3, -3));
  }

  @Test
  void piersThatAFixedSpacingStandsAsFoundSayNothingMore() {
    var proposal = (SurveyProposal) piers(5, 17, 29).survey();

    assertTrue(proposal.summary().contains("spacing = fixed"), proposal.summary());
    assertFalse(proposal.summary().contains("where none was found"), proposal.summary());
  }

  /// Bents from each of these stations on a line of `length`, the left leg `left` stations long and
  /// the right one `right`, each reaching the same way about the station given.
  private static SurveySite unlike(int length, int left, int right, int... middles) {
    var site = new SurveySite().fill(box(0, -8, -8, length, 0, 8), "stone");
    site.fill(box(0, 8, -4, length, 8, 4), "smooth_stone");
    for (int middle : middles) {
      int from = middle - (left - 1) / 2;
      site.fill(box(from, 1, -3, from + left - 1, 7, -3), "stone_bricks");
      int other = middle - (right - 1) / 2;
      site.fill(box(other, 1, 2, other + right - 1, 7, 2), "stone_bricks");
    }
    return site.surveyed(box(0, -8, -8, length, 16, 8));
  }

  /// The stations of legs of `thick` about each of these.
  private static List<Integer> legs(int thick, int... middles) {
    return IntStream.of(middles)
        .flatMap(middle -> IntStream.range(middle - (thick - 1) / 2, middle + thick / 2 + 1))
        .boxed()
        .toList();
  }

  @Test
  void legsOfAnOddAndAnEvenLengthAreNotMovedApart() {
    int[] middles = {8, 16, 24, 32, 40, 49, 57};

    var bridge = bridge(unlike(62, 2, 3, middles), 62);

    assertEquals(legs(2, middles), stations(bridge, 62, 3, -3));
    assertEquals(legs(3, middles), stations(bridge, 62, 3, 2));
  }

  @Test
  void aLegWithRoomForOneMoreThanTheOtherOfItsBentStandsNoneWhereNoneWasFound() {
    var bridge = bridge(unlike(34, 2, 1, 6, 13, 20, 27), 34);

    assertEquals(legs(2, 6, 13, 20, 27), stations(bridge, 34, 3, -3));
    assertEquals(legs(1, 6, 13, 20, 27), stations(bridge, 34, 3, 2));
  }

  @Test
  void theFirstLineCountsLegsThatWereNeverReadAsSupports() {
    var proposal = (SurveyProposal) unlike(37, 3, 1, 9, 17, 25, 33).survey();

    assertTrue(
        proposal
            .summary()
            .startsWith(
                "The copy does not stand on its legs as this bridge does: 4 of"
                    + " the 8 legs are missing"),
        proposal.summary());
  }

  @Test
  void aMissingPostThatDoesNotReachTheDeckIsNoLeg() {
    // A post on a rock beside a bent, which is no footing of it and is not drawn.
    var site = unlike(37, 2, 2, 9, 17, 25, 33).fill(box(9, 1, 0, 9, 2, 0), "stone");
    site.fill(box(9, 3, 0, 9, 5, 0), "iron_block");

    var proposal = (SurveyProposal) site.survey();

    assertTrue(proposal.summary().contains("3 of minecraft:iron_block"), proposal.summary());
    assertFalse(proposal.summary().contains("does not stand on its legs"), proposal.summary());
  }

  @Test
  void aCrossheadOfTwoSupportsAtTheSameStationsIsWrittenOnce() {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 8, -4, 40, 8, 4), "smooth_stone");
    for (int x : new int[] {5, 17, 29}) {
      // The legs are not mirrored, so each side is a support of its own, with a haunch of its own.
      site.fill(box(x, 1, -3, x + 1, 7, -3), "stone_bricks");
      site.fill(box(x, 1, 2, x + 1, 7, 2), "stone_bricks");
      site.fill(box(x, 7, -4, x + 1, 7, -4), "polished_andesite");
      site.fill(box(x, 7, 3, x + 1, 7, 3), "polished_andesite");
    }
    across(site.surveyed(box(0, -8, -8, 40, 16, 8)), 5, 5, 6, 17, 18, 29, 30);

    var text = written(site);

    assertTrue(text.kit().contains("section crosshead_1 "), text.kit());
    assertFalse(text.kit().contains("section crosshead_2 "), text.kit());
  }

  @Test
  void aFixedSpacingWhoseFurtherSupportWouldLeaveSomethingInTheAirIsNotUsed() {
    // A paved square under a bridge, drawn with it, is read as the deck, and what stands on it as
    // towers and a line between them that nothing of a further tower would hold up.
    var site = new SurveySite().fill(box(-6, -30, -14, 33, -2, 14), "stone");
    site.fill(box(-6, -1, -14, 33, -1, 14), "stone_bricks");
    site.fill(box(-6, 0, -14, 33, 0, 14), "gray_concrete");
    site.fill(box(0, 10, -3, 27, 10, 3), "smooth_stone");
    site.fill(box(0, 11, -3, 27, 11, -3), "stone_brick_wall");
    site.fill(box(0, 11, 3, 27, 11, 3), "stone_brick_wall");
    for (int x : new int[] {6, 12, 18}) {
      site.fill(box(x, 1, -2, x + 2, 9, -2), "stone_bricks");
      site.fill(box(x, 1, 2, x + 2, 9, 2), "stone_bricks");
      site.fill(box(x, 5, -1, x + 2, 5, 1), "iron_block");
    }

    var outcome = site.surveyed(box(-2, -29, -10, 29, 16, 10)).survey();

    assertTrue(outcome instanceof SurveyProposal, outcome.toString());
    String summary = ((SurveyProposal) outcome).summary();
    assertFalse(summary.contains("spacing = fixed"), summary);
    assertTrue(summary.contains("as one every 6"), summary);
  }
}
