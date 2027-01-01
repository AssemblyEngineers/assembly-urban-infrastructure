package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

class BoxReaderTest {
  private static BoxReader.Read read(SurveySite site) {
    return BoxReader.read(site.problem(), SurveySite.job());
  }

  @Test
  void theNaturalGroundAndWhatGrowsOnItAreNotBuilt() {
    var site = new SurveySite().fill(box(0, -8, -8, 40, 0, 8), "stone");
    site.fill(box(3, 1, 0, 3, 4, 0), "oak_log").fill(box(5, 1, 0, 5, 3, 0), "stone_bricks");

    var scene = read(site).scene();

    assertEquals(3, scene.built().size());
    assertEquals(Ground.ROCK, scene.world().apply(new Position(0, 0, 0)));
  }

  @Test
  void aTrackRailIsLeftOutAndSaidSo() {
    var site = new SurveySite().fill(box(0, 5, 0, 9, 5, 0), "stone_bricks");
    site.fill(box(0, 6, 0, 9, 6, 0), "rail");

    var read = read(site);

    assertEquals(10, read.scene().built().size());
    assertTrue(
        read.notes().getFirst().startsWith("Blocks of track rail left out: 10,"),
        read.notes().toString());
  }

  @Test
  void aBlockTheRegistryDoesNotHaveStopsWithItsPlace() {
    var site = new SurveySite().fill(box(2, 5, 1, 2, 5, 1), "odd").unknown("odd");

    var stop = assertThrows(Unreadable.class, () -> read(site));

    assertTrue(stop.getMessage().contains("minecraft:odd"), stop.getMessage());
    assertEquals(box(2, 5, 1, 2, 5, 1), stop.box());
  }

  @Test
  void aBoxPastTheSitesBoundsIsReadAsFarAsTheyGo() {
    var site = new SurveySite().fill(box(60, 5, 0, 70, 5, 0), "stone_bricks");
    site.surveyed(box(50, 0, -8, 90, 10, 8));

    var read = read(site);

    assertEquals(4, read.scene().built().size());
    assertTrue(
        read.notes().getFirst().contains("past the assembly's bounds"), read.notes().toString());
  }
}
