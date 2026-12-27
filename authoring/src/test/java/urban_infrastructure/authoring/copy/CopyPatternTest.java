package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.junit.jupiter.api.Test;

/// Built bridges whose patterns have to come back as records that a bridge can be built from.
class CopyPatternTest {
  private static SurveySite deck() {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 8, -2, 40, 8, 2), "smooth_stone");
    site.fill(box(0, 9, -2, 40, 9, -2), "stone_brick_wall");
    return site.fill(box(0, 9, 2, 40, 9, 2), "stone_brick_wall");
  }

  private static SurveyProposal proposal(SurveySite site) {
    var outcome = site.surveyed(box(0, -8, -8, 40, 16, 8)).survey();
    assertTrue(
        outcome instanceof SurveyProposal,
        () -> outcome instanceof Stopped stopped ? stopped.summary() : outcome.toString());
    return (SurveyProposal) outcome;
  }

  private static String member(SurveyProposal proposal, String name) {
    return proposal.elements().getFirst().members().stream()
        .filter(edit -> edit.member().text().equals(name))
        .findFirst()
        .orElseThrow()
        .text();
  }

  @Test
  void postsUnderARoofAreBracedOnBothSidesOfTheCenterLine() {
    var site = deck().fill(box(0, 13, -2, 40, 13, 2), "oak_planks");
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "stone_bricks");
    }
    for (int x = 0; x <= 40; x += 5) {
      site.fill(box(x, 10, -2, x, 12, -2), "oak_fence");
      site.fill(box(x, 10, 2, x, 12, 2), "oak_fence");
    }

    var proposal = proposal(site);

    String braces = member(proposal, "braces");
    assertTrue(braces.contains("from = chord from_across = 2 to = rail"), braces);
    // The roof stands where it was found, at the center of the line and at its height.
    String summary = proposal.summary();
    assertFalse(summary.contains("Missing,"), summary);
    assertFalse(summary.contains("Added,"), summary);
    assertFalse(summary.contains("Different,"), summary);
  }

  @Test
  void aSupportInBandsOfTwoBlocksIsOneSupportAndTheBandsAreCounted() {
    var site = deck();
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "polished_andesite");
      for (int y = 2; y <= 7; y += 4) {
        site.fill(box(x, y, -1, x + 1, y, 0), "smooth_stone");
      }
    }

    var proposal = proposal(site);

    String supports = member(proposal, "supports");
    assertFalse(supports.contains("rise"), supports);
    assertTrue(
        proposal.summary().contains("drawn as that: 16 of minecraft:smooth_stone"),
        proposal.summary());
  }

  @Test
  void aSupportOfMixedBlocksIsOneSupportOfTheMostFrequent() {
    var site = deck();
    String[] mixed = {"stone_bricks", "stone_bricks", "cracked_stone_bricks", "mossy_stone_bricks"};
    for (int x : new int[] {13, 26}) {
      for (int y = 1; y <= 7; y++) {
        for (int z = -1; z <= 0; z++) {
          for (int along = 0; along <= 1; along++) {
            String block = mixed[(3 * y + 5 * z + 7 * along + 20) % mixed.length];
            site.fill(box(x + along, y, z, x + along, y, z), block);
          }
        }
      }
    }

    var proposal = proposal(site);

    assertFalse(member(proposal, "supports").contains("rise"), member(proposal, "supports"));
    assertTrue(proposal.summary().contains("drawn as that:"), proposal.summary());
  }

  @Test
  void aGirderOfASupportsBlockOverABearingIsNotOfTheSupport() {
    var site = deck();
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -1, x, 5, -1), "polished_andesite");
      site.fill(box(x, 6, -1, x, 6, -1), "iron_block");
    }
    site.fill(box(0, 7, -1, 40, 7, -1), "polished_andesite");

    var proposal = proposal(site);

    String guides = member(proposal, "guides");
    assertTrue(guides.contains("part = beam"), guides);
    assertFalse(proposal.summary().contains("Missing,"), proposal.summary());
  }

  @Test
  void supportsAFixedDistanceApartStandThereAndAreNotMoved() {
    var site = deck();
    // Four long, so that the station of a support's middle is not its first.
    for (int x : new int[] {5, 15, 25, 35}) {
      site.fill(box(x, 1, -1, x + 3, 7, 0), "stone_bricks");
    }

    var proposal = proposal(site);

    assertTrue(
        member(proposal, "supports").contains("every = 10 spacing = fixed start = 6"),
        member(proposal, "supports"));
    String summary = proposal.summary();
    assertTrue(summary.contains("10 blocks apart, the first at station 6"), summary);
    assertFalse(summary.contains("No spacing puts"), summary);
    assertFalse(summary.contains("Missing,"), summary);
    assertFalse(summary.contains("Added,"), summary);
  }

  @Test
  void supportsThatStopShortOfTheEndAreNotMovedForTheRoomThatIsLeft() {
    var site = deck();
    for (int x : new int[] {10, 18, 26}) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "stone_bricks");
    }

    // A fixed spacing stands a fourth at station 34. An even one would move all of them.
    var proposal = proposal(site);

    assertTrue(
        member(proposal, "supports").contains("every = 8 spacing = fixed start = 10"),
        member(proposal, "supports"));
    assertTrue(proposal.summary().contains("supports at station 34, where"), proposal.summary());
  }

  @Test
  void supportsWithHaunchesAreWrittenWithAFixedSpacingAndSoIsTheirSection() {
    var site = deck();
    for (int x : new int[] {7, 17, 27, 37}) {
      site.fill(box(x, 1, -2, x + 1, 7, -2), "stone_bricks");
      site.fill(box(x, 1, 2, x + 1, 7, 2), "stone_bricks");
      site.fill(box(x, 5, -1, x + 1, 5, -1), "polished_andesite");
      site.fill(box(x, 5, 1, x + 1, 5, 1), "polished_andesite");
    }

    var proposal = proposal(site);

    String supports = member(proposal, "supports");
    String sections = member(proposal, "sections");
    String spacing = "every = 10 spacing = fixed start = 7";
    assertTrue(supports.contains(spacing), supports);
    assertTrue(sections.contains(spacing + " long = 2"), sections);
    String summary = proposal.summary();
    assertTrue(summary.contains("haunch_1 of the kit, drawn there."), summary);
    assertFalse(summary.contains("No spacing puts"), summary);
    assertFalse(summary.contains("Missing,"), summary);
    assertFalse(summary.contains("Added,"), summary);
    assertFalse(summary.contains("legs are missing"), summary);
  }

  @Test
  void legsThatTheCopyMovesAreTheFirstThingItSays() {
    var site = deck();
    // The even spacing nearest to these stands each leg a station back, so half of it is missing.
    for (int x : new int[] {9, 17, 24}) {
      site.fill(box(x, 1, -2, x + 1, 7, -2), "stone_bricks");
      site.fill(box(x, 1, 2, x + 1, 7, 2), "stone_bricks");
    }

    String summary = proposal(site).summary();

    assertTrue(
        summary.startsWith(
            "The copy does not stand on its legs as this bridge does: 6 of the 6 legs are missing"
                + " from the copy or stand somewhere else in it, for example at ("),
        summary);
  }

  @Test
  void haunchesGoWithSupportsThatAreMovedToAnEvenSpacing() {
    var site = deck();
    // 8 and 9 apart, which no spacing gives.
    for (int x : new int[] {10, 18, 27}) {
      site.fill(box(x, 1, -2, x + 1, 7, -2), "stone_bricks");
      site.fill(box(x, 1, 2, x + 1, 7, 2), "stone_bricks");
      // Below the deck, so that nothing but its support holds it.
      site.fill(box(x, 5, -1, x + 1, 5, -1), "polished_andesite");
      site.fill(box(x, 5, 1, x + 1, 5, 1), "polished_andesite");
    }

    // Offered at all only when no haunch is left floating where a support was.
    String summary = proposal(site).summary();

    assertTrue(summary.contains("No spacing puts the supports where they stand"), summary);
    assertTrue(summary.contains("haunch_1 of the kit, drawn there"), summary);
  }

  @Test
  void aTrestleOfSupportsOneStationLongIsCopiedWhole() {
    var site = deck();
    for (int x = 0; x <= 40; x += 8) {
      site.fill(box(x, 1, -2, x, 6, -2), "stripped_oak_log");
      site.fill(box(x, 1, 2, x, 6, 2), "stripped_oak_log");
      site.fill(box(x, 7, -2, x, 7, 2), "stripped_oak_log");
    }

    String summary = proposal(site).summary();

    assertTrue(summary.contains("draws 389 of the 389 blocks"), summary);
  }

  @Test
  void whatStandsBesideTheSupportsIsDrawnAtTheirStationsAlone() {
    var site = deck();
    for (int x : new int[] {6, 14, 34}) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "stone_bricks");
      site.fill(box(x, 7, -2, x + 1, 7, -2), "polished_andesite");
      site.fill(box(x, 7, 1, x + 1, 7, 2), "polished_andesite");
    }

    String summary = proposal(site).summary();

    assertTrue(summary.contains("the section haunch_1 of the kit, drawn there."), summary);
    assertTrue(summary.contains("draws 389 of the 389 blocks"), summary);
  }

  @Test
  void whatStandsAtOneStationOfEachSupportIsNoSection() {
    var site = deck();
    for (int x : new int[] {9, 19, 29}) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "stone_bricks");
      site.fill(box(x, 9, -2, x, 11, -2), "iron_bars");
      site.fill(box(x, 9, 2, x, 11, 2), "iron_bars");
    }

    String summary = proposal(site).summary();

    assertFalse(summary.contains("stands at the stations of the supports"), summary);
    assertTrue(summary.contains("A small thing stands in 6 places"), summary);
  }

  @Test
  void aSolidArchThatWouldTakeMoreRecordsThanATypeHasStops() {
    var site = new SurveySite().fill(box(-4, -8, -8, 52, 0, 8), "stone");
    site.fill(box(0, 16, -2, 48, 16, 2), "smooth_stone");
    for (int x = 0; x <= 48; x++) {
      double u = (x - 24) / 24.0;
      int soffit = Math.max(1, (int) Math.round(14 - 13 * u * u));
      site.fill(box(x, soffit, -2, x, 15, 2), "stone_bricks");
    }

    var outcome = site.surveyed(box(-4, -8, -8, 52, 24, 8)).survey();

    String reason = ((Stopped) outcome).summary();
    assertTrue(reason.contains("records, more than 64"), reason);
  }

  @Test
  void aFootOfAnotherBlockIsASupportOfItsOwnBeneathTheOther() {
    var site = deck();
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -1, x + 1, 3, 0), "polished_deepslate");
      site.fill(box(x, 4, -1, x + 1, 7, 0), "polished_andesite");
    }

    var proposal = proposal(site);

    String supports = member(proposal, "supports");
    assertTrue(supports.indexOf("part = base") < supports.indexOf("part = pier"), supports);
    assertFalse(proposal.summary().contains("Different,"), proposal.summary());
    assertFalse(proposal.summary().contains("Missing,"), proposal.summary());
  }

  @Test
  void blocksOfASupportThatAreDrawnAsAnotherAreCounted() {
    var site = deck();
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "polished_andesite");
      site.fill(box(x, 2, -1, x, 2, -1), "polished_deepslate");
      site.fill(box(x, 5, 0, x, 5, 0), "polished_deepslate");
    }

    String summary = proposal(site).summary();

    assertTrue(summary.contains("drawn as that: 4 of minecraft:polished_deepslate"), summary);
  }

  @Test
  void aHollowSupportIsSaidToBeDrawnSolid() {
    var site = deck();
    for (int x : new int[] {11, 27}) {
      site.fill(box(x, 1, -2, x + 4, 7, 1), "stone_bricks");
      site.fill(box(x + 1, 1, -1, x + 3, 7, 0), "air");
    }

    String summary = proposal(site).summary();

    assertTrue(summary.contains("drawn solid: 84"), summary);
  }
}
