package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class BracesTest {
  private static List<Bracing> read(Scenes scenes) {
    Scene scene = scenes.scene();
    var reading = DeckReader.read(scene);
    Grid grid = reading.grid();
    var members = Members.read(grid);
    var standing = Standing.read(grid, reading.deck(), scene);
    var supports = Support.of(standing.legs(), reading.deck());
    var braces = Braces.read(grid, new Anchors(members, supports, reading.deck(), grid.length()));
    assertTrue(grid.open().isEmpty(), grid.open().toString());
    return braces;
  }

  /// A deck with a chord on each side beside it, and another ten over that one.
  private static Scenes chords() {
    var scenes = new Scenes(0).deck(0, 48, 20, 10, 2);
    scenes.fill(0, 48, 20, 20, 7, 7, Scenes.DARK).fill(0, 48, 20, 20, 13, 13, Scenes.DARK);
    return scenes.fill(0, 48, 30, 30, 7, 7, Scenes.DARK).fill(0, 48, 30, 30, 13, 13, Scenes.DARK);
  }

  @Test
  void readsHangersAsASpacing() {
    var scenes = chords();
    for (long x = 6; x < 48; x += 6) {
      scenes.fill(x, x, 21, 29, 7, 7, Scenes.WALL).fill(x, x, 21, 29, 13, 13, Scenes.WALL);
    }
    // The first and last places of the spacing have their lines too.
    scenes.fill(0, 0, 21, 29, 7, 7, Scenes.WALL).fill(0, 0, 21, 29, 13, 13, Scenes.WALL);
    scenes.fill(48, 48, 21, 29, 7, 7, Scenes.WALL).fill(48, 48, 21, 29, 13, 13, Scenes.WALL);

    var braces = read(scenes);

    assertEquals(2, braces.size());
    assertEquals("hanger", braces.getFirst().role());
    assertEquals(new Bracing.Places.Spaced(6, false, 0, Fraction.NONE), braces.getFirst().places());
  }

  @Test
  void readsALineAcrossAsACrossbeamBetweenTheMembers() {
    var scenes = chords();
    for (long x = 0; x <= 48; x += 8) {
      scenes.fill(x, x, 29, 29, 7, 13, Scenes.SLAB);
    }

    var braces = read(scenes);

    assertEquals(1, braces.size());
    assertEquals("crossbeam", braces.getFirst().role());
    assertEquals(-1, braces.getFirst().ends().fromUp());
  }

  @Test
  void readsALineThatNoSpacingLaysAtItsFraction() {
    var scenes = chords().fill(12, 12, 21, 29, 7, 7, Scenes.WALL);

    var braces = read(scenes);

    assertEquals(1, braces.size());
    assertEquals(
        new Bracing.Places.Once(new Fraction(1, 4), Fraction.NONE), braces.getFirst().places());
  }

  @Test
  void readsAZigzagAsAWebWithAStep() {
    var scenes = chords();
    // Every six stations, up to the top chord over three of them and down over the next three.
    for (long foot = 0; foot < 48; foot += 6) {
      for (int height = 1; height < 10; height++) {
        long along = Math.floorDiv(6 * height + 10, 20);
        scenes.set(foot + along, 20 + height, 7, Scenes.STONE);
        scenes.set(foot + 6 - along, 20 + height, 7, Scenes.STONE);
      }
    }

    var braces = read(scenes);

    assertTrue(braces.stream().allMatch(brace -> brace.role().equals("web")), braces.toString());
    assertEquals(
        List.of(new Fraction(1, 2), new Fraction(-1, 2)).stream()
            .sorted(java.util.Comparator.comparingLong(Fraction::top))
            .toList(),
        braces.stream()
            .map(brace -> ((Bracing.Places.Spaced) brace.places()).step())
            .sorted(java.util.Comparator.comparingLong(Fraction::top))
            .toList());
  }
}
