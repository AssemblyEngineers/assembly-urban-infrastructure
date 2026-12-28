package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.authoring.WallTrial;

/// The wall is first laid by the real layout and then read back from its blocks.
final class CopyWallTest {
  private static final int LAST = 24;

  /// The two palettes of the shipped kits, with the same roles as their wall types.
  private static KitText kit(boolean concrete) {
    var roles = new Roles();
    roles.of("wall", Scenes.block(concrete ? "light_gray_concrete" : "stone_bricks"));
    roles.of("coping", Scenes.block(concrete ? "white_concrete" : "smooth_stone"));
    roles.of("footing", Scenes.block(concrete ? "gray_concrete" : "cobblestone"));
    roles.of("band", Scenes.block(concrete ? "gray_concrete" : "polished_andesite"));
    roles.of("plinth", Scenes.block("smooth_stone"));
    return new KitText(roles, box(0, -8, -16, LAST, 32, 16));
  }

  private static Map<String, String> design(String kind) {
    var type = new LinkedHashMap<String, String>();
    type.put("part", "wall");
    type.put("coping", "coping");
    type.put("top", "line");
    type.put("returns", "0");
    switch (kind) {
      case "retaining" -> {
        type.put("batter", "1/8");
        type.put("courses", "[{ part = plinth from = foot }]");
        type.put("footing", "footing");
        type.put("faces", "back");
      }
      case "headwall" -> {
        type.put("courses", "[{ part = band }]");
        type.put("footing", "footing");
        type.put("faces", "back");
      }
      case "quay" -> {
        type.put("thick", "3");
        type.put("coping_out", "1");
        type.put("faces", "back");
        type.put("holds", "water");
      }
      case "dam" -> {
        type.put("thick", "4");
        type.put("batter", "1/2");
        type.put("batter_back", "1/8");
        type.put("footing", "footing");
        type.put("footing_out", "2");
        type.put("footing_deep", "3");
        type.put("holds", "water");
      }
      case "barrier" -> type.put("thick", "1");
      default -> throw new IllegalArgumentException(kind);
    }
    return type;
  }

  /// Rotate the world, including the ground and the water, without changing the shape.
  private static Position world(Position at, int turn) {
    return switch (turn) {
      case 0 -> new Position(at.x(), at.y(), at.z());
      case 1 -> new Position(-at.z(), at.y(), at.x());
      case 2 -> new Position(LAST - at.x(), at.y(), -at.z());
      default -> new Position(at.z(), at.y(), LAST - at.x());
    };
  }

  /// Keep both ends of a water wall tied into ground. A quay has ground higher at its back.
  private static int ground(String kind, int x, int z, int rise) {
    if (x < 0 || x > LAST) {
      return 16;
    }
    if (kind.equals("quay") && z <= -3
        || kind.equals("headwall") && z <= -2
        || kind.equals("retaining") && z <= -2) {
      return 12 + x * rise / LAST;
    }
    return 0;
  }

  private static SurveySite built(
      String kind, Map<String, String> type, boolean concrete, int turn, int rise) {
    var site =
        new SurveySite()
            .bounded(box(-16, -64, -16, 40, 64, 40))
            .surveyed(box(-12, -8, -12, 36, 20, 36));
    boolean wet = type.containsKey("holds");
    int top = kind.equals("barrier") ? 4 : 12;
    var result =
        WallTrial.run(
            new WallTrial.Proposal(
                new Name("original"),
                type,
                kit(concrete).kit("original"),
                List.of(new Position(0, top, 0), new Position(LAST, top + rise, 0)),
                at ->
                    at.y() <= ground(kind, (int) at.x(), (int) at.z(), rise)
                        ? "minecraft:stone"
                        : "minecraft:air",
                "minecraft:stone"::equals,
                "minecraft:stone"::equals));
    assertTrue(result.reason().isEmpty(), result.reason().toString());

    for (int x = -8; x <= LAST + 8; x++) {
      for (int z = -12; z <= 12; z++) {
        int high = ground(kind, x, z, rise);
        var at = world(new Position(x, 0, z), turn);
        site.fill(box(at.x(), -8, at.z(), at.x(), high, at.z()), "stone");
        if (wet && x >= 0 && x <= LAST && (kind.equals("quay") ? z >= 2 : z <= -7)) {
          site.fill(box(at.x(), 1, at.z(), at.x(), top, at.z()), "water");
        }
      }
    }
    result
        .cells()
        .forEach((local, state) -> {
          var at = world(local, turn);
          site.fill(
              new org.assemblyengine.extension.api.space.Box(at, at), state.block().substring(10));
        });
    return site;
  }

  private static Map<String, String> members(SurveyProposal proposal) {
    var fields = new LinkedHashMap<String, String>();
    for (Edit edit : proposal.elements().getFirst().members()) {
      fields.put(edit.member().text(), edit.text());
    }
    return fields;
  }

  @Test
  void theShippedWallsInBothPalettesAndFourDirections() {
    for (String kind : List.of("retaining", "headwall", "quay", "dam", "barrier")) {
      for (boolean concrete : List.of(false, true)) {
        for (int turn = 0; turn < 4; turn++) {
          for (int rise : List.of(0, 4)) {
            var site = built(kind, design(kind), concrete, turn, rise);
            var outcome = site.survey();
            String label = kind + " " + concrete + " " + turn + " " + rise + " " + outcome;
            assertTrue(outcome instanceof SurveyProposal, label);
            var proposal = (SurveyProposal) outcome;
            assertTrue(
                proposal
                    .summary()
                    .contains("leaves out 0, draws 0 more and draws 0 in another state"),
                label);
            assertEquals("wall_type", proposal.elements().getFirst().kind().text(), label);
          }
        }
      }
    }
  }

  @Test
  void aHundredWallsWithDifferentCoursesAndBatters() {
    var random = new Random(426);
    for (int i = 0; i < 100; i++) {
      var type = design("headwall");
      type.put("thick", Integer.toString(1 + random.nextInt(5)));
      type.put("batter", "1/" + (2 + random.nextInt(10)));
      type.put("courses", "[{ part = band from = top every = " + (2 + random.nextInt(5)) + " }]");
      var site =
          built("headwall", type, random.nextBoolean(), random.nextInt(4), random.nextInt(5));
      var outcome = site.survey();
      if (outcome instanceof Stopped stop) {
        assertTrue(!stop.summary().isBlank(), type.toString());
      } else {
        var proposal = (SurveyProposal) outcome;
        assertTrue(members(proposal).containsKey("part"), type.toString());
        assertEquals(proposal, site.survey(), type.toString());
      }
    }
  }

  @Test
  void theLargerKindWinsAndTheOtherIsNamed() {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 1, -6, 40, 7, -5), "stone_bricks");
    site.fill(box(0, 8, 0, 40, 8, 4), "smooth_stone");
    for (int x : List.of(9, 19, 29)) {
      site.fill(box(x, 1, 1, x + 1, 7, 2), "stone_bricks");
    }

    var wall = (SurveyProposal) site.survey();
    var bridge = (SurveyProposal) site.setting("kind", "bridge").survey();

    assertTrue(wall.summary().contains("also holds a bridge"), wall.summary());
    assertTrue(bridge.summary().contains("also holds a wall"), bridge.summary());
  }

  @Test
  void repeatedButtressesAreSupports() {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 1, -1, 40, 8, 0), "stone_bricks");
    for (int x : List.of(3, 11, 19, 27, 35)) {
      site.fill(box(x, 1, 1, x + 1, 6, 2), "polished_andesite");
    }

    var copy = (SurveyProposal) site.survey();

    assertTrue(members(copy).get("supports").contains("every = 8"), copy.summary());
    assertTrue(copy.summary().contains("leaves out 0, draws 0 more"), copy.summary());
  }

  @Test
  void theWallHasBandsAtBothEndsAndRepeatingCourses() {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(0, 1, -1, 40, 12, 0), "stone_bricks");
    for (int y : List.of(3, 6, 9)) {
      site.fill(box(0, y, -1, 40, y, 0), "polished_andesite");
    }
    site.fill(box(0, 1, -1, 40, 1, 0), "cobblestone");
    site.fill(box(0, 12, -1, 40, 12, 0), "smooth_stone");

    var copy = (SurveyProposal) site.survey();

    String courses = members(copy).get("courses");
    assertTrue(courses.contains("every = 3"), courses);
    assertTrue(courses.contains("from = foot"), courses);
    assertTrue(copy.summary().contains("leaves out 0, draws 0 more"), copy.summary());
  }
}
