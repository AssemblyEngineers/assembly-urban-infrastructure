package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Which station of a line each column beside it belongs to.
final class AbreastTest {
  private static Position at(long x, long z) {
    return new Position(x, 0, z);
  }

  private static Abreast of(List<Position> corners, List<Long> radii, List<Position> stations) {
    return new Abreast(corners, radii, stations, 0, stations.size() - 1);
  }

  @Test
  void givesAColumnAsNearTwoStationsToTheEarlier() {
    List<Position> diagonal = List.of(at(0, 0), at(1, 1), at(2, 2));
    Abreast abreast = of(List.of(at(0, 0), at(2, 2)), List.of(0L, 0L), diagonal);

    assertEquals(0, abreast.station(at(1, 0)));
    assertEquals(1, abreast.station(at(2, 1)));
  }

  @Test
  void givesTheColumnOfAStationsOwnCellToThatStation() {
    // Both stations are abreast of one place on the line.
    Abreast abreast =
        of(List.of(at(0, 0), at(4, 0)), List.of(0L, 0L), List.of(at(2, 0), at(2, 1), at(4, 0)));

    assertEquals(1, abreast.station(at(2, 1)));
    assertEquals(0, abreast.station(at(2, 2)));
  }

  @Test
  void followsTheArcOfARoundedCorner() {
    List<Position> path = List.of(at(0, 0), at(10, 0), at(10, 10));
    List<Long> radii = List.of(0L, 6L, 0L);
    List<Position> stations = LaidLine.of(path, radii).stations();
    Abreast abreast = of(path, radii, stations);

    // Seen from the corner as it is written, this column is abreast of x 7 on the first leg.
    assertEquals(abreast.station(at(8, 2)), abreast.station(at(7, 3)));
  }
}
