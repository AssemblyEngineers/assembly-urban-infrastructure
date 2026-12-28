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
        site.fill(box(at.x(), -8, at.z(), at.x(), -2, at.z()), "stone");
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
                label);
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
}
