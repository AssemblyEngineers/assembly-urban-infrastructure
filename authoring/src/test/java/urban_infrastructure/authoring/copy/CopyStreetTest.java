package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.junit.jupiter.api.Test;

/// A bridge with a paved street under it, and a tunnel for what such a street is not.
class CopyStreetTest {
  private static SurveySite bridge() {
    var site = new SurveySite().fill(box(0, -8, -16, 40, 0, 16), "stone");
    site.fill(box(0, 8, -2, 40, 8, 2), "smooth_stone");
    site.fill(box(0, 9, -2, 40, 9, -2), "stone_brick_wall");
    site.fill(box(0, 9, 2, 40, 9, 2), "stone_brick_wall");
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -2, x + 1, 7, -2), "stone_bricks");
      site.fill(box(x, 1, 2, x + 1, 7, 2), "stone_bricks");
    }
    return site;
  }

  private static SurveyProposal proposal(SurveySite site) {
    var outcome = site.surveyed(box(0, -8, -16, 40, 16, 16)).survey();
    assertTrue(
        outcome instanceof SurveyProposal,
        () -> outcome instanceof Stopped stopped ? stopped.summary() : outcome.toString());
    return (SurveyProposal) outcome;
  }

  @Test
  void aStreetAlongUnderABridgeIsNeitherATunnelNorTheDeck() {
    var site = bridge().fill(box(0, 1, -1, 40, 1, 1), "gray_concrete");

    String summary = proposal(site).summary();

    assertTrue(summary.contains("from (0, 8, 0) to (40, 8, 0)"), summary);
    assertFalse(summary.contains("Added,"), summary);
  }

  @Test
  void aStreetThatCrossesUnderABridgeIsNamedAndNotTakenIntoIt() {
    var site = bridge().fill(box(17, 1, -16, 22, 1, 16), "gray_concrete");

    var proposal = proposal(site);

    String summary = proposal.summary();
    assertTrue(summary.contains("198 of minecraft:gray_concrete"), summary);
    assertFalse(summary.contains("Added,"), summary);
    assertFalse(proposal.elements().getFirst().members().toString().contains("braces"), summary);
  }

  @Test
  void aBoreWithWallsOnBothSidesIsStillATunnel() {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 1, -4, 40, 1, 4), "smooth_stone");
    site.fill(box(0, 2, -4, 40, 6, -4), "stone_bricks");
    site.fill(box(0, 2, 4, 40, 6, 4), "stone_bricks");
    site.fill(box(0, 7, -4, 40, 7, 4), "stone_bricks");

    var outcome = site.surveyed(box(0, -8, -8, 40, 16, 8)).survey();

    var copy =
        org.junit.jupiter.api.Assertions.assertInstanceOf(
            SurveyProposal.class, outcome, outcome::toString);
    assertTrue(copy.summary().contains("tunnel type"), copy.summary());
  }
}
