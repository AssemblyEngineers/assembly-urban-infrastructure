package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.junit.jupiter.api.Test;

/// The published examples from assembly-site. Each file gives the survey box, then the occupied
/// runs of the finished plan as first x, last x, z, bottom, top and block. The terrace fixture
/// continues the lowest stone layer down three blocks so it bears the wall. The tunnel fixture
/// takes its ground from scripts/works-world.mjs, since the viewer omits hidden blocks.
final class CopyExamplesTest {
  private static SurveySite example(String name) throws IOException {
    var site = new SurveySite().bounded(box(-100, -64, -100, 250, 160, 250));
    try (var input = CopyExamplesTest.class.getResourceAsStream(name + ".txt");
        var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
      var bounds = reader.readLine().split(" ");
      site.surveyed(
          box(
              number(bounds, 0),
              number(bounds, 1),
              number(bounds, 2),
              number(bounds, 3),
              number(bounds, 4),
              number(bounds, 5)));
      String line;
      while ((line = reader.readLine()) != null) {
        var run = line.split(" ");
        int z = number(run, 2);
        site.fill(
            box(number(run, 0), number(run, 3), z, number(run, 1), number(run, 4), z), run[5]);
      }
    }
    return site;
  }

  private static int number(String[] fields, int index) {
    return Integer.parseInt(fields[index]);
  }

  @Test
  void theBoredTunnelRoofIsNoBridge() throws IOException {
    var site = example("infra-tunnel");
    var result = site.survey();

    var guessed = assertInstanceOf(SurveyProposal.class, result, result::toString);
    assertTrue(guessed.summary().contains("tunnel type"), guessed.summary());
    assertFalse(guessed.summary().contains("also holds a bridge"), guessed.summary());
    assertFalse(guessed.summary().contains("other portal"), guessed.summary());
    assertTrue(
        guessed.summary().contains("leaves out 22, draws 14 more and draws 7 in another state"),
        guessed.summary());

    assertTrue(guessed.summary().contains("Rings may sit elsewhere"), guessed.summary());
    assertTrue(
        guessed.summary().contains("Changed blocks include 7 of minecraft:stone_bricks"),
        guessed.summary());
    assertTrue(
        guessed.elements().getFirst().members().toString().contains("section = ring"),
        guessed.summary());
    var forced = site.setting("kind", "tunnel").survey();
    var tunnel = assertInstanceOf(SurveyProposal.class, forced, forced::toString);
    assertTrue(tunnel.summary().contains("path = [[28, 70, 12], [55, 70, 12]]"), tunnel.summary());
    org.junit.jupiter.api.Assertions.assertEquals(tunnel, guessed);
  }

  @Test
  void theCabinRoofIsNoBridge() throws IOException {
    var result = example("tools-earth-cabin").survey();

    var reason = assertInstanceOf(Stopped.class, result, result::toString).summary();
    assertTrue(reason.contains("enclosed building"), reason);
  }

  @Test
  void theTeahouseGetsAReasonAboutItsRoof() throws IOException {
    var result = example("path-4-teahouse").survey();

    var reason = assertInstanceOf(Stopped.class, result, result::toString).summary();
    assertTrue(reason.contains("roof"), reason);
  }

  @Test
  void theQuayGivesAPasteablePathAndNoBridgeSetting() throws IOException {
    var result = example("infra-quay").survey();

    var summary = assertInstanceOf(SurveyProposal.class, result, result::toString).summary();
    assertTrue(summary.contains("path = [["), summary);
    assertFalse(summary.contains("in_water"), summary);
    assertFalse(summary.contains("new bridge"), summary);
  }

  @Test
  void theTerraceWallTakesTheLongLeg() throws IOException {
    var result = example("infra-wall").survey();

    var copy = assertInstanceOf(SurveyProposal.class, result, result::toString);
    assertTrue(copy.summary().contains("Only the straight stretch"), copy.summary());
    assertTrue(copy.summary().contains("[20, 74, 86], [88, 74, 86]"), copy.summary());
    var fields = copy.elements().getFirst().members().toString();
    assertTrue(fields.contains("coping"), fields);
    assertTrue(fields.contains("thick") && fields.contains("2"), fields);
  }

  @Test
  void aWallAtTheCornerOfTheLakeBridgeIsNamed() {
    var site =
        new SurveySite()
            .bounded(box(60, 40, 40, 110, 100, 130))
            .surveyed(box(60, 40, 40, 110, 100, 130))
            .fill(box(60, 40, 40, 110, 60, 130), "stone")
            .fill(box(69, 70, 54, 75, 70, 116), "smooth_stone")
            .fill(box(76, 61, 117, 100, 71, 117), "stone_bricks");
    for (int z : List.of(54, 76, 98, 116)) {
      site.fill(box(71, 61, z, 73, 69, z), "stone_bricks");
    }

    var result = site.survey();

    var summary = assertInstanceOf(SurveyProposal.class, result, result::toString).summary();
    assertTrue(summary.contains("also holds a wall"), summary);
  }

  @Test
  void aCoveredBridgeStillSpansOpenAir() {
    var site =
        new SurveySite()
            .fill(box(0, -8, -8, 40, 0, 8), "stone")
            .fill(box(0, 8, -2, 40, 8, 2), "smooth_stone")
            .fill(box(0, 13, -2, 40, 13, 2), "oak_planks");
    for (int x : List.of(13, 26)) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "stone_bricks");
    }
    for (int z : List.of(-2, 2)) {
      site.fill(box(0, 9, z, 40, 9, z), "stone_brick_wall");
      for (int x = 0; x <= 40; x += 5) {
        site.fill(box(x, 10, z, x, 12, z), "oak_fence");
      }
    }

    var result = site.survey();

    var copy = assertInstanceOf(SurveyProposal.class, result, result::toString);
    assertTrue(copy.summary().contains("bridge type"), copy.summary());
  }

  @Test
  void aPoorFitInAnEnclosedSpaceNamesBothReadingsAndTheCount() {
    var block = Turned.read("minecraft:stone_bricks");
    var cell =
        new Cell(
            new At(0, 0, 0),
            block,
            block,
            new org.assemblyengine.extension.api.space.Position(0, 0, 0),
            true);
    var comparison =
        new BridgeComparison(
            100,
            java.util.Collections.nCopies(10, cell),
            List.of(),
            java.util.Collections.nCopies(6, cell),
            List.of(),
            Map.of());

    var failure =
        assertThrows(
            Unreadable.class,
            () ->
                BridgeEvidence.requireFit(
                    comparison, box(0, 0, 0, 30, 20, 10), " The floor cuts a support."));

    assertTrue(failure.getMessage().contains("84 of 100"), failure.getMessage());
    assertTrue(failure.getMessage().contains("kind = bridge"), failure.getMessage());
    assertTrue(failure.getMessage().contains("The floor cuts a support."), failure.getMessage());
  }

  @Test
  void aFootingBelowTheBoxCannotBeASeparateWall() {
    var site =
        new SurveySite()
            .surveyed(box(-5, 6, -5, 42, 12, 16))
            .fill(box(-5, -8, -5, 42, 0, 16), "stone")
            .fill(box(0, 8, -2, 40, 8, 2), "smooth_stone")
            .fill(box(0, 1, 0, 0, 7, 2), "stone_bricks")
            .fill(box(-1, 1, 2, -1, 4, 15), "stone_bricks");

    var result = site.survey();

    var summary =
        result instanceof SurveyProposal copy ? copy.summary() : ((Stopped) result).summary();
    assertFalse(summary.contains("also holds a wall"), summary);
  }

  @Test
  void distantRidgesDoNotEncloseTheSpan() {
    var site =
        new SurveySite()
            .fill(box(0, -8, -8, 40, 0, 8), "stone")
            .fill(box(0, 8, -2, 40, 8, 2), "smooth_stone");
    for (int x : List.of(0, 13, 26, 39)) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "stone_bricks");
    }
    for (int z : List.of(-7, 7)) {
      site.fill(box(0, 1, z, 40, 7, z), "stone");
    }

    var guessed = site.survey();

    assertInstanceOf(SurveyProposal.class, guessed, guessed::toString);
    org.junit.jupiter.api.Assertions.assertEquals(site.setting("kind", "bridge").survey(), guessed);
  }

  @Test
  void aStopAtAnEnclosedRoofGivesTheFloorHintOnce() throws IOException {
    var site =
        example("tools-earth-cabin")
            .fill(box(32, 67, 138, 32, 68, 138), "cobblestone")
            .bounded(box(0, 69, 120, 60, 100, 160))
            .surveyed(box(30, 69, 136, 42, 85, 148));

    var result = site.survey();

    var reason = assertInstanceOf(Stopped.class, result, result::toString).summary();
    assertTrue(reason.contains("enclosed building"), reason);
    assertTrue(reason.contains("The floor of the box cuts"), reason);
    org.junit.jupiter.api.Assertions.assertEquals(
        reason.indexOf("The floor of the box cuts"),
        reason.lastIndexOf("The floor of the box cuts"),
        reason);
  }
}
