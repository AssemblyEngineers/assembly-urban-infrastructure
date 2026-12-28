package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.authoring.BridgeTrial;

/// A bridge with two parapets, an independent girder and two supports.
class CopyEdgeTest {
  private static SurveySite bridge() {
    var site = new SurveySite().fill(box(0, -8, -8, 37, 0, 8), "stone");
    site.fill(box(0, 8, -4, 37, 8, 4), "smooth_stone");
    site.fill(box(0, 9, -4, 37, 9, -4), "stone_brick_wall");
    site.fill(box(0, 9, 4, 37, 9, 4), "stone_brick_wall");
    site.fill(box(0, 7, 3, 37, 7, 3), "polished_andesite");
    for (int x : new int[] {10, 27}) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "stone_bricks");
    }
    return site.surveyed(box(0, -8, -8, 37, 16, 8));
  }

  private static SurveyProposal copy(SurveySite site) {
    return assertInstanceOf(SurveyProposal.class, site.survey());
  }

  private static String kit(SurveyProposal proposal) {
    return StandardCharsets.UTF_8.decode(proposal.files().getFirst().data().duplicate()).toString();
  }

  /// Build the surveyed type and kit on the same flat ground as the original.
  private static BridgeTrial.Result trial(SurveySite site) {
    var scene = BoxReader.read(site.problem(), SurveySite.job()).scene();
    var shape = Shape.of(scene, () -> {});
    var text = BridgeProposal.write(shape, "made", scene.usual());
    var result =
        BridgeTrial.run(
            new BridgeTrial.Proposal(
                new Name("made"),
                text.type(),
                text.trial(),
                new Name("deck_" + shape.deck().width()),
                shape.length(),
                8,
                8,
                new BridgeTrial.Terrain() {
                  @Override
                  public Optional<String> ground(Position at) {
                    return at.y() <= 0 ? Optional.of("minecraft:stone") : Optional.empty();
                  }

                  @Override
                  public boolean rock(String block) {
                    return true;
                  }
                }));
    assertEquals(Optional.empty(), result.reason());
    return result;
  }

  private static String member(SurveyProposal proposal, String name) {
    return proposal.elements().getFirst().members().stream()
        .filter(edit -> edit.member().text().equals(name))
        .findFirst()
        .orElseThrow()
        .text();
  }

  @Test
  void aParapetThatStepsInTwiceGivesTheSameTypeAndKitAsAStraightOne() {
    var site = bridge().fill(box(0, 9, -4, 8, 9, -4), "air");
    site.fill(box(1, 9, -3, 8, 9, -3), "stone_brick_wall");
    site.fill(box(0, 9, -2, 0, 9, -2), "stone_brick_wall");

    var straight = copy(bridge());
    var stepped = copy(site);

    assertEquals(straight.elements(), stepped.elements());
    assertEquals(kit(straight), kit(stepped));
    assertEquals(trial(bridge()).cells(), trial(site).cells());
    String summary = stepped.summary();
    assertTrue(
        summary.contains(
            "Missing, found blocks that the type does not draw, also those named below: 9"),
        summary);
    assertTrue(
        summary.contains("Added, blocks that the type draws where none was found: 9"), summary);
    assertEquals(
        List.of("The parapet steps inward at stations 0 to 8. The copy runs the edge straight."),
        summary.lines().filter(line -> line.contains("steps inward")).toList());
    assertFalse(straight.summary().contains("steps inward"), straight.summary());
  }

  @Test
  void aRightParapetCanStepIntoTheMiddleOfANarrowDeck() {
    var control = new SurveySite().fill(box(0, -8, -8, 39, 0, 8), "stone");
    control.fill(box(0, 8, -2, 39, 8, 2), "smooth_stone");
    control.fill(box(0, 9, 2, 39, 9, 2), "stone_brick_wall");
    for (int x : new int[] {8, 30}) {
      control.fill(box(x, 1, -1, x + 1, 7, 0), "stone_bricks");
    }
    control.surveyed(box(0, -8, -8, 39, 16, 8));
    var straight = copy(control);
    var cells = trial(control).cells();
    control.fill(box(31, 9, 2, 39, 9, 2), "air");
    control.fill(box(31, 9, 0, 39, 9, 0), "stone_brick_wall");

    var stepped = copy(control);

    assertEquals(straight.elements(), stepped.elements());
    assertEquals(kit(straight), kit(stepped));
    assertEquals(cells, trial(control).cells());
    assertTrue(stepped.summary().contains("steps inward at stations 31 to 39."), stepped.summary());
  }

  @Test
  void regularStepsDoNotSetTheRepeatOfTheStraightenedSection() {
    var site = bridge();
    for (int x = 1; x <= 37; x += 5) {
      site.fill(box(x, 9, -4, x, 9, -4), "air");
      site.fill(box(x, 9, -3, x, 9, -3), "stone_brick_wall");
    }

    var stepped = copy(site);

    assertEquals(kit(copy(bridge())), kit(stepped));
    assertTrue(stepped.summary().contains("section repeating every 1"), stepped.summary());
    assertTrue(stepped.summary().contains("Missing,"), stepped.summary());
    assertTrue(stepped.summary().contains("Added,"), stepped.summary());
  }

  @Test
  void oneOverlapKeepsTheWholeRowEvenWhereTheEdgeIsEmpty() {
    var site = bridge().fill(box(0, 9, 4, 7, 9, 4), "air");
    site.fill(box(1, 9, 3, 8, 9, 3), "stone_brick_wall");

    var proposal = copy(site);

    String summary = proposal.summary();
    assertFalse(summary.contains("steps inward"), summary);
    assertFalse(summary.contains("Missing,"), summary);
    assertEquals("0", member(proposal, "clear_over_deck"));
    String guides = member(proposal, "guides");
    assertTrue(guides.contains("side = right across = -1 from = 1/37 to = 8/37 up = 1"), guides);
  }

  @Test
  void anOverlapOutsideTheGuidesStretchStillKeepsTheRow() {
    var site = bridge().fill(box(1, 9, -4, 8, 9, -4), "air");
    site.fill(box(1, 9, -3, 8, 9, -3), "stone_brick_wall");
    site.fill(box(20, 9, -3, 20, 9, -3), "oak_fence");

    var proposal = copy(site);

    assertFalse(proposal.summary().contains("steps inward"), proposal.summary());
    String guides = member(proposal, "guides");
    assertTrue(guides.contains("side = left across = -1 from = 1/37 to = 8/37 up = 1"), guides);
  }

  @Test
  void anIndependentGuideOverTheRoadStillLowersTheClearance() {
    var site = bridge().fill(box(0, 9, -4, 8, 9, -4), "air");
    site.fill(box(1, 9, -3, 8, 9, -3), "stone_brick_wall");
    site.fill(box(0, 9, -2, 0, 9, -2), "stone_brick_wall");
    for (int z : new int[] {-5, 5}) {
      site.fill(box(0, 7, z, 37, 7, z), "polished_deepslate");
      site.fill(box(0, 12, z, 37, 12, z), "polished_deepslate");
      for (int x = 0; x <= 37; x += 8) {
        site.fill(box(x, 7, z, x, 12, z), "polished_deepslate");
      }
    }
    for (int x = 0; x <= 37; x += 8) {
      site.fill(box(x, 12, -4, x, 12, 4), "polished_andesite");
    }

    var proposal = copy(site);

    assertEquals("3", member(proposal, "clear_over_deck"));
    assertTrue(proposal.summary().contains("steps inward at stations 0 to 8."), proposal.summary());
  }

  @Test
  void twoRowsInOnTheRightCanStepAtSeparateStations() {
    var site = bridge().fill(box(3, 9, 4, 3, 9, 4), "air");
    site.fill(box(11, 9, 4, 11, 9, 4), "air");
    site.fill(box(3, 9, 2, 3, 9, 2), "stone_brick_wall");
    site.fill(box(11, 9, 2, 11, 9, 2), "stone_brick_wall");

    var proposal = copy(site);

    assertTrue(proposal.summary().contains("steps inward at stations 3, 11."), proposal.summary());
    assertEquals(copy(bridge()).elements(), proposal.elements());
  }
}
