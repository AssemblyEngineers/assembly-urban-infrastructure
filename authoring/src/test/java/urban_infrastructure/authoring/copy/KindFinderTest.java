package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.Test;

class KindFinderTest {
  @Test
  void aDeckOverOpenAirIsABridge() {
    var scenes = new Scenes(0).deck(0, 40, 8, 0, 2);
    scenes.fill(10, 11, 1, 7, -1, 0, Scenes.STONE).fill(28, 29, 1, 7, -1, 0, Scenes.STONE);

    assertEquals(KindFinder.Kind.BRIDGE, KindFinder.find(scenes.scene()));
  }

  @Test
  void aViaductOnLongPiersIsStillABridgeWhereItSpans() {
    var scenes = new Scenes(0).fill(0, 40, 8, 8, -2, 2, Scenes.SLAB);
    scenes.fill(0, 17, 1, 7, -2, 2, Scenes.STONE).fill(23, 40, 1, 7, -2, 2, Scenes.STONE);

    assertEquals(KindFinder.Kind.BRIDGE, KindFinder.find(scenes.scene()));
  }

  @Test
  void columnsThatAllStandOnTheGroundAreAWall() {
    var scenes = new Scenes(0).fill(0, 30, 1, 6, 0, 1, Scenes.STONE);

    assertEquals(KindFinder.Kind.WALL, KindFinder.find(scenes.scene()));
  }

  @Test
  void aRoofOverAFloorWithAWallToOneSideOnlyIsNoTunnel() {
    var scenes = new Scenes(0).fill(0, 30, 1, 1, -3, 3, Scenes.SLAB);
    scenes.fill(0, 30, 2, 6, -3, -3, Scenes.STONE).fill(0, 30, 7, 7, -3, 3, Scenes.STONE);

    assertNotEquals(KindFinder.Kind.TUNNEL, KindFinder.find(scenes.scene()));
  }

  @Test
  void aRoofOverAFloorOnTheGroundIsATunnel() {
    var scenes = new Scenes(0).fill(0, 30, 1, 1, -3, 3, Scenes.SLAB);
    scenes.fill(0, 30, 2, 6, -3, -3, Scenes.STONE).fill(0, 30, 2, 6, 3, 3, Scenes.STONE);
    scenes.fill(0, 30, 7, 7, -3, 3, Scenes.STONE);

    assertEquals(KindFinder.Kind.TUNNEL, KindFinder.find(scenes.scene()));
  }
}
