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

  /// Read the wall roles from the actual kit, and the same roles from a proposed kit.
  private static KitText kit(String text) {
    var roles = new Roles();
    var fields =
        java.util.regex.Pattern.compile("(?m)^ +([a-z_0-9]+) = \"([^\"]+)\"").matcher(text);
    while (fields.find()) {
      roles.of(fields.group(1), Turned.read(fields.group(2)));
    }
    return new KitText(roles, box(0, -8, -16, LAST, 32, 16));
  }

  private static KitText kit(boolean concrete) {
    var name = concrete ? "modern_concrete" : "plain_stone";
    try {
      return kit(
          java.nio.file.Files.readString(
              java.nio.file.Path.of("library/data/kits/" + name + ".aekit")));
    } catch (java.io.IOException error) {
      throw new java.io.UncheckedIOException(error);
    }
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
    return kind.equals("barrier") ? 1 + x * rise / LAST : 0;
  }

  private static SurveySite built(
      String kind, Map<String, String> type, boolean concrete, int turn, int rise) {
    var site =
        new SurveySite()
            .bounded(box(-16, -64, -16, 40, 64, 40))
            .surveyed(box(-12, -8, -12, 36, 20, 36));
    boolean wet = kind.equals("quay") || kind.equals("dam");
    int top = kind.equals("barrier") ? 4 : 12;
    var original =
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
            "minecraft:stone"::equals);
    var result =
        type.isEmpty()
            ? urban_infrastructure.authoring.ShippedWalls.lay(kind, original)
            : WallTrial.run(original);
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
            var site = built(kind, Map.of(), concrete, turn, rise);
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
      var type = new LinkedHashMap<String, String>();
      type.put("part", "wall");
      type.put("coping", "coping");
      type.put("footing", "footing");
      type.put("faces", "back");
      type.put("top", "line");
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
        solveCopy(site, proposal);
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

  /// Rebuild the offered file and members on the line from the summary, using the survey's actual
  /// snapshot with the built blocks removed. This is a separate solve from the survey.
  private static void solveCopy(SurveySite site, SurveyProposal proposal) {
    var read = BoxReader.read(site.problem(), SurveySite.job());
    var line = WallLine.find(read, () -> {});
    var text =
        java.nio.charset.StandardCharsets.UTF_8
            .decode(proposal.files().getFirst().data().duplicate())
            .toString();
    var path =
        java.util.regex.Pattern.compile("\\[(-?\\d+), (-?\\d+), (-?\\d+)\\]")
            .matcher(
                proposal
                    .summary()
                    .lines()
                    .filter(row -> row.startsWith("Draw the path"))
                    .findFirst()
                    .orElseThrow());
    var corners = new java.util.ArrayList<Position>();
    while (path.find()) {
      corners.add(
          line.local(
              new Position(
                  Long.parseLong(path.group(1)),
                  Long.parseLong(path.group(2)),
                  Long.parseLong(path.group(3)))));
    }
    var result =
        WallTrial.run(
            new WallTrial.Proposal(
                new Name("made"),
                members(proposal),
                kit(text).kit("made"),
                corners,
                at ->
                    read.scene().built().containsKey(line.world(at))
                        ? "minecraft:air"
                        : read.world().apply(line.world(at)),
                read.rock(),
                read.natural()));
    assertTrue(result.reason().isEmpty(), result.reason().toString());
    assertTrue(!result.cells().isEmpty());
  }

  private static SurveySite plainWall() {
    return new SurveySite()
        .fill(box(0, -8, -8, 40, 0, 8), "stone")
        .fill(box(0, 1, -1, 40, 10, 0), "stone_bricks");
  }

  private static SurveyProposal exact(SurveySite site) {
    var outcome = site.survey();
    assertTrue(outcome instanceof SurveyProposal, outcome.toString());
    var result = (SurveyProposal) outcome;
    assertTrue(
        result.summary().contains("leaves out 0, draws 0 more and draws 0 in another state"),
        result.toString());
    return result;
  }

  @Test
  void theLongerStraightStretchOfABendIsNamed() {
    var site = plainWall().fill(box(40, 1, 1, 40, 10, 8), "stone_bricks");

    var copy = site.survey();

    assertTrue(
        ((SurveyProposal) copy).summary().contains("Only the straight stretch"), copy.toString());
  }

  @Test
  void twoBandsDoNotRepeatPastTheRowsFound() {
    var site = plainWall();
    for (int y : List.of(8, 6)) {
      site.fill(box(0, y, -1, 40, y, 0), "polished_andesite");
    }

    var copy = exact(site);

    assertTrue(!members(copy).get("courses").contains("every"), copy.toString());
  }

  @Test
  void supportsStandPastTheBatter() {
    var site = plainWall();
    for (int x : List.of(3, 11, 19, 27, 35)) {
      site.fill(box(x, 1, 1, x, 6, 2), "polished_andesite");
    }
    site.fill(box(0, 1, 1, 40, 3, 1), "stone_bricks");

    var copy = exact(site);

    assertTrue(members(copy).containsKey("supports"), copy.toString());
  }

  @Test
  void theTouchingBridgeAndWallAreCountedSeparately() {
    var site = plainWall().fill(box(0, 10, 1, 40, 10, 5), "smooth_stone");
    for (int x : List.of(9, 19, 29)) {
      site.fill(box(x, 1, 3, x + 1, 9, 4), "stone_bricks");
    }

    var copy = exact(site);
    var forced = exact(site.setting("kind", "wall"));

    assertTrue(copy.summary().contains("also holds a bridge"), copy.toString());
    assertEquals(copy, forced);
  }

  @Test
  void aOneBlockWallCanOutweighTheDeckItTouches() {
    var site =
        new SurveySite()
            .fill(box(0, -8, -8, 40, 0, 8), "stone")
            .fill(box(0, 1, 0, 40, 10, 0), "stone_bricks")
            .fill(box(0, 10, 1, 40, 10, 5), "smooth_stone");
    for (int x : List.of(9, 19, 29)) {
      site.fill(box(x, 1, 3, x + 1, 9, 4), "stone_bricks");
    }

    var copy = exact(site);
    var bridge = (SurveyProposal) site.setting("kind", "bridge").survey();

    assertEquals("1", members(copy).get("thick"));
    assertTrue(copy.summary().contains("Of 410 blocks found"), copy.summary());
    assertTrue(copy.summary().contains("also holds a bridge"), copy.summary());
    assertTrue(bridge.summary().contains("313 blocks found"), bridge.summary());
    assertTrue(bridge.summary().contains("also holds a wall"), bridge.summary());
  }

  @Test
  void projectingCopingHasGroundUnderTheBodyAtEveryStation() {
    var site = plainWall().fill(box(0, 11, -2, 40, 11, 1), "smooth_stone");
    var scene = BoxReader.read(site.problem(), SurveySite.job()).scene();

    var kind = KindFinder.find(scene);

    assertEquals(KindFinder.Kind.WALL, kind);
    assertEquals("1", members(exact(site)).get("coping_out"));
  }

  @Test
  void aLineTopKeepsTheReturns() {
    var site =
        plainWall()
            .fill(box(0, 1, -4, 1, 10, -2), "stone_bricks")
            .fill(box(39, 1, -4, 40, 10, -2), "stone_bricks");

    var copy = exact(site);

    assertEquals("line", members(copy).get("top"));
    assertEquals("3", members(copy).get("returns"));
  }

  @Test
  void aDoubleBatterCanStandWithoutFooting() {
    var site =
        plainWall()
            .fill(box(0, 1, -2, 40, 10, -2), "stone_bricks")
            .fill(box(0, 1, 1, 40, 10, 1), "stone_bricks");
    for (int y = 1; y <= 8; y++) {
      site.fill(box(0, y, -2 - (10 - y) / 2, 40, y, 1 + (10 - y) / 2), "stone_bricks");
    }

    var copy = exact(site);

    assertEquals("1/2", members(copy).get("batter"));
    assertEquals("1/2", members(copy).get("batter_back"));
    assertTrue(!members(copy).containsKey("footing"));
  }

  @Test
  void theChangedInlayIsNamed() {
    var site = plainWall().fill(box(0, 6, 0, 0, 6, 0), "gold_block");

    var copy = (SurveyProposal) site.survey();

    assertTrue(copy.summary().contains("1 of minecraft:gold_block"), copy.summary());
  }

  @Test
  void theCrestUsesTheBottomOfTheSite() {
    var site =
        new SurveySite()
            .bounded(box(0, -8, -8, 40, 16, 8))
            .fill(box(0, -8, -1, 40, 0, 0), "stone")
            .fill(box(0, 1, -1, 40, 10, 0), "stone_bricks");

    var copy = exact(site);

    assertEquals("19", members(copy).get("top_up"));
  }

  @Test
  void aTwoLayerDeckStillSpansTheAir() {
    var site =
        new SurveySite()
            .fill(box(0, -8, -8, 40, 0, 8), "stone")
            .fill(box(0, 7, -1, 40, 8, 1), "smooth_stone")
            .fill(box(0, 1, -1, 10, 6, 1), "stone_bricks")
            .fill(box(30, 1, -1, 40, 6, 1), "stone_bricks");

    var guessed = site.survey();

    assertEquals(site.setting("kind", "bridge").survey(), guessed);
  }

  @Test
  void aRoofOverAClosedRoomIsNoBridge() {
    var site =
        new SurveySite()
            .fill(box(0, -8, -8, 40, 0, 8), "stone")
            .fill(box(0, 8, -3, 24, 8, 3), "smooth_stone");
    for (int z : List.of(-3, 3)) {
      site.fill(box(0, 1, z, 24, 7, z), "stone_bricks");
    }
    for (int x : List.of(0, 24)) {
      site.fill(box(x, 1, -3, x, 7, 3), "stone_bricks");
    }

    var result = site.survey();

    assertTrue(result instanceof Stopped, result.toString());
  }
}
