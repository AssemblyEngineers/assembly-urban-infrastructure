package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.junit.jupiter.api.Test;

/// What stands on the road of a bridge that is surveyed.
class CopyRoadTest {
  private static SurveySite bridge() {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 8, -2, 40, 8, 2), "smooth_stone");
    site.fill(box(0, 9, -2, 40, 9, -2), "stone_brick_wall");
    site.fill(box(0, 9, 2, 40, 9, 2), "stone_brick_wall");
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "stone_bricks");
    }
    return site;
  }

  private static SurveyProposal proposal(SurveySite site) {
    var outcome = site.surveyed(box(0, -8, -8, 40, 16, 8)).survey();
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

  @Test
  void aCarOnTheRoadIsNamedAndTheDeckStaysWhereItIs() {
    for (int x : new int[] {0, 18, 36}) {
      var site = bridge().fill(box(x, 9, -1, x + 4, 10, 1), "iron_block");

      var proposal = proposal(site);

      String summary = proposal.summary();
      assertTrue(summary.contains("not copied: 30 (30 of minecraft:iron_block)"), summary);
      assertTrue(summary.contains("Deck 5 wide"), summary);
      assertFalse(summary.contains("clear_over_deck"), summary);
      assertFalse(summary.contains("Added,"), summary);
      assertFalse(type(proposal).contains("braces"), type(proposal));
    }
  }

  @Test
  void lampsInTheMiddleOfTheRoadLowerNoClearance() {
    var site = bridge();
    for (int x = 5; x <= 35; x += 10) {
      site.fill(box(x, 9, 0, x, 10, 0), "iron_bars");
      site.fill(box(x, 11, 0, x, 11, 0), "glowstone");
    }

    var proposal = proposal(site);

    assertFalse(type(proposal).contains("clear_over_deck"), type(proposal));
    assertFalse(proposal.summary().contains("clear_over_deck"), proposal.summary());
  }

  @Test
  void aDeckThatOnlyNaturalBlocksHoldStopsAndNamesThem() {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 8, -2, 40, 8, 2), "oak_planks");
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -1, x, 7, 1), "oak_log");
    }

    var outcome = site.surveyed(box(0, -8, -8, 40, 16, 8)).survey();

    String reason = ((Stopped) outcome).summary();
    assertTrue(reason.startsWith("Nothing holds this deck"), reason);
    assertTrue(reason.contains("42 of minecraft:oak_log"), reason);
  }

  @Test
  void aDeckThatOnlyItsBanksHoldKeepsAStationOnEach() {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 1, -8, 12, 5, 8), "stone").fill(box(31, 1, -8, 40, 5, 8), "stone");
    site.fill(box(0, 6, -2, 40, 6, 2), "smooth_stone");

    var outcome = site.surveyed(box(0, -8, -8, 40, 16, 8)).survey();

    var summary =
        outcome instanceof Stopped stopped
            ? stopped.summary()
            : ((SurveyProposal) outcome).summary();
    assertTrue(summary.contains("runs from (12, 6, 0) to (31, 6, 0)"), summary);
  }
}
