package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StandingTest {
  private static final org.assemblyengine.extension.api.space.BlockState COBBLE =
      Scenes.block("cobblestone");

  private static Standing.Found read(Scenes scenes) {
    Scene scene = scenes.scene();
    var reading = DeckReader.read(scene);
    return Standing.read(reading.grid(), reading.deck(), scene);
  }

  /// A deck eight over the grass with a wall under each end.
  private static Scenes bridge() {
    var scenes = new Scenes(0).deck(0, 30, 8, 10, 3);
    scenes.fill(0, 1, 1, 7, 7, 13, Scenes.STONE);
    return scenes.fill(29, 30, 1, 7, 7, 13, Scenes.STONE);
  }

  @Test
  void findsTheWallUnderEachEnd() {
    var found = read(bridge());

    assertEquals(2, found.abutments().size());
    assertEquals(2, found.abutments().getFirst().thick());
    assertEquals(Scenes.STONE, found.abutments().getFirst().block());
    assertTrue(found.legs().isEmpty());
  }

  @Test
  void aRowThatGoesOnPastALegIsNoBandOfIt() {
    var scenes = bridge();
    scenes.fill(15, 15, 1, 5, 10, 10, Scenes.DARK).fill(15, 15, 6, 6, 10, 10, COBBLE);
    scenes.fill(0, 30, 7, 7, 10, 10, Scenes.DARK);

    // The girder that rests on the bearing is of the leg's own block, and runs on past it.
    Leg pier =
        read(scenes).legs().stream().filter(leg -> leg.first() == 15).findFirst().orElseThrow();
    assertEquals(-2, pier.top());
  }

  @Test
  void readsALegWithItsCapAndFooting() {
    var scenes = bridge();
    scenes.fill(14, 15, 1, 1, 6, 9, COBBLE).fill(14, 15, 1, 1, 11, 14, COBBLE);
    scenes.fill(14, 15, 2, 5, 7, 8, Scenes.DARK).fill(14, 15, 2, 5, 12, 13, Scenes.DARK);
    scenes.fill(14, 15, 6, 7, 7, 13, Scenes.STONE);

    var legs = read(scenes).legs();

    assertEquals(2, legs.size());
    Leg leg = legs.getFirst();
    assertEquals(-3, leg.o());
    assertEquals(2, leg.wide());
    assertEquals(14, leg.first());
    assertEquals(2, leg.thick());
    assertEquals(-3, leg.top());
    assertEquals(Scenes.DARK, leg.block());
    assertNotNull(leg.cap());
    assertEquals(2, leg.cap().deep());
    assertEquals(0, leg.cap().out());
    assertNotNull(leg.footing());
    assertEquals(COBBLE, leg.footing().block());
  }

  @Test
  void blocksThatHangUnderTheEndsOfTheDeckAreNoWalls() {
    var scenes = new Scenes(0).deck(0, 30, 8, 10, 3).fill(14, 15, 1, 7, 9, 11, Scenes.STONE);
    scenes.fill(0, 1, 5, 7, 7, 13, Scenes.DARK).fill(29, 30, 5, 7, 7, 13, Scenes.DARK);

    assertTrue(read(scenes).abutments().isEmpty());
  }

  @Test
  void aFootingIsAsDeepAsInMostColumnsWhereTheGroundFallsAway() {
    var scenes = bridge();
    scenes.fill(13, 16, 1, 1, 6, 9, COBBLE).fill(14, 15, 1, 7, 7, 8, Scenes.DARK);
    scenes.fill(13, 13, -1, 0, 6, 6, COBBLE);

    var legs = read(scenes).legs();

    assertEquals(1, legs.size());
    assertNotNull(legs.getFirst().footing());
    assertEquals(1, legs.getFirst().footing().deep());
    assertEquals(1, legs.getFirst().footing().out());
  }

  @Test
  void aLowThingOnTheGroundThatHoldsNothingIsNoSupport() {
    var scenes = bridge().fill(14, 15, 1, 1, 9, 11, Scenes.SLAB);

    var found = read(scenes);

    assertTrue(found.legs().isEmpty(), found.legs().toString());
  }

  @Test
  void keepsATowerApartFromTheAnchorageAgainstIt() {
    var scenes = bridge();
    scenes.fill(2, 8, 1, 11, 4, 6, Scenes.STONE);
    scenes.fill(9, 12, 1, 24, 4, 6, Scenes.DARK);

    var legs = read(scenes).legs();

    assertEquals(2, legs.size());
    assertEquals(3, legs.getFirst().top());
    assertEquals(16, legs.getLast().top());
  }
}
