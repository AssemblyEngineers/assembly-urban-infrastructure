package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.assemblyengine.extension.api.space.Box;
import org.junit.jupiter.api.Test;

/// Blocks with a direction in a cornice, a cap and a shaft, on a bridge along x and along z.
class CopyDirectionTest {
  @Test
  void whatIsLaidAsWrittenKeepsItsStatesOnALineAlongX() {
    var proposal = proposal(true);
    String kit = kit(proposal);

    assertTrue(kit.contains("stone_brick_stairs[facing=south]"), kit);
    assertTrue(kit.contains("stone_brick_stairs\""), kit);
    assertTrue(kit.contains("polished_basalt[axis=z]"), kit);
    exact(proposal, "along x");
  }

  @Test
  void whatIsLaidAsWrittenKeepsItsStatesOnALineAlongZ() {
    var proposal = proposal(false);
    String kit = kit(proposal);

    assertTrue(kit.contains("stone_brick_stairs[facing=east]"), kit);
    assertTrue(kit.contains("stone_brick_stairs[facing=west]"), kit);
    assertTrue(kit.contains("polished_basalt[axis=x]"), kit);
    exact(proposal, "along z");
  }

  private static String kit(SurveyProposal proposal) {
    var data = proposal.files().getFirst().data().duplicate();
    return StandardCharsets.UTF_8.decode(data).toString();
  }

  private static void exact(SurveyProposal proposal, String line) {
    String summary = proposal.summary();
    assertTrue(summary.contains("right for a line that runs " + line), summary);
    assertFalse(summary.contains("Missing,"), summary);
    assertFalse(summary.contains("Different,"), summary);
    assertFalse(summary.contains("Added,"), summary);
  }

  /// The box of a run of blocks, by its stations along the bridge and its offsets across it.
  private static Box at(boolean alongX, int u, int toU, int y, int toY, int v, int toV) {
    return alongX ? box(u, y, v, toU, toY, toV) : box(v, y, u, toV, toY, toU);
  }

  private static SurveyProposal proposal(boolean alongX) {
    var site = new SurveySite().fill(at(alongX, 0, 30, -8, 0, -8, 8), "stone");
    site.fill(at(alongX, 0, 30, 8, 8, -2, 2), "smooth_stone");
    for (int side : new int[] {-2, 2}) {
      site.fill(at(alongX, 0, 30, 9, 9, side, side), "stone_brick_wall");
    }
    // The cornice on each side faces the deck.
    String left = alongX ? "south" : "east";
    String right = alongX ? "north" : "west";
    site.fill(at(alongX, 0, 30, 8, 8, -3, -3), "stone_brick_stairs", Map.of("facing", left));
    site.fill(at(alongX, 0, 30, 8, 8, 3, 3), "stone_brick_stairs", Map.of("facing", right));
    Map<String, String> across = Map.of("axis", alongX ? "z" : "x");
    for (int u : new int[] {10, 20}) {
      site.fill(at(alongX, u, u + 1, 7, 7, -2, 2), "polished_basalt", across);
      site.fill(at(alongX, u, u + 1, 1, 6, -1, 0), "stripped_spruce_log");
    }
    Box surveyed = at(alongX, 0, 30, -8, 16, -8, 8);
    var outcome = site.surveyed(surveyed).survey();
    assertTrue(
        outcome instanceof SurveyProposal,
        () -> outcome instanceof Stopped stopped ? stopped.summary() : outcome.toString());
    return (SurveyProposal) outcome;
  }
}
