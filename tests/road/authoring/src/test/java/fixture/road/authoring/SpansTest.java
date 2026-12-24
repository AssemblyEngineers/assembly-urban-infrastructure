package fixture.road.authoring;

import static fixture.road.authoring.TestSite.corner;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The spans the stand-in road saves: the deck of every station that does not stand on the ground,
/// each column by its nearest station.
final class SpansTest {
  /// A deck one block above the top of the ground.
  private static final long DECK = TestSite.GROUND + 1;

  /// A level road along x with no ground under stations 3 to 5.
  private static TestSite valley() {
    var site = new TestSite(List.of(corner(0, DECK, 0), corner(8, DECK, 0)), 3);
    for (int x = 3; x <= 5; x++) {
      site.ground(x, 0, 0);
    }
    return site;
  }

  private static Box box(long x, long z, long toX, long toZ) {
    return new Box(new Position(x, DECK, z), new Position(toX, DECK, toZ));
  }

  @Test
  void aStretchOffTheGroundIsOneBoxNamedByItsFirstAndLastStation() {
    assertEquals(List.of(new Form.Span(box(3, -1, 5, 1), "stations 3 to 5")), valley().spans());
  }

  @Test
  void theFormationHasTheColumnsThatNoSpanHas() {
    List<Integer> pinned = valley().rows().stream().map(Formation.Row::x).distinct().toList();

    assertEquals(List.of(0, 1, 2, 6, 7, 8), pinned);
  }

  @Test
  void eachUnbrokenStretchHasALabelOfItsOwn() {
    TestSite site = valley().ground(7, 0, 0).ground(0, 0, 0);

    List<String> labels = site.spans().stream().map(Form.Span::label).toList();

    assertEquals(List.of("station 0", "stations 3 to 5", "station 7"), labels);
  }

  @Test
  void aRoadThatStandsEverywhereHasNoSpan() {
    var site = new TestSite(List.of(corner(0, DECK, 0), corner(8, DECK, 0)), 3);

    assertEquals(List.of(), site.spans());
  }

  @Test
  void aRoadSolvedAgainOverWhatWasBuiltUnderItHasTheSameSpans() {
    TestSite site = valley();
    List<Form.Span> before = site.spans();
    for (int x = 3; x <= 5; x++) {
      site.built(x, DECK - 1, 0).built(x, DECK - 2, 0).built(x, DECK, 0);
    }

    assertEquals(before, site.spans());
  }

  @Test
  void aStretchWhoseColumnsAllBelongToEarlierStationsIsLeftOut() {
    var loop =
        List.of(
            corner(2, DECK, 0),
            corner(10, DECK, 0),
            corner(10, DECK, 8),
            corner(0, DECK, 8),
            corner(0, DECK, 0),
            corner(8, DECK, 0));
    TestSite site = new TestSite(loop, 3).ground(5, 0, 0);

    List<String> labels = site.spans().stream().map(Form.Span::label).distinct().toList();

    assertEquals(List.of("station 3"), labels);
  }

  @Test
  void coversExactlyTheColumnsOfItsStationsOnASlant() {
    var line = List.of(corner(0, DECK, 0), corner(8, DECK, 0), corner(30, DECK, 13));

    assertCoversExactly(new TestSite(line, 5), 5, 17);
    assertCoversExactly(new TestSite(line, 5), 0, 1);
  }

  @Test
  void coversExactlyTheColumnsOfItsStationsOnACurveAndItsClimb() {
    var line =
        List.of(
            corner(0, DECK, 0),
            corner(18, DECK + 3, 0),
            corner(30, DECK + 3, 0),
            corner(30, DECK + 3, 20));

    assertCoversExactly(new TestSite(line, 5).radius(0L, 8L), 20, 35);
    assertCoversExactly(new TestSite(line, 5).radius(0L, 8L), 6, 14);
  }

  @Test
  void coversExactlyTheColumnsOfAClimbAlongZ() {
    var line = List.of(corner(0, DECK, 0), corner(0, DECK + 3, 18), corner(0, DECK + 3, 30));

    assertCoversExactly(new TestSite(line, 5), 0, 30);
  }

  @Test
  void coversNoColumnBetweenTheLegsOfAUTurn() {
    var alongZ =
        List.of(corner(0, DECK, 0), corner(0, DECK, 16), corner(10, DECK, 16), corner(10, DECK, 0));
    var alongX =
        List.of(corner(0, DECK, 0), corner(16, DECK, 0), corner(16, DECK, 10), corner(0, DECK, 10));

    assertCoversExactly(new TestSite(alongZ, 5), 0, 42);
    assertCoversExactly(new TestSite(alongX, 5), 0, 42);
  }

  /// Takes the ground away under the stations from `first` to `last` alone, and checks that the
  /// span holds the columns whose nearest station is one of them, at its height, that the formation
  /// has the others and that no column is in both.
  private static void assertCoversExactly(TestSite site, int first, int last) {
    Course course = Course.lay(Design.read(site.element(), site.bounds), site.bounds);
    List<Position> stations = course.stations();
    for (int station = 0; station < stations.size(); station++) {
      Position at = stations.get(station);
      boolean off = station >= first && station <= last;
      int top = off ? 0 : (int) at.y() - 1;
      site.ground((int) at.x(), (int) at.z(), top);
    }
    var span = new HashSet<Position>();
    var rest = new HashSet<Position>();
    for (Position column : course.columns()) {
      int nearest = nearest(column, stations);
      if (nearest >= first && nearest <= last) {
        span.add(new Position(column.x(), stations.get(nearest).y(), column.z()));
      } else {
        rest.add(new Position(column.x(), 0, column.z()));
      }
    }

    List<Form.Span> spans = site.spans();

    String label = "stations " + first + " to " + last;
    assertEquals(List.of(label), spans.stream().map(Form.Span::label).distinct().toList());
    assertEquals(span, cells(spans));
    var pinned = new HashSet<Position>();
    for (Formation.Row row : site.rows()) {
      pinned.add(new Position(row.x(), 0, row.z()));
    }
    assertEquals(rest, pinned);
  }

  private static int nearest(Position column, List<Position> stations) {
    int nearest = 0;
    for (int station = 1; station < stations.size(); station++) {
      if (squared(column, stations.get(station)) < squared(column, stations.get(nearest))) {
        nearest = station;
      }
    }
    return nearest;
  }

  private static long squared(Position from, Position to) {
    long x = from.x() - to.x();
    long z = from.z() - to.z();
    return x * x + z * z;
  }

  /// The cells of the spans, each of which is in one box alone.
  private static Set<Position> cells(List<Form.Span> spans) {
    var cells = new HashSet<Position>();
    for (Form.Span span : spans) {
      Box box = span.box();
      for (long x = box.min().x(); x <= box.max().x(); x++) {
        for (long y = box.min().y(); y <= box.max().y(); y++) {
          for (long z = box.min().z(); z <= box.max().z(); z++) {
            assertTrue(cells.add(new Position(x, y, z)), "two boxes hold " + x + " " + y + " " + z);
          }
        }
      }
    }
    return cells;
  }
}
