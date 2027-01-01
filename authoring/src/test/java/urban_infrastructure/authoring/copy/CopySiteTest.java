package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// What the site and the ground say of a copied bridge: water, paving, blocks that hold data, sand,
/// and what a stop tells.
class CopySiteTest {
  private static SurveySite ground() {
    return new SurveySite().fill(box(-4, -4, -10, 44, 0, 10), "stone");
  }

  /// A deck 5 wide at a height, with a parapet, on piers that reach the ground.
  private static SurveySite bridge(SurveySite site, int deck, int... piers) {
    site.fill(box(0, deck, -2, 40, deck, 2), "smooth_stone");
    site.fill(box(0, deck + 1, -2, 40, deck + 1, -2), "stone_brick_wall");
    site.fill(box(0, deck + 1, 2, 40, deck + 1, 2), "stone_brick_wall");
    for (int x : piers.length == 0 ? new int[] {13, 26} : piers) {
      site.fill(box(x, 1, -1, x + 1, deck - 1, 0), "stone_bricks");
    }
    return site.surveyed(box(0, -4, -10, 40, deck + 6, 10));
  }

  private static String summary(SurveySite site) {
    var outcome = site.survey();
    return outcome instanceof SurveyProposal proposal
        ? proposal.summary()
        : ((Stopped) outcome).summary();
  }

  private static String supports(SurveyProposal proposal) {
    return proposal.elements().getFirst().members().stream()
        .filter(edit -> edit.member().text().equals("supports"))
        .findFirst()
        .orElseThrow()
        .text();
  }

  private static String kit(SurveyProposal proposal) {
    return StandardCharsets.UTF_8.decode(proposal.files().getFirst().data().duplicate()).toString();
  }

  @Test
  void girdersUnderTheEdgesOfADeckWithLampsOnItsParapetAreSurveyed() {
    var site = new SurveySite().fill(box(-4, -4, -10, 51, 0, 10), "stone");
    site.fill(box(0, 16, -1, 47, 16, 1), "stone_bricks");
    for (int z : new int[] {-2, 2}) {
      site.fill(box(0, 16, z, 47, 16, z), "polished_andesite");
      site.fill(box(0, 17, z, 47, 17, z), "stone_brick_wall");
      site.fill(box(1, 14, z, 46, 15, z), "polished_andesite");
      for (int x : new int[] {5, 17, 29, 41}) {
        site.fill(box(x, 18, z, x, 18, z), "oak_fence");
        site.fill(box(x, 19, z, x, 19, z), "glowstone");
      }
    }
    site.fill(box(0, 1, -2, 0, 15, 2), "stone_bricks");
    site.fill(box(47, 1, -2, 47, 15, 2), "stone_bricks");
    for (int x : new int[] {11, 23, 35}) {
      site.fill(box(x, 1, -2, x + 1, 13, 2), "polished_deepslate");
    }
    site.surveyed(box(0, -4, -10, 47, 22, 10));

    assertTrue(site.survey() instanceof SurveyProposal, summary(site));
  }

  @Test
  void theWidthNamedIsThatOfTheSectionWhereTheWallsUnderTheEndsAreWider() {
    var site = ground().fill(box(0, 8, -1, 12, 8, 1), "smooth_stone");
    for (int x : new int[] {0, 10}) {
      site.fill(box(x, 1, -2, x + 2, 7, 2), "stone_bricks");
    }
    site.fill(box(6, 7, -2, 6, 7, 2), "polished_andesite");
    site.fill(box(6, 1, -1, 6, 6, -1), "polished_andesite");
    site.fill(box(6, 1, 1, 6, 6, 1), "polished_andesite");

    String said = summary(site.surveyed(box(0, -4, -10, 12, 14, 10)));

    assertTrue(said.contains("takes the type with width = 3 and the kit."), said);
  }

  @Test
  void aDeckLowOverWaterNamesTheSettingThatTheSiteNeeds() {
    var site = bridge(ground(), 5).fill(box(13, 1, -10, 17, 2, 10), "water");

    String said = summary(site);

    assertTrue(
        said.contains(
            "The lowest block is 2 over the water, and this assembly keeps 6 clear: write"
                + " clear_over_water = 2 in settings urban_infrastructure, which holds for the whole"
                + " assembly."),
        said);
    assertFalse(summary(site.clearance("clear_over_water", 2)).contains("over the water"));
  }

  @Test
  void aTieBeamUnderWaterIsNamedAsNotSolvable() {
    var site = ground();
    site.fill(box(0, 12, -2, 40, 12, 2), "smooth_stone");
    for (int x : new int[] {13, 27}) {
      site.fill(box(x, 1, -2, x, 11, -2), "stone_bricks");
      site.fill(box(x, 1, 2, x, 11, 2), "stone_bricks");
      site.fill(box(x, 2, -1, x, 2, 1), "polished_andesite");
      site.fill(box(x, 11, -1, x, 11, 1), "polished_andesite");
    }
    for (int x = 0; x <= 40; x++) {
      for (int z = -10; z <= 10; z++) {
        for (int y = 1; y <= 3; y++) {
          boolean built = (x == 13 || x == 27) && (Math.abs(z) == 2 || y == 2 && Math.abs(z) < 2);
          if (!built) {
            site.fill(box(x, y, z, x, y, z), "water");
          }
        }
      }
    }

    String said = summary(site.surveyed(box(0, -4, -10, 40, 18, 10)));

    assertTrue(said.contains("stand in water and are of no leg, footing or abutment: 6 ("), said);
    assertTrue(said.contains("cannot be solved with this type"), said);
  }

  @Test
  void pavingUnderTheBridgeAndTheOldBridgeHaveToGo() {
    var site = bridge(ground(), 8).fill(box(22, 1, -10, 26, 1, 10), "gray_concrete");

    String said = summary(site);

    assertTrue(said.contains("has to go, or be named in crosses."), said);
    assertTrue(
        said.contains("The bridge that was read has to go before a new one is solved on its line."),
        said);
    assertFalse(said.contains("write clear_over_road"), said);
  }

  @Test
  void aStreetCloseUnderTheDeckNamesTheRoadSettingToo() {
    var site = bridge(ground(), 5).fill(box(22, 1, -10, 26, 1, 10), "gray_concrete");

    String said = summary(site);

    assertTrue(
        said.contains(
            "Named there, it has 3 clear blocks over it, and this assembly keeps 4 over a road: write"
                + " clear_over_road = 3 in settings urban_infrastructure"),
        said);
  }

  @Test
  void aFootingThatTheTypeDrawsAgainIsNotCalledPaving() {
    var site = new SurveySite().fill(box(-4, -4, -12, 44, 0, 12), "stone");
    site.fill(box(0, 8, -2, 40, 8, 2), "smooth_stone");
    for (int z : new int[] {-6, 2}) {
      site.fill(box(0, 2, z, 9, 12, z + 4), "polished_andesite");
      site.fill(box(31, 2, z, 40, 12, z + 4), "polished_andesite");
    }
    for (int z : new int[] {-7, 2}) {
      site.fill(box(0, 1, z, 12, 1, z + 5), "cobblestone");
      site.fill(box(28, 1, z, 40, 1, z + 5), "cobblestone");
    }
    for (int z : new int[] {-8, 2}) {
      site.fill(box(10, 2, z, 12, 2, z + 6), "cobblestone");
      site.fill(box(28, 2, z, 30, 2, z + 6), "cobblestone");
    }

    String said = summary(site.surveyed(box(0, -4, -12, 40, 18, 12)));

    assertFalse(said.contains("taken for no part of the bridge"), said);
    assertFalse(said.contains("The paving under the bridge stays"), said);
  }

  @Test
  void blocksThatCanHoldDataAreNamedAndNeverInTheKit() {
    var site = bridge(ground(), 8);
    site.fill(box(5, 10, -2, 5, 10, -2), "oak_sign");
    site.fill(box(15, 10, 2, 15, 10, 2), "chest");
    site.fill(box(25, 10, 2, 25, 10, 2), "gear_box");
    site.holding(new Position(25, 10, 2));

    var proposal = (SurveyProposal) site.survey();

    assertTrue(
        proposal
            .summary()
            .contains(
                "Blocks that can hold data, which no bridge can place, so not copied: 3 (1 of"
                    + " minecraft:chest, 1 of minecraft:gear_box, 1 of minecraft:oak_sign)"),
        proposal.summary());
    String kit = kit(proposal);
    assertFalse(kit.contains("oak_sign") || kit.contains("chest") || kit.contains("gear_box"), kit);
  }

  @Test
  void aDeckOfBarrelsInTheMiddleStopsWithThemAsTheReason() {
    var site = bridge(ground(), 8).fill(box(0, 8, 0, 40, 8, 0), "barrel");

    String said = summary(site);

    assertTrue(said.startsWith("The deck has holes where blocks that can hold data stand"), said);
    assertFalse(said.contains("Blocks that can hold data are not read"), said);
  }

  @Test
  void aStopOfTheReadingNamesTheBlocksThatWereNotRead() {
    var site = new SurveySite().fill(box(0, -8, -20, 40, 0, 20), "stone");
    for (int z = -16; z <= 16; z++) {
      site.fill(box(0, 8, z, 40, 8, z), "block_" + (z + 16) % 27);
    }
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -16, x + 1, 7, 16), "stone_bricks");
    }
    site.fill(box(5, 9, 0, 5, 9, 0), "oak_sign").surveyed(box(0, -8, -20, 40, 16, 20));

    String said = summary(site);

    assertTrue(said.contains("more than 26 kinds"), said);
    assertTrue(said.contains("Blocks that can hold data are not read"), said);
  }

  @Test
  void theBlocksThatCanHoldDataAreThoseThatASolveRefuses() throws ReflectiveOperationException {
    var field =
        Class.forName("earthworks.authoring.VanillaTraits").getDeclaredField("BLOCK_ENTITY");
    field.setAccessible(true);
    var refused = new TreeSet<String>();
    ((Set<?>) field.get(null)).forEach(name -> refused.add("minecraft:" + name));

    assertEquals(refused, new TreeSet<>(DataBlocks.all()));
  }

  @Test
  void aBridgeOnSandIsDrawnDownToWhereASolveWouldBear() {
    var site = bridge(ground(), 12);
    site.fill(box(-4, 1, -10, 44, 3, 10), "sand");
    for (int x : new int[] {13, 26}) {
      site.fill(box(x, 1, -1, x + 1, 3, 0), "sand");
      site.fill(box(x, 4, -1, x + 1, 11, 0), "stone_bricks");
    }

    String said = summary(site);

    assertTrue(said.contains("Added, blocks that the type draws where none was found: 24"), said);
  }

  @Test
  void aBlockThatTheSiteAddsToTheNaturalOnesIsRockAsASolveTakesIt() {
    var site = new SurveySite().fill(box(-4, -4, -10, 44, 0, 10), "gear_rock");
    site.extraNatural("gear_rock");

    var proposal = (SurveyProposal) bridge(site, 8).survey();

    assertFalse(supports(proposal).contains("bearing = ground"), supports(proposal));
  }

  @Test
  void aCapOverBracedLegsIsWrittenWithoutARise() {
    var site = ground().fill(box(0, 16, -3, 40, 16, 3), "smooth_stone");
    for (int x : new int[] {13, 27}) {
      site.fill(box(x, 15, -3, x, 15, 3), "polished_andesite");
      site.fill(box(x, 1, -3, x, 14, -3), "stone_bricks");
      site.fill(box(x, 1, 3, x, 14, 3), "stone_bricks");
      for (int i = 0; i <= 6; i++) {
        site.fill(box(x, 13 - i, -3 + i, x, 14 - i, -3 + i), "polished_andesite");
        site.fill(box(x, 13 - i, 3 - i, x, 14 - i, 3 - i), "polished_andesite");
      }
    }
    site.surveyed(box(0, -4, -10, 40, 22, 10));

    var outcome = site.survey();

    assertTrue(outcome instanceof SurveyProposal, summary(site));
    String supports = supports((SurveyProposal) outcome);
    assertTrue(supports.contains("cap = "), supports);
    assertFalse(
        supports
            .lines()
            .anyMatch(record -> record.contains("cap = ") && record.contains("rise = ")),
        supports);
  }

  @Test
  void naturalBlocksThatLieOnTheBridgeAreNamed() {
    var site = bridge(ground(), 8);
    site.fill(box(0, 9, -1, 40, 9, 1), "gravel");
    site.fill(box(0, 10, -2, 40, 10, -2), "oak_leaves");

    String said = summary(site);

    assertTrue(
        said.contains(
            "Natural blocks that lie on the bridge, taken for ground, so not copied: 164 (123 of"
                + " minecraft:gravel, 41 of minecraft:oak_leaves)"),
        said);
  }

  @Test
  void aBoxWhoseFloorCutsTheSupportsSaysSoInAStopToo() {
    var site = bridge(ground(), 8).bounded(box(-32, 5, -32, 63, 64, 31));
    site.surveyed(box(0, 5, -10, 40, 14, 10));

    String said = summary(site);

    assertTrue(said.contains("The floor of the box cuts what is built, at "), said);
  }

  @Test
  void theAdviceForABridgeTakenForAWallFindsTheBridge() {
    // An embankment of 400 blocks leads to a bridge of 41, which is too little of it to count.
    var site = new SurveySite().fill(box(0, -8, -8, 440, 0, 8), "stone");
    site.fill(box(0, 1, -2, 399, 7, 2), "stone_bricks");
    site.fill(box(0, 8, -2, 440, 8, 2), "smooth_stone");
    for (int x : new int[] {409, 419, 429}) {
      site.fill(box(x, 1, -1, x + 1, 7, 0), "stone_bricks");
    }
    site.bounded(box(-32, -64, -32, 479, 64, 31)).surveyed(box(0, -8, -8, 440, 16, 8));

    var stopped = (Stopped) site.survey();

    assertTrue(stopped.summary().contains("looks like a wall"), stopped.summary());
    assertTrue(
        stopped
            .summary()
            .endsWith(
                "If you meant a bridge, draw the box around it alone, with its deck and its"
                    + " supports."),
        stopped.summary());
    site.surveyed(box(400, -8, -8, 440, 16, 8));
    assertTrue(site.survey() instanceof SurveyProposal, summary(site));
  }

  @Test
  void aStopThatAPersonCannotActOnSaysWhatToDo() {
    var site = bridge(ground(), 8, 7, 32).fill(box(17, 1, -5, 23, 1, 5), "gray_concrete");
    site.surveyed(box(0, -4, -5, 40, 14, 5));

    String said = summary(site);

    assertTrue(said.contains("nothing_floats"), said);
    assertTrue(
        said.contains(
            "Copy style can't read this part. Take it out of the box, or draw it by hand"),
        said);
  }
}
