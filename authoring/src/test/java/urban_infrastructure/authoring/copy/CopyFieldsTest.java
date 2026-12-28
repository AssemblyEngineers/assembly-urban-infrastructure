package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.junit.jupiter.api.Test;

/// The fields that a proposed type writes only where a bridge has something out of the usual, and
/// the lines of the summary about what was not read as it stood.
class CopyFieldsTest {
  private static SurveySite ground() {
    return new SurveySite().fill(box(0, -9, -8, 40, 0, 8), "stone");
  }

  private static SurveySite deck(SurveySite site) {
    site.fill(box(0, 8, -2, 40, 8, 2), "smooth_stone");
    site.fill(box(0, 9, -2, 40, 9, -2), "stone_brick_wall");
    return site.fill(box(0, 9, 2, 40, 9, 2), "stone_brick_wall");
  }

  private static SurveySite piers(SurveySite site) {
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "stone_bricks");
    }
    return site;
  }

  private static SurveyProposal proposal(SurveySite site) {
    var outcome = site.surveyed(box(0, -8, -8, 40, 24, 8)).survey();
    assertTrue(
        outcome instanceof SurveyProposal,
        () -> outcome instanceof Stopped stopped ? stopped.summary() : outcome.toString());
    return (SurveyProposal) outcome;
  }

  private static String type(SurveyProposal proposal) {
    return proposal.elements().getFirst().members().stream()
        .map(edit -> edit.member().text() + " = " + edit.text())
        .collect(Collectors.joining("\n"));
  }

  private static void writes(SurveySite site, String... fields) {
    String type = type(proposal(site));

    for (String field : fields) {
      assertTrue(type.contains(field), field + " in " + type);
    }
  }

  private static void says(SurveySite site, String line) {
    String summary = proposal(site).summary();

    assertTrue(summary.contains(line), summary);
  }

  @Test
  void aCapOfTwoRowsThatReachesPastTheDeckSaysBoth() {
    var site = deck(ground());
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -1, x + 1, 5, 0), "stone_bricks");
      site.fill(box(x, 6, -3, x + 1, 7, 3), "polished_andesite");
    }

    writes(site, "cap_deep = 2", "cap_out = 1");
  }

  @Test
  void aTowerBesideTheDeckThatHoldsNothingWritesItsRise() {
    var site = piers(deck(ground()));
    site.fill(box(19, 1, -5, 20, 14, -4), "polished_deepslate");

    writes(site, "rise = 6");
  }

  @Test
  void supportsOnSoilBearOnTheGround() {
    var site = piers(deck(ground().fill(box(0, -2, -8, 40, 0, 8), "dirt")));

    writes(site, "bearing = ground");
  }

  @Test
  void girdersInsideTheEdgesOfTheDeckStandInwardOfThem() {
    var site = piers(deck(ground()));
    site.fill(box(0, 7, -1, 40, 7, -1), "polished_deepslate");
    site.fill(box(0, 7, 1, 40, 7, 1), "polished_deepslate");

    writes(site, "side = both across = -1");
  }

  /// Posts beside the deck from a girder under it up to a chord over the road, both sides, with a
  /// beam across the road between the chords every 8 blocks.
  private static SurveySite framed(int chord) {
    var site = piers(deck(ground()));
    for (int z : new int[] {-3, 3}) {
      site.fill(box(0, 7, z, 40, 7, z), "polished_deepslate");
      site.fill(box(0, chord, z, 40, chord, z), "polished_deepslate");
      for (int x = 0; x <= 40; x += 8) {
        site.fill(box(x, 7, z, x, chord, z), "polished_deepslate");
      }
    }
    for (int x = 0; x <= 40; x += 8) {
      site.fill(box(x, chord, -2, x, chord, 2), "polished_andesite");
    }
    return site;
  }

  @Test
  void beamsBetweenChordsOverTheRoadLeaveTheClearanceOverIt() {
    writes(framed(14), "from = chord to = chord", "clear_over_deck = 4");
  }

  @Test
  void aBeamLowOverTheRoadLowersTheClearanceOfTheType() {
    var proposal = proposal(framed(12));

    // Of the type, and of the crossbeam itself.
    assertTrue(type(proposal).contains("\nclear_over_deck = 3"), type(proposal));
    assertTrue(type(proposal).contains("every = 8 clear_over_deck = 3"), type(proposal));
    assertTrue(proposal.summary().contains("clear_over_deck is 3, not 4"), proposal.summary());
  }

  @Test
  void aParapetHasASlot() {
    writes(piers(deck(ground())), "name = parapet");
  }

  @Test
  void aLineSteeperThanABridgeAllowsByItselfSaysWhatToWrite() {
    var site = ground();
    for (int x = 0; x <= 40; x++) {
      int y = 8 + (13 * x + 20) / 40;
      site.fill(box(x, y, -2, x, y, 2), "smooth_stone");
    }
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -1, x + 1, 7 + (13 * x + 20) / 40, 0), "stone_bricks");
    }

    says(site, "so a new bridge on it also writes max_grade = 13/40.");
  }

  @Test
  void aStaircaseThatRoundsDownNeedsALevelStartBeforeItsClimb() {
    var site = ground();
    for (int x = 0; x <= 40; x++) {
      site.fill(box(x, 8 + x / 3, -2, x, 8 + x / 3, 2), "smooth_stone");
    }
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -1, x + 1, 7 + x / 3, 0), "stone_bricks");
    }

    // The end heights alone used to give 13/40. That grade steps at station 2,
    // while the first step here is at station 3.
    String summary = proposal(site).summary();
    assertTrue(summary.contains("path = [[0, 8, 0], [1, 8, 0], [40, 21, 0]]"), summary);
    assertTrue(summary.contains("so a new bridge on it also writes max_grade = 13/39."), summary);
  }

  @Test
  void supportsInWaterSaySoBeforeABridgeIsDrawn() {
    var site = piers(deck(ground()));
    site.fill(box(0, 1, -8, 40, 3, -2), "water");

    says(site, "A new bridge on this line writes in_water = yes");
  }

  @Test
  void aDeckThatLeavesItsLineSaysWhichStretchIsRead() {
    var site = ground().fill(box(0, 8, -2, 30, 8, 2), "smooth_stone");
    site.fill(box(31, 8, -1, 40, 8, 3), "smooth_stone");
    for (int x : new int[] {9, 20}) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "stone_bricks");
    }

    says(site, "Only the stretch from (0, 8, 0) to (30, 8, 0) is read.");
  }

  @Test
  void anOddBlockOfTheDeckIsCounted() {
    var site = piers(deck(ground())).fill(box(20, 8, 0, 20, 8, 0), "polished_andesite");

    says(site, "Blocks of the deck that are not the one the section has at their place: 1,");
  }

  @Test
  void whatIsBuiltPastTheEndsIsCounted() {
    var site = piers(deck(ground()));
    site.fill(box(0, 8, -2, 4, 9, 2), "air");
    site.fill(box(0, 3, -7, 1, 4, -6), "polished_deepslate");

    says(site, "Built blocks past the ends of the bridge, so not copied:");
  }

  @Test
  void aBoxOfMoreBlocksThanAreReadStops() {
    var all = box(0, -64, 0, 511, 63, 255);

    var outcome = new SurveySite().bounded(all).surveyed(all).survey();

    assertTrue(
        outcome instanceof Stopped stopped
            && stopped.summary().contains("more than the 8000000 that are read"),
        outcome.toString());
  }

  @Test
  void aCancelledSurveyEndsWhileTheBoxIsRead() {
    // Cancelled when it is first asked and never again, so that only the first look can see it.
    var asked = new AtomicInteger();
    Job once =
        (Job)
            Proxy.newProxyInstance(
                Job.class.getClassLoader(),
                new Class<?>[] {Job.class},
                (proxy, method, arguments) -> asked.getAndIncrement() == 0);

    // A block that no registry has, at the corner that is read last, stops a survey that reads on.
    var site = deck(ground()).unknown("odd_block").fill(box(63, 64, 31, 63, 64, 31), "odd_block");

    var outcome = site.surveyed(box(-32, -64, -32, 63, 64, 31)).survey(once);

    assertTrue(
        outcome instanceof Stopped stopped && stopped.summary().contains("cancelled"),
        outcome.toString());
  }

  @Test
  void stoneThatHangsInTheAirIsSaidToBeTakenForGround() {
    var site = piers(deck(ground())).fill(box(20, 4, 4, 20, 4, 4), "stone");

    says(site, "stand over open air (1 of minecraft:stone");
  }
}
