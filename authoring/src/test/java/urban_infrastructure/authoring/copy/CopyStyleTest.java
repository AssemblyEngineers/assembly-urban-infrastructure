package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.Stop;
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
    // 10 and 11 apart: no spacing gives them, so the lines across stay braces.
    for (int x : new int[] {9, 19, 30}) {
      site.fill(box(x, 1, -5, x + 1, 7, -4), "polished_deepslate");
      site.fill(box(x, 1, 2, x + 1, 7, 3), "polished_deepslate");
      site.fill(box(x, 7, -6, x + 1, 7, 6), "polished_deepslate");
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
  void eachBlockThatNoKitCanHoldStopsWithItsNameAndPlace() {
    var site = bridge().fill(box(0, 9, -2, 40, 9, -2), "mossy_stairs").undescribed("mossy_stairs");
    site.fill(box(0, 9, 2, 40, 9, 2), "brick_stairs").undescribed("brick_stairs");

    var stopped = (Stopped) site.survey();

    assertEquals(
        List.of(box(0, 9, 2, 0, 9, 2), box(0, 9, -2, 0, 9, -2)),
        stopped.stops().stream().map(Stop::box).toList());
    assertTrue(
        stopped
            .stops()
            .getFirst()
            .reason()
            .startsWith("A kit of this world cannot hold the block minecraft:brick_stairs at"),
        stopped.summary());
    assertTrue(stopped.summary().contains("minecraft:mossy_stairs"), stopped.summary());
  }

  @Test
  void aBlockThatNoPackDescribesAndThatTheKitLeavesOutStopsNothing() {
    var site = bridge().fill(box(3, 12, 0, 3, 12, 0), "mossy_stairs").undescribed("mossy_stairs");

    assertTrue(site.survey() instanceof SurveyProposal);
  }

  @Test
  void aBoxWithOnlyGroundStops() {
    assertTrue(reason(ground()).startsWith("Nothing built stands in the box"));
  }

  @Test
  void anAlternatingRowWithNoCommonColumnStopsAtTheUnreadableDeck() {
    var site = ground().surveyed(box(0, -8, -8, 39, 16, 8));
    for (int x = 0; x < 40; x++) {
      int z = x % 2;
      site.fill(box(x, 8, z, x, 8, z), "smooth_stone");
    }

    var stopped = (Stopped) site.survey();

    assertTrue(stopped.summary().contains("deck_is_continuous"), stopped.summary());
    assertEquals(List.of(box(0, 8, 0, 38, 8, 0)), stopped.stops().stream().map(Stop::box).toList());
  }

  @Test
  void aWallGivesAWallType() {
    var site = ground().fill(box(0, 1, 0, 30, 6, 1), "stone_bricks");

    var proposal = (SurveyProposal) site.survey();
    assertTrue(proposal.summary().contains("wall type"), proposal.summary());
  }

  @Test
  void anEvenDeckIsDrawnByItsSection() {
    var site = ground().fill(box(0, 8, -2, 40, 8, 1), "smooth_stone");
    for (int x : new int[] {9, 19, 29}) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "stone_bricks");
    }

    var proposal = (SurveyProposal) site.survey();

    assertTrue(proposal.summary().contains("with section = deck_4 and"), proposal.summary());
  }

  @Test
  void aDeckWiderThanABridgeCanBeStops() {
    var site = new SurveySite().fill(box(0, -8, -20, 40, 0, 20), "stone");
    site.fill(box(0, 8, -17, 40, 8, 17), "smooth_stone");
    for (int x : new int[] {9, 19, 29}) {
      site.fill(box(x, 1, -16, x + 1, 7, 16), "stone_bricks");
    }
    site.surveyed(box(0, -8, -20, 40, 16, 20));

    assertTrue(reason(site).contains("at most 33"), reason(site));
  }

  @Test
  void aSupportLongerThanATypeCanSayStops() {
    var site = new SurveySite().fill(box(-32, -8, -8, 63, 0, 8), "stone");
    site.fill(box(-32, 8, -2, 63, 8, 2), "smooth_stone");
    site.fill(box(-22, 1, -1, 49, 7, 0), "stone_bricks");
    site.surveyed(box(-32, -8, -8, 63, 16, 8));

    assertTrue(reason(site).contains("can be built"), reason(site));
    assertTrue(reason(site).contains("long"), reason(site));
  }

  @Test
  void aBoxThatCutsWhatIsBuiltSaysSo() {
    var site = bridge().surveyed(box(0, -8, -8, 30, 16, 8));

    String summary = ((SurveyProposal) site.survey()).summary();

    assertTrue(summary.contains("The box cuts what is built"), summary);
  }

  @Test
  void aNameInUseStopsBeforeTheBoxIsRead() {
    assertTrue(reason(bridge().element("made")).contains("is taken"));
  }

  @Test
  void aDeckOfMoreKindsOfBlockThanAKitHasLettersStops() {
    var site = new SurveySite().fill(box(0, -8, -20, 40, 0, 20), "stone");
    for (int z = -16; z <= 16; z++) {
      site.fill(box(0, 8, z, 40, 8, z), "block_" + (z + 16) % 27);
    }
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -16, x + 1, 7, 16), "stone_bricks");
    }
    site.surveyed(box(0, -8, -20, 40, 16, 20));

    assertTrue(reason(site).contains("more than 26 kinds"), reason(site));
  }

  @Test
  void aBoxSaidToHoldATunnelStops() {
    assertTrue(reason(bridge().setting("kind", "tunnel")).contains("looks like a tunnel"));
  }
}
