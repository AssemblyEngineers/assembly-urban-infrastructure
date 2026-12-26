package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.authoring.BridgeTrial;

/// The legs of a bent stay together on the bridges that are built from its copy.
class CopyBentTest {
  /// Bents 12 apart from station 5, which no even spacing does, with a leg to each side of the line
  /// and a haunch beside the left one only.
  private static SurveySite bents() {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 8, -4, 40, 8, 4), "smooth_stone");
    for (int x : new int[] {5, 17, 29}) {
      site.fill(box(x, 1, -3, x + 1, 7, -2), "stone_bricks");
      site.fill(box(x, 1, 2, x + 1, 7, 2), "stone_bricks");
      site.fill(box(x, 7, -1, x + 1, 7, -1), "polished_andesite");
    }
    return site.surveyed(box(0, -8, -8, 40, 16, 8));
  }

  /// The proposed type and kit solved on a line over flat ground, `length` being its last station.
  private static BridgeTrial.Result bridge(int length) {
    var scene = BoxReader.read(bents().problem(), SurveySite.job()).scene();
    Shape shape = Shape.of(scene, () -> {});
    var text = BridgeProposal.write(shape, "made", scene.usual());
    var result =
        BridgeTrial.run(
            new BridgeTrial.Proposal(
                new Name("made"),
                text.type(),
                text.trial(),
                new Name("deck_9"),
                length,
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

  /// The stations at which a block stands at a height and an offset from the line.
  private static List<Integer> stations(BridgeTrial.Result bridge, int length, int y, int across) {
    return IntStream.rangeClosed(0, length)
        .filter(station -> bridge.cells().containsKey(new Position(station, y, across)))
        .boxed()
        .toList();
  }

  @Test
  void legsOfUnlikeThicknessAreSpacedTogether() {
    var site = new SurveySite().fill(box(0, -8, -8, 23, 0, 8), "stone");
    site.fill(box(0, 8, -4, 23, 8, 4), "smooth_stone");
    // Middles 6 apart from station 5. An even spacing stands the legs of 2 there, not those of 3.
    for (int x : new int[] {5, 11, 17}) {
      site.fill(box(x, 1, -3, x + 1, 7, -2), "stone_bricks");
      site.fill(box(x - 1, 1, 2, x + 1, 7, 2), "stone_bricks");
    }

    var proposal = (SurveyProposal) site.surveyed(box(0, -8, -8, 23, 16, 8)).survey();

    String supports =
        proposal.elements().getFirst().members().stream()
            .filter(edit -> edit.member().text().equals("supports"))
            .findFirst()
            .orElseThrow()
            .text();
    assertEquals(3, supports.split("every = 6 spacing = fixed start = 5", -1).length, supports);
  }

  @Test
  void bothLegsOfABentAndItsHaunchStandTogetherOnALineOfAnyLength() {
    var wanted =
        List.of(
            List.of(5, 6, 17, 18),
            List.of(5, 6, 17, 18, 29, 30),
            List.of(5, 6, 17, 18, 29, 30, 41, 42, 53, 54));
    var lengths = List.of(25, 40, 61);
    for (int i = 0; i < lengths.size(); i++) {
      int length = lengths.get(i);
      var bridge = bridge(length);
      // Each column of each leg, low down, and the haunch under the deck.
      for (int across : new int[] {-3, -2, 2}) {
        assertEquals(wanted.get(i), stations(bridge, length, 3, across), length + " at " + across);
      }
      assertEquals(wanted.get(i), stations(bridge, length, 7, -1), "haunch of " + length);
      assertTrue(stations(bridge, length, 3, 1).isEmpty(), "" + length);
    }
  }
}
