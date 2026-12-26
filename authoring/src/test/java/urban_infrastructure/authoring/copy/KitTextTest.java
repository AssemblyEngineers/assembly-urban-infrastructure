package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

class KitTextTest {
  private static Bracing.Seen seen(Band band, String block) {
    return new Bracing.Seen(band, Scenes.block(block));
  }

  private static String entry(String kit, String brace) {
    int start = kit.indexOf("\nbrace " + brace + " {");
    assertTrue(start >= 0, kit);
    return kit.substring(start, kit.indexOf("}\n", start));
  }

  @Test
  void theBlocksOfRolesAndOfBracesAreBothListed() {
    var roles = new Roles();
    var kit = kit(roles);
    roles.of("deck", Scenes.block("stone"));
    kit.brace("web", List.of(seen(Band.FLAT, "iron_bars")));

    var blocks = kit.blocks();

    assertEquals(List.of(Scenes.block("stone"), Scenes.block("iron_bars")), blocks);
  }

  @Test
  void aSlopeNeverSeenTakesTheNearestSeenBlockAndOfTwoTheSteeper() {
    var kit = kit(new Roles());
    kit.brace("web", List.of(seen(Band.FLAT, "stone"), seen(Band.DIAGONAL, "iron_bars")));

    List<String> notes = kit.fill();
    String web = entry(kit.written("made"), "web");

    assertTrue(web.contains("gentle = \"minecraft:iron_bars\""), web);
    assertTrue(web.contains("steep = \"minecraft:iron_bars\""), web);
    assertEquals(1, notes.size(), notes.toString());
    assertTrue(notes.getFirst().contains("no gentle, steep slope"), notes.getFirst());
  }

  @Test
  void aThinBlockFilledIntoASlopeItCannotLieAlongIsSaidSo() {
    var kit = kit(new Roles());
    kit.brace("hanger", List.of(seen(Band.STEEP, "chain")));

    List<String> notes = kit.fill();

    assertTrue(entry(kit.written("made"), "hanger").contains("flat = \"minecraft:chain\""));
    assertTrue(notes.getLast().contains("cannot lie along"), notes.toString());
  }

  @Test
  void linesThatAgreeShareAnEntryAndOthersGetTheirOwn() {
    var kit = kit(new Roles());

    assertEquals("web", kit.brace("web", List.of(seen(Band.STEEP, "stone"))));
    assertEquals("web", kit.brace("web", List.of(seen(Band.FLAT, "iron_bars"))));
    assertEquals("web_2", kit.brace("web", List.of(seen(Band.STEEP, "dirt"))));
  }

  @Test
  void aSectionIsDrawnFromItsHighestRowWithTheLineInIt() {
    var roles = new Roles();
    var kit = kit(roles);
    String deck = roles.of("deck", Scenes.SLAB);
    String parapet = roles.of("parapet", Scenes.WALL);
    kit.section(
        "deck_3",
        Map.of(
            new Spot(-1, 0), deck,
            new Spot(0, 0), deck,
            new Spot(1, 0), deck,
            new Spot(-1, 1), parapet),
        1);

    String text = kit.written("made");

    assertTrue(text.contains("at = [1, 1]"), text);
    assertTrue(text.contains("\"p..\",\n    \"ddd\""), text);
    assertTrue(text.contains("legend = { p = parapet d = deck }"), text);
  }

  @Test
  void aRoleIsNumberedWhereItsWordHasASecondBlock() {
    var roles = new Roles();

    assertEquals("pier", roles.of("pier", Scenes.STONE));
    assertEquals("pier_2", roles.of("pier", Scenes.DARK));
    assertEquals("pier", roles.of("pier", Scenes.STONE));
  }

  private static KitText kit(Roles roles) {
    var at = new Position(0, 64, 0);
    return new KitText(roles, new Box(at, at));
  }
}
