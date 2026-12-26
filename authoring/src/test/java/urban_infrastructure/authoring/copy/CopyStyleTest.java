package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.nio.charset.StandardCharsets;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.junit.jupiter.api.Test;

class CopyStyleTest {
  private static SurveySite ground() {
    return new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
  }

  private static SurveySite bridge() {
    var site = ground().fill(box(0, 8, -2, 40, 8, 2), "smooth_stone");
    site.fill(box(0, 9, -2, 40, 9, -2), "stone_brick_wall");
    site.fill(box(0, 9, 2, 40, 9, 2), "stone_brick_wall");
    for (int x : new int[] {9, 19, 29}) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "stone_bricks");
    }
    return site;
  }

  private static String reason(SurveySite site) {
    return ((Stopped) site.survey()).summary();
  }

  @Test
  void aBridgeIsProposedAsAKitAndAType() {
    var proposal = (SurveyProposal) bridge().survey();

    var file = proposal.files().getFirst();
    String kit = StandardCharsets.UTF_8.decode(file.data().duplicate()).toString();
    var type = proposal.elements().getFirst();
    var members = type.members().stream().map(Edit::member).map(name -> name.text()).toList();
    assertEquals("kits/made.aekit", file.path());
    assertTrue(kit.contains("kit made {") && kit.contains("section deck_5 {"), kit);
    assertEquals("made", type.name().text());
    assertTrue(members.contains("supports"), members.toString());
    assertTrue(proposal.summary().contains("takes the type with width = 5"), proposal.summary());
  }

  @Test
  void aHigherSupportIsWrittenBeforeTheLowerOnes() {
    var site = bridge().fill(box(29, 1, -5, 30, 14, -4), "polished_deepslate");

    var proposal = (SurveyProposal) site.survey();

    String supports =
        proposal.elements().getFirst().members().stream()
            .filter(edit -> edit.member().text().equals("supports"))
            .findFirst()
            .orElseThrow()
            .text();
    int tower = supports.indexOf("part = tower");
    assertTrue(tower >= 0 && tower < supports.indexOf("part = pier"), supports);
  }

  @Test
  void aCrossheadBetweenLegsThatAreNotMirroredIsLaidAcrossTheLine() {
    var site = ground().fill(box(0, 8, -8, 40, 8, 8), "smooth_stone");
    for (int x : new int[] {9, 19, 29}) {
      site.fill(box(x, 1, -5, x + 1, 6, -4), "polished_deepslate");
      site.fill(box(x, 1, 2, x + 1, 6, 3), "polished_deepslate");
      site.fill(box(x, 6, -6, x + 1, 6, 6), "polished_deepslate");
    }
    site.surveyed(box(0, -8, -8, 40, 16, 8));

    var proposal = (SurveyProposal) site.survey();

    String braces =
        proposal.elements().getFirst().members().stream()
            .filter(edit -> edit.member().text().equals("braces"))
            .findFirst()
            .orElseThrow()
            .text();
    assertTrue(braces.contains("to_side = opposite"), braces);
  }

  @Test
  void aBoxWithOnlyGroundStops() {
    assertTrue(reason(ground()).startsWith("Nothing built stands in the box"));
  }

  @Test
  void aWallStopsAndSaysThatOnlyBridgesAreCopied() {
    var site = ground().fill(box(0, 1, 0, 30, 6, 1), "stone_bricks");

    assertTrue(reason(site).contains("looks like a wall"), reason(site));
  }

  @Test
  void aNameInUseStopsBeforeTheBoxIsRead() {
    assertTrue(reason(bridge().element("made")).contains("is taken"));
  }

  @Test
  void aBoxSaidToHoldATunnelStops() {
    assertTrue(reason(bridge().setting("kind", "tunnel")).contains("looks like a tunnel"));
  }
}
