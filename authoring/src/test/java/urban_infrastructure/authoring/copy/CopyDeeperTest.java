package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// A box that ends above the ground is read on down where what is built goes on through its floor.
class CopyDeeperTest {
  private static final String DEEPER = "goes on through the floor";
  private static final String CUT = "The floor of the box cuts what is built";

  /// A bridge on piers that go down to `foot`, over flat stone whose top is at `ground`.
  private static SurveySite bridge(long foot, long ground) {
    var site = new SurveySite().fill(box(0, -9, -8, 40, ground, 8), "stone");
    site.fill(box(0, 8, -2, 40, 8, 2), "smooth_stone");
    site.fill(box(0, 9, -2, 40, 9, -2), "stone_brick_wall");
    site.fill(box(0, 9, 2, 40, 9, 2), "stone_brick_wall");
    for (int x : new int[] {10, 20, 30}) {
      site.fill(box(x, foot, -1, x + 1, 7, 0), "stone_bricks");
    }
    return site;
  }

  private static SurveyProposal proposal(SurveySite site) {
    var outcome = site.survey();
    assertTrue(
        outcome instanceof SurveyProposal,
        () -> outcome instanceof Stopped stopped ? stopped.summary() : outcome.toString());
    return (SurveyProposal) outcome;
  }

  /// The kit and the type that a proposal would write.
  private static String written(SurveyProposal proposal) {
    var kit = StandardCharsets.UTF_8.decode(proposal.files().getFirst().data().duplicate());
    return kit
        + proposal.elements().getFirst().members().stream()
            .map(edit -> edit.member().text() + " = " + edit.text())
            .collect(Collectors.joining("\n"));
  }

  private static List<String> notes(SurveySite site) {
    return BoxReader.read(site.problem(), SurveySite.job()).notes();
  }

  private static boolean says(List<String> notes, String what) {
    return notes.stream().anyMatch(note -> note.contains(what));
  }

  @Test
  void aBoxThatEndsUnderTheDeckGivesWhatABoxDownToTheGroundGives() {
    // A road under the bridge that touches nothing of it comes in with the deeper box.
    var shallow = bridge(1, 0).fill(box(0, 1, 4, 40, 1, 8), "gray_concrete");
    var whole = bridge(1, 0).fill(box(0, 1, 4, 40, 1, 8), "gray_concrete");

    var read = proposal(shallow.surveyed(box(0, 4, -8, 40, 16, 8)));
    var drawn = proposal(whole.surveyed(box(0, -8, -8, 40, 16, 8)));

    assertEquals(written(drawn), written(read));
    String deeper =
        "What is built goes on through the floor of the box, so it was read 3 blocks deeper, down"
            + " to y = 1.";
    assertTrue(read.summary().contains(deeper), read.summary());
    assertEquals(drawn.summary(), read.summary().replace(deeper + "\n", ""));
  }

  @Test
  void twoBoxesAreEachReadOn() {
    var shallow = bridge(1, 0).surveyed(box(0, 4, -8, 19, 16, 8), box(20, 5, -8, 40, 16, 8));

    var read = proposal(shallow);
    var drawn = proposal(bridge(1, 0));

    assertEquals(written(drawn), written(read));
    assertTrue(
        read.summary()
            .contains(
                "goes on through the floor of 2 boxes, so they were read up to 4 blocks deeper,"
                    + " down to y = 1."),
        read.summary());
  }

  @Test
  void aCellThatTwoDeepenedBoxesHoldIsReadOnce() {
    // A track rail is counted each time it is read.
    var site = bridge(1, 0).fill(box(0, 2, 5, 0, 2, 5), "rail");
    site.surveyed(box(0, 4, -8, 40, 16, 8), box(0, 4, -8, 40, 16, 8));

    var notes = notes(site);

    assertTrue(says(notes, "Blocks of track rail left out: 1,"), notes.toString());
  }

  @Test
  void aCellThatADrawnBoxHoldsIsNotReadAgainByADeepenedOne() {
    var site = bridge(1, 0).fill(box(0, 2, 5, 0, 2, 5), "rail");
    // The second box lies under one end of the first, which the pier at the other end deepens.
    site.surveyed(box(0, 4, -8, 40, 16, 8), box(0, 1, -8, 19, 3, 8));

    var notes = notes(site);

    assertTrue(says(notes, "Blocks of track rail left out: 1,"), notes.toString());
  }

  @Test
  void whatAnotherBoxHoldsDeepensNothing() {
    // The second box holds the lower half of the piers, and the two together reach the ground.
    var site = bridge(1, 0).surveyed(box(0, 6, -8, 40, 16, 8), box(0, 1, -8, 40, 4, 8));

    var read = BoxReader.read(site.problem(), SurveySite.job());

    assertEquals(
        BoxReader.read(bridge(1, 0).problem(), SurveySite.job()).scene().built(),
        read.scene().built());
    assertTrue(read.floor().isEmpty(), read.notes().toString());
    assertTrue(
        says(read.notes(), "the floor of the box, so it was read 1 block deeper, down to y = 5."),
        read.notes().toString());
  }

  @Test
  void aPierInWaterIsReadDownToItsFoot() {
    var shallow = bridge(-3, -4).fill(box(0, -3, -8, 40, 0, -5), "water");
    var whole = bridge(-3, -4).fill(box(0, -3, -8, 40, 0, -5), "water");

    var read = proposal(shallow.surveyed(box(0, 4, -8, 40, 16, 8)));
    var drawn = proposal(whole.surveyed(box(0, -8, -8, 40, 16, 8)));

    assertEquals(written(drawn), written(read));
    assertTrue(read.summary().contains("7 blocks deeper, down to y = -3."), read.summary());
  }

  /// The bridge with its middle pier going on into the ground.
  private static SurveySite founded() {
    return bridge(1, 0).fill(box(20, -5, -1, 21, 0, 0), "stone_bricks");
  }

  @Test
  void theSitesBoundsEndTheReadingAndTheFloorIsStillSaidToCut() {
    var shallow = founded().bounded(box(-32, -1, -32, 63, 64, 31));
    var whole = founded().bounded(box(-32, -1, -32, 63, 64, 31));

    var read = proposal(shallow.surveyed(box(0, 4, -8, 40, 16, 8)));
    var drawn = proposal(whole.surveyed(box(0, -1, -8, 40, 16, 8)));

    assertEquals(written(drawn), written(read));
    assertTrue(read.summary().contains("5 blocks deeper, down to y = -1."), read.summary());
    assertTrue(read.summary().contains(CUT), read.summary());
  }

  @Test
  void theSnapshotsEndEndsTheReadingAndTheFloorIsStillSaidToCut() {
    // The snapshot lacks one corner of the box's area below y = -1.
    var missing = box(0, -64, 7, 3, -2, 8);
    var shallow = founded().without(missing).surveyed(box(0, 4, -8, 40, 16, 8));
    var whole = founded().without(missing).surveyed(box(0, -1, -8, 40, 16, 8));

    var read = proposal(shallow);

    assertEquals(written(proposal(whole)), written(read));
    assertTrue(read.summary().contains("5 blocks deeper, down to y = -1."), read.summary());
    assertTrue(read.summary().contains(CUT), read.summary());
  }

  @Test
  void whatIsBuiltUnderTheFloorAndTouchesNothingAboveItDeepensNothing() {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 8, -2, 40, 8, 2), "smooth_stone").fill(box(0, 2, 0, 40, 3, 0), "iron_block");
    site.surveyed(box(0, 5, -8, 40, 16, 8));

    var read = BoxReader.read(site.problem(), SurveySite.job());

    assertFalse(says(read.notes(), DEEPER), read.notes().toString());
    assertTrue(read.scene().built().keySet().stream().allMatch(at -> at.y() == 8));
  }

  @Test
  void aBoxIsNotDeepenedPastTheCellsThatAreRead() {
    // A million cells a layer and seven layers, so that one more is within the limit and no other.
    var site = new SurveySite().fill(box(0, 0, 0, 0, 9, 0), "stone_bricks");
    site.bounded(box(0, -8, 0, 999, 64, 999)).surveyed(box(0, 4, 0, 999, 10, 999));

    var read = BoxReader.read(site.problem(), SurveySite.job());

    assertEquals(new Position(0, 3, 0), read.scene().built().firstKey());
    assertTrue(says(read.notes(), "1 block deeper, down to y = 3."), read.notes().toString());
    assertTrue(says(read.notes(), CUT), read.notes().toString());
  }

  @Test
  void aBoxAlreadyAtTheCellsThatAreReadKeepsItsFloor() {
    var site = new SurveySite().fill(box(0, 0, 0, 0, 9, 0), "stone_bricks");
    site.bounded(box(0, -8, 0, 999, 64, 999)).surveyed(box(0, 4, 0, 999, 11, 999));

    var notes = notes(site);

    assertFalse(says(notes, DEEPER), notes.toString());
    assertTrue(says(notes, CUT), notes.toString());
  }
}
