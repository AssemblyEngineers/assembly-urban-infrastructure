package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.regex.Pattern;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.authoring.ShippedTunnels;
import urban_infrastructure.authoring.TunnelTrial;

/// Build with the layout, survey the blocks in the four directions, then check the trial's counts.
final class CopyTunnelTest {
  private static final int LAST = 24;

  private static KitText kit(String palette) throws IOException {
    var roles = new Roles();
    var text = Files.readString(Path.of("library/data/kits", palette + ".aekit"));
    var fields = Pattern.compile("(?m)^ +([a-z_0-9]+) = \"([^\"]+)\"").matcher(text);
    while (fields.find()) {
      roles.of(fields.group(1), Turned.read(fields.group(2)));
    }
    return new KitText(roles, box(0, -8, -16, LAST, 32, 16));
  }

  private static Position world(Position at, int turn) {
    return switch (turn) {
      case 0 -> at;
      case 1 -> new Position(-at.z(), at.y(), at.x());
      case 2 -> new Position(LAST - at.x(), at.y(), -at.z());
      default -> new Position(at.z(), at.y(), LAST - at.x());
    };
  }

  private static SurveySite built(
      String kind, KitText kit, int turn, int rise, Map<String, String> type) {
    var site =
        new SurveySite()
            .bounded(box(-16, -64, -16, 40, 64, 40))
            .surveyed(box(-12, -8, -12, 36, 20, 36));
    boolean covered = kind.equals("covered");
    var original =
        new TunnelTrial.Proposal(
            new Name("original"),
            type,
            kit.kit("original"),
            List.of(new Position(0, 0, 0), new Position(LAST, rise, 0)),
            Optional.empty(),
            true,
            true,
            at -> at.y() <= (covered ? -2 : 18) ? "minecraft:stone" : "minecraft:air",
            "minecraft:stone"::equals,
            "minecraft:stone"::equals,
            box(-16, -64, -16, 40, 64, 40));
    var result = type.isEmpty() ? ShippedTunnels.lay(kind, original) : TunnelTrial.run(original);
    assertTrue(result.reason().isEmpty(), result.reason().toString());
    for (int x = 0; x <= LAST; x++) {
      for (int z = -10; z <= 10; z++) {
        var at = world(new Position(x, 0, z), turn);
        int base = !covered && x == LAST ? rise - 2 : -2;
        site.fill(box(at.x(), -8, at.z(), at.x(), base, at.z()), "stone");
        if (!covered) {
          site.fill(box(at.x(), 10 + rise, at.z(), at.x(), 18, at.z()), "stone");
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

  @Test
  void theShippedTunnelsInBothPalettesAndFourDirections() throws IOException {
    for (var kind : List.of("bored", "covered")) {
      for (var palette : List.of("plain_stone", "modern_concrete")) {
        var kit = kit(palette);
        for (int turn = 0; turn < 4; turn++) {
          for (int rise : List.of(0, 4)) {
            var site = built(kind, kit, turn, rise, Map.of());
            var outcome = site.survey();

            var label = kind + " " + palette + " " + turn + " " + rise + " " + outcome;
            var copy = assertInstanceOf(SurveyProposal.class, outcome, label);
            assertEquals("tunnel_type", copy.elements().getFirst().kind().text(), label);
            assertTrue(
                copy.summary().contains("leaves out 0, draws 0 more and draws 0 in another state"),
                kind + " " + palette + " " + turn + " " + rise + " " + copy.summary());
            assertEquals(copy, site.survey());
          }
        }
      }
    }
  }

  @Test
  void aHundredOpeningsWithDifferentLayersAndSpacing() throws IOException {
    var random = new Random(426);
    var kit = kit("plain_stone");
    for (int i = 0; i < 100; i++) {
      var fields =
          Map.of(
              "clear_width",
              Integer.toString(3 + 2 * random.nextInt(4)),
              "clear_height",
              Integer.toString(3 + random.nextInt(5)),
              "method",
              "covered",
              "lining",
              "[{ part = lining }, { part = invert where = floor }]",
              "rib",
              "tunnel_rib",
              "rib_every",
              Integer.toString(3 + random.nextInt(6)),
              "portal",
              "portal");
      var site = built("covered", kit, random.nextInt(4), random.nextInt(4), fields);
      var outcome = site.survey();

      if (outcome instanceof Stopped stopped) {
        assertTrue(!stopped.summary().isBlank(), fields.toString());
      } else {
        var copy = (SurveyProposal) outcome;
        assertEquals("tunnel_type", copy.elements().getFirst().kind().text(), fields.toString());
        assertEquals(copy, site.survey());
      }
    }
  }

  private static SurveySite bore() {
    return new SurveySite()
        .fill(box(0, -8, -8, 40, -1, 8), "stone")
        .fill(box(0, 0, -3, 40, 0, 3), "stone_bricks")
        .fill(box(0, 1, -3, 40, 4, -3), "stone_bricks")
        .fill(box(0, 1, 3, 40, 4, 3), "stone_bricks")
        .fill(box(0, 5, -3, 40, 5, 3), "stone_bricks");
  }

  @Test
  void aSideRoomDoesNotChangeThePassage() {
    var site =
        bore().fill(box(18, 1, 3, 20, 4, 3), "air").fill(box(18, 1, 6, 20, 4, 6), "stone_bricks");

    var copy = assertInstanceOf(SurveyProposal.class, site.survey());
    assertTrue(copy.summary().contains("Niches and side rooms"), copy.summary());
    assertTrue(copy.summary().contains("path = [[0, 0, 0], [40, 0, 0]]"), copy.summary());
  }

  @Test
  void aDifferentBlockInTheCrossSectionGetsASection() {
    var site = bore().fill(box(0, 3, -3, 40, 3, -3), "polished_andesite");

    var copy = assertInstanceOf(SurveyProposal.class, site.survey());
    assertTrue(copy.summary().contains("section = lining"), copy.summary());
    assertTrue(copy.summary().contains("leaves out 0, draws 0 more"), copy.summary());
  }

  @Test
  void aPavedStripIsNamedAsACarriageway() {
    var site =
        bore()
            .fill(box(0, -1, -3, 40, -1, 3), "stone_bricks")
            .fill(box(0, 0, -1, 40, 0, 1), "gray_concrete");

    var copy = assertInstanceOf(SurveyProposal.class, site.survey());
    assertTrue(copy.summary().contains("floor alone"), copy.summary());
    assertTrue(copy.summary().contains("carries"), copy.summary());
  }

  @Test
  void aBridgeAboveTheBoreIsCountedSeparately() {
    var site = bore().fill(box(0, 11, -2, 40, 11, 2), "smooth_stone");
    for (int station : List.of(12, 26)) {
      site.fill(box(station, 6, -2, station, 10, 2), "stone_bricks");
    }

    var copy = assertInstanceOf(SurveyProposal.class, site.survey());
    assertTrue(copy.summary().contains("also holds a bridge"), copy.summary());
    assertTrue(copy.elements().getFirst().members().toString().contains("flush"), copy::toString);
    assertTrue(
        copy.summary().contains("leaves out 0, draws 0 more and draws 0 in another state"),
        copy.summary());
  }

  @Test
  void aNaturalCaveIsNotATunnel() {
    var site =
        new SurveySite()
            .fill(box(0, -8, -8, 40, 10, 8), "stone")
            .fill(box(0, 1, -2, 40, 4, 2), "air");

    var reason = assertInstanceOf(Stopped.class, site.survey()).summary();
    assertTrue(reason.contains("bridge, wall or tunnel"), reason);
  }

  @Test
  void aBuiltRoofInRockGivesAPassageWithoutAMouth() {
    var site =
        new SurveySite()
            .fill(box(0, -8, -8, 40, 10, 8), "stone")
            .fill(box(0, 1, -2, 40, 4, 2), "air")
            .fill(box(0, 5, -2, 40, 5, 2), "stone_bricks");

    var result = site.survey();
    var copy = assertInstanceOf(SurveyProposal.class, result, result::toString);
    assertTrue(copy.summary().contains("method = bored"), copy.summary());
    var kit =
        java.nio.charset.StandardCharsets.UTF_8
            .decode(copy.files().getFirst().data().duplicate())
            .toString();
    assertEquals(6, kit.lines().filter(row -> row.trim().startsWith("\"")).count(), kit);
    assertTrue(copy.summary().contains("section = lining"), copy.summary());
  }

  @Test
  void aShortStretchIsRefused() {
    var site = bore().surveyed(box(0, -8, -8, 10, 16, 8)).setting("kind", "tunnel");

    var reason = assertInstanceOf(Stopped.class, site.survey()).summary();
    assertTrue(reason.contains("12 stations"), reason);
  }

  @Test
  void twoDifferentPortalsTakeTheLargerFace() throws IOException {
    var site =
        built("covered", kit("plain_stone"), 0, 0, Map.of())
            .fill(box(0, -1, -7, 0, 11, -4), "gray_concrete")
            .fill(box(0, -1, 4, 0, 11, 7), "gray_concrete")
            .fill(box(0, 8, -3, 0, 11, 3), "gray_concrete")
            .fill(box(0, -1, -3, 0, 0, 3), "gray_concrete")
            .fill(box(0, 1, -7, 0, 11, -7), "gray_concrete")
            .fill(box(0, 12, -7, 0, 12, 7), "gray_concrete");

    var result = site.survey();

    var copy = assertInstanceOf(SurveyProposal.class, result, result::toString);
    assertTrue(copy.summary().contains("other portal"), copy.summary());
    assertTrue(copy.summary().contains("smooth_stone"), copy.summary());
  }

  @Test
  void aGapToRockIsCounted() {
    var site = bore().fill(box(12, 2, 3, 12, 2, 3), "stone");

    var stop = assertInstanceOf(Stopped.class, site.survey());
    assertTrue(stop.summary().contains("1 opening to rock"), stop.summary());
  }

  @Test
  void separatedStretchesCannotMakeOneLongPassage() {
    for (var gap : List.of(box(8, 0, -3, 32, 5, 3), box(10, 0, -3, 34, 5, 3))) {
      var site = bore().fill(gap, "air").setting("kind", "tunnel");

      var stop = assertInstanceOf(Stopped.class, site.survey());
      assertTrue(stop.summary().contains("12 stations"), stop.summary());
    }
  }

  @Test
  void aWindowAboveTheFloorIsNoMouth() {
    for (int y : List.of(2, 4)) {
      var site =
          bore()
              .fill(box(0, 1, -2, 0, 4, 2), "stone_bricks")
              .fill(box(40, 1, -2, 40, 4, 2), "stone_bricks")
              .fill(box(0, y, 1, 0, y, 1), "air");

      var result = site.survey();

      assertInstanceOf(Stopped.class, result, result::toString);
    }
  }

  @Test
  void aFittingOverADrawnSectionKeepsItsDirection() {
    var site =
        new SurveySite()
            .bounded(box(-32, -64, -32, 63, 64, 63))
            .surveyed(box(-8, -8, 0, 8, 16, 40))
            .fill(box(-8, -8, 0, 8, -1, 40), "stone")
            .fill(box(-3, 0, 0, 3, 5, 40), "stone_bricks")
            .fill(box(-2, 1, 0, 2, 4, 40), "air")
            .fill(box(-3, 3, 0, -3, 3, 40), "polished_andesite")
            .fill(box(0, 5, 11, 0, 5, 11), "oak_stairs", Map.of("facing", "east"));

    var copy = assertInstanceOf(SurveyProposal.class, site.survey());

    assertTrue(copy.summary().contains("section = lining"), copy.summary());
    assertTrue(copy.summary().contains("draws 0 in another state"), copy.summary());
  }

  @Test
  void openingsOfSeveralBlocksAndInTheRoofAreCounted() {
    for (var gap : List.of(box(12, 2, 3, 12, 3, 3), box(12, 5, 0, 12, 5, 0))) {
      var site = bore().fill(gap, "stone");

      var stop = assertInstanceOf(Stopped.class, site.survey());
      assertTrue(stop.summary().contains("to rock"), stop.summary());
    }
  }

  @Test
  void aRunTooSteepForTheDefaultGradeStops() throws IOException {
    var site = built("covered", kit("plain_stone"), 0, 6, Map.of());

    var result = site.survey();
    var stop = assertInstanceOf(Stopped.class, result, result::toString);
    assertTrue(stop.summary().contains("max_grade"), stop.summary());
  }

  @Test
  void aRoofWithoutRoomForCoverStops() {
    var site = bore().bounded(box(-32, -64, -32, 63, 6, 31));

    var result = site.survey();
    var stop = assertInstanceOf(Stopped.class, result, result::toString);
    assertTrue(stop.summary().contains("top of the assembly"), stop.summary());
  }

  @Test
  void aSouthboundSectionTurnsAnEastFacingStairBackToNorth() {
    var site =
        new SurveySite()
            .bounded(box(-32, -64, -32, 63, 64, 63))
            .surveyed(box(-8, -8, 0, 8, 16, 40))
            .fill(box(-8, -8, 0, 8, -1, 40), "stone")
            .fill(box(-3, 0, 0, 3, 5, 40), "stone_bricks")
            .fill(box(-2, 1, 0, 2, 4, 40), "air")
            .fill(box(-3, 3, 0, -3, 3, 40), "oak_stairs", Map.of("facing", "east"))
            .fill(box(0, 5, 11, 0, 5, 11), "glowstone");

    var copy = assertInstanceOf(SurveyProposal.class, site.survey());
    var kit =
        java.nio.charset.StandardCharsets.UTF_8
            .decode(copy.files().getFirst().data().duplicate())
            .toString();
    assertTrue(!kit.contains("facing=east"), kit);
    assertTrue(copy.summary().contains("draws 0 in another state"), copy.summary());
  }

  @Test
  void evenLampsKeepTheirSpacingBetweenThePortals() throws IOException {
    var fields =
        Map.of(
            "clear_width",
            "7",
            "clear_height",
            "7",
            "method",
            "covered",
            "lining",
            "[{ part = lining }, { part = lining where = roof }, { part = invert where = floor }]",
            "portal",
            "portal",
            "guides",
            "[{ name = roof base = crown up = 1 }]",
            "sections",
            "[{ part = lamp_light follows = roof every = 5 }]");
    var site = built("covered", kit("plain_stone"), 0, 0, fields);

    var copy = assertInstanceOf(SurveyProposal.class, site.survey());
    assertTrue(
        copy.elements().getFirst().members().toString().contains("spacing = even"), copy::toString);
    assertTrue(
        copy.summary().contains("leaves out 0, draws 0 more and draws 0 in another state"),
        copy.summary());
  }
}
