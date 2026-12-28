package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DeckReaderTest {
  @Test
  void findsTheLineInTheMiddleOfADeckAlongX() {
    var reading = DeckReader.read(new Scenes(0).deck(4, 40, 10, 16, 3).scene());

    assertEquals(new Position(4, 10, 16), reading.line(0));
    assertEquals(new Position(40, 10, 16), reading.line(reading.grid().length()));
    assertEquals(-3, reading.deck().left());
    assertEquals(3, reading.deck().right());
    assertEquals(1, reading.deck().parapet());
    assertTrue(reading.grid().open().isEmpty(), "the deck takes all of it");
  }

  @Test
  void aGirderBesideTheParapetIsNotOfTheDeck() {
    var scenes = new Scenes(0).deck(0, 30, 8, 10, 2);
    scenes.fill(0, 30, 8, 8, 7, 7, Scenes.DARK).fill(0, 30, 8, 8, 13, 13, Scenes.DARK);

    var reading = DeckReader.read(scenes.scene());

    assertEquals(-2, reading.deck().left());
    assertEquals(2, reading.deck().right());
  }

  @Test
  void theCrestOfAThickDeckIsNotTakenForSomethingOnTheRoad() {
    var scenes = new Scenes(0).fill(0, 17, 7, 8, -2, 2, Scenes.SLAB);
    scenes.fill(18, 22, 8, 9, -2, 2, Scenes.SLAB).fill(23, 40, 7, 8, -2, 2, Scenes.SLAB);

    var reading = DeckReader.read(scenes.scene());

    assertTrue(reading.grid().open().stream().noneMatch(cell -> cell.at().dy() > 0));
  }

  @Test
  void findsTheLineOfADeckAlongZ() {
    var scenes = new Scenes(0).fill(10, 14, 8, 8, 4, 30, Scenes.SLAB);

    var reading = DeckReader.read(scenes.scene());

    assertEquals(new Position(12, 8, 4), reading.line(0));
    assertEquals(new Position(12, 8, 30), reading.line(reading.grid().length()));
    assertEquals(5, reading.deck().width());
  }

  @Test
  void stopsForADeckOnASlant() {
    var scenes = new Scenes(0);
    for (long x = 0; x <= 40; x++) {
      scenes.fill(x, x, 8, 8, x / 2, x / 2 + 6, Scenes.SLAB);
    }
    var scene = scenes.scene();

    var stop = assertThrows(Unreadable.class, () -> DeckReader.read(scene));

    assertTrue(stop.getMessage().contains("along x or z"), stop.getMessage());
  }

  @Test
  void readsOneStretchOfADeckThatSlantsVerySlightly() {
    var scenes = new Scenes(0);
    for (long x = 0; x <= 60; x++) {
      long z = x < 40 ? 10 : 11;
      scenes.fill(x, x, 8, 8, z, z + 4, Scenes.SLAB);
    }

    var reading = DeckReader.read(scenes.scene());

    assertTrue(reading.curved());
    assertEquals(new Position(0, 8, 12), reading.line(0));
    assertEquals(new Position(39, 8, 12), reading.line(reading.grid().length()));
  }

  @Test
  void aBlockBesideTheDeckForAFewStationsDoesNotBendIt() {
    var scenes = new Scenes(0).fill(0, 40, 8, 8, 10, 14, Scenes.SLAB);
    scenes.fill(20, 22, 8, 8, 15, 30, Scenes.SLAB);

    var reading = DeckReader.read(scenes.scene());

    assertTrue(!reading.curved());
    assertEquals(40, reading.grid().length());
  }

  @Test
  void followsTheHeightOfAClimbingDeck() {
    var scenes = new Scenes(0);
    for (long x = 0; x <= 39; x++) {
      scenes.fill(x, x, 6 + x / 10, 6 + x / 10, 10, 14, Scenes.SLAB);
    }

    var reading = DeckReader.read(scenes.scene());

    assertEquals(6, reading.line(0).y());
    assertEquals(9, reading.line(39).y());
    assertEquals(1, reading.deck().section().keySet().stream().map(Spot::dy).distinct().count());
  }

  @Test
  void leavesOutARoadThatLiesOnTheGroundBeforeTheBridge() {
    var scenes = new Scenes(0).fill(0, 9, 1, 1, 10, 14, Scenes.SLAB);
    scenes.fill(10, 30, 1, 1, 10, 14, Scenes.SLAB);
    // Past x 9 the ground falls away, so the deck there spans.
    var scene = scenes.scene();
    var low =
        new Scene(
            scene.built(),
            at -> at.x() > 9 && at.y() > -5 ? Ground.OPEN : scene.world().apply(at),
            scene.usual());

    var reading = DeckReader.read(low);

    assertEquals(10, reading.line(0).x());
    assertEquals(20, reading.grid().length());
  }

  @Test
  void readsTheLongestStraightStretchOfABendingDeck() {
    var scenes = new Scenes(0).fill(0, 40, 8, 8, 10, 14, Scenes.SLAB);
    scenes.fill(36, 40, 8, 8, 15, 30, Scenes.SLAB);

    var reading = DeckReader.read(scenes.scene());

    assertTrue(reading.curved());
    assertEquals(12, reading.line(0).z());
    assertEquals(12, reading.line(reading.grid().length()).z());
  }

  @Test
  void countsTheStationsAfterWhichTheSectionRepeats() {
    var scenes = new Scenes(0).deck(0, 39, 8, 10, 2);
    for (long x = 0; x <= 39; x += 4) {
      scenes.set(x, 9, 8, Scenes.STONE).set(x, 9, 12, Scenes.STONE);
    }

    assertEquals(4, DeckReader.read(scenes.scene()).deck().bay());
  }

  @Test
  void doublesOverSupportsDoNotChangeTheDeckRepeat() {
    var top = new BlockState("minecraft:stone_slab", Map.of("type", "top"));
    var doubled = new BlockState("minecraft:stone_slab", Map.of("type", "double"));
    var scenes = new Scenes(0).deck(0, 39, 8, 10, 2).fill(0, 39, 8, 8, 8, 8, top);
    for (long x = 0; x <= 39; x += 4) {
      scenes.set(x, 8, 8, doubled).fill(x, x, 1, 7, 8, 8, Scenes.STONE);
    }

    var reading = DeckReader.read(scenes.scene());

    assertEquals(1, reading.deck().bay());
    assertEquals(top, reading.deck().section().get(new Spot(-2, 0)));
    assertTrue(reading.differing().isEmpty());

    scenes.set(1, 8, 8, doubled);
    assertEquals(1, DeckReader.read(scenes.scene()).differing().size());
  }

  @Test
  void aDeckOfDoublesKeepsItsDoubleSlabs() {
    var doubled = new BlockState("minecraft:stone_slab", Map.of("type", "double"));
    var scenes = new Scenes(0).deck(0, 39, 8, 10, 2).fill(0, 39, 8, 8, 8, 8, doubled);
    scenes.fill(0, 29, 1, 7, 8, 8, Scenes.STONE);

    var reading = DeckReader.read(scenes.scene());

    assertEquals(doubled, reading.deck().section().get(new Spot(-2, 0)));
    assertTrue(reading.differing().isEmpty());
  }

  @ParameterizedTest
  @ValueSource(ints = {20, 26})
  void supportedDoublesCountWithMatchingTopsAtATieOrAMajority(int contacts) {
    var top = new BlockState("minecraft:stone_slab", Map.of("type", "top"));
    var doubled = new BlockState("minecraft:stone_slab", Map.of("type", "double"));
    var scenes = new Scenes(0).deck(0, 39, 8, 10, 2).fill(0, 39, 8, 8, 8, 8, top);
    for (int x = 0; x < contacts; x++) {
      scenes.set(x, 8, 8, doubled).fill(x, x, 1, 7, 8, 8, Scenes.STONE);
    }

    var reading = DeckReader.read(scenes.scene());

    assertEquals(top, reading.deck().section().get(new Spot(-2, 0)));
    assertEquals(1, reading.deck().bay());
    assertTrue(reading.differing().isEmpty());
  }

  @Test
  void stopsWhereNothingCanBeWalkedFarEnough() {
    var scene = new Scenes(0).fill(0, 3, 1, 3, 0, 3, Scenes.STONE).scene();

    assertThrows(Unreadable.class, () -> DeckReader.read(scene));
  }
}
