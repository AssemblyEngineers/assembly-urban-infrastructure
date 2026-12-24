package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static urban_infrastructure.authoring.SupportAsk.stations;
import static urban_infrastructure.authoring.SupportAsk.surface;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The "portal bents", "road below" and "low soffit" cases, over the ground that
/// `tests/proof/terrain.py` makes for them, with `std_bents` under a deck 9 wide.
class SupportFixtureTest {
  private static final long Z = 24;

  /// The valley with its floor at a height and a road from one x to another, which is a block
  /// higher from z 27 on. A river runs from x 72 to 79, its water 2 under the floor.
  private static SupportTerrain valley(long floor, long road0, long road1) {
    var land =
        new SupportTerrain((x, _) ->
            Math.max(floor, Math.max(13 - Math.max(0, x - 14) / 2, 13 - Math.max(0, 113 - x) / 2)));
    long level = floor - 2;
    return land.fill(road0, road1, floor, floor, 27, 47, "dirt")
        .fill(road0, road1, floor, floor, 0, 26, "gray_concrete")
        .fill(road0, road1, floor + 1, floor + 1, 27, 47, "gray_concrete")
        .fill(72, 79, level - 3, level - 3, 0, 47, "gravel")
        .fill(72, 79, level - 2, level, 0, 47, "water")
        .fill(72, 79, level + 1, floor, 0, 47, "air");
  }

  private static SupportAsk bridge(
      SupportTerrain land, long floor, long road0, long road1, long x0, long x1, long deck) {
    StructureLine line =
        TypeSite.line(
            List.of(new Position(x0, deck, Z), new Position(x1, deck, Z)), List.of(0L, 0L));
    var ask = new SupportAsk(line, deck, 9, land);
    ask.rows.add(ask.bent(9, new Supports.Every(12, 6)));
    var road = new ArrayList<>(surface(road0, road1, floor, 0, 26));
    road.addAll(surface(road0, road1, floor + 1, 27, 47));
    return ask.road(road);
  }

  @Test
  void portalBentsStandAtTheirPlaces() {
    var placed = bridge(valley(0, 48, 55), 0, 48, 55, 10, 117, 14).placed();

    // Stations of the line, 10 less than x. Each bent covers two, and its middle is the one nearer
    // the middle of the bridge.
    assertEquals(List.of(12, 24, 36, 48, 59, 71, 83, 95), stations(placed));
    assertEquals(true, placed.places().stream().allMatch(bent -> bent.move() == 0));
    assertEquals(
        List.of(OptionalLong.of(8), OptionalLong.of(8)), placed.places().get(0).footings());
    assertEquals(
        List.of(OptionalLong.of(-2), OptionalLong.of(-2)), placed.places().get(3).footings());
    assertEquals(10, placed.longestSpan());
  }

  @Test
  void theBentInTheRoadBelowIsLeftOut() {
    var placed = bridge(valley(8, 51, 65), 8, 51, 65, 10, 117, 14).placed();

    assertEquals(List.of(12, 24, 36, 59, 71, 83, 95), stations(placed));
    Supports.Place out = placed.places().get(3);
    assertEquals(true, out.leftOut());
    assertEquals(48, out.station());
    assertEquals("over_road", out.reason());
    assertEquals(Optional.of(new Name("road")), out.crossed());
    assertEquals(22, placed.longestSpan());
  }

  @Test
  void theLowSoffitStopsAtTheHigherSideOfTheRoad() {
    Supports.Rejection rejection = bridge(valley(0, 48, 55), 0, 48, 55, 33, 94, 5).refused();

    assertEquals("clearance", rejection.reason());
    assertEquals(Optional.of(new Name("road")), rejection.crossed());
    assertEquals(new Box(new Position(48, 1, 27), new Position(55, 1, 28)), rejection.box());
    assertEquals(15, rejection.station());
  }
}
