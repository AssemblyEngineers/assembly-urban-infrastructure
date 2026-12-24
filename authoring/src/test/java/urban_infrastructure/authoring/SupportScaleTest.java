package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.SupportAsk.at;

import java.time.Duration;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;

/// Questions whose search of all rows together has to stay small.
class SupportScaleTest {
  @Test
  void searchesSixtyFourFixedRowsTogether() {
    // Two towers 257 apart, and 31 piers beside each of them, 4 stations from one another.
    var ask = SupportAsk.straight(522, SupportTerrain.flat(54));
    ask.rows.add(ask.pier(at(1, 4)));
    ask.rows.add(ask.pier(at(3, 4)));
    for (int i = 1; i <= 31; i++) {
      ask.rows.add(ask.pier(at(i, 128)));
      ask.rows.add(ask.pier(at(128 - i, 128)));
    }
    ask.maxSpan = OptionalLong.of(256);

    var placed = assertTimeoutPreemptively(Duration.ofSeconds(30), ask::placed);

    assertEquals(255, placed.longestSpan());
  }

  @Test
  void refusesTwoRepeatedRowsOnTwoThousandStations() {
    // Too few supports for max_span anywhere, though they reach every station, so the shortest
    // span has to be searched for.
    var ask = SupportAsk.straight(2000, SupportTerrain.flat(54));
    ask.rows.add(ask.bent(5, new Supports.Every(40, 10)));
    ask.rows.add(ask.bent(5, new Supports.Every(40, 10)));
    ask.maxSpan = OptionalLong.of(15);

    var refused = assertTimeoutPreemptively(Duration.ofSeconds(10), ask::refused);

    assertEquals("max_span", refused.reason());
  }

  /// A pier at a fraction of the structure that may move some stations.
  private static Supports.Row loosePier(
      SupportAsk ask, long numerator, long denominator, long within) {
    return ask.pier(new Supports.At(at(numerator, denominator).at(), within));
  }

  @Test
  void searchesFiveRowsThatMayMoveFar() {
    var ask = SupportAsk.straight(1000, SupportTerrain.flat(54));
    for (int i = 3; i <= 7; i++) {
      ask.rows.add(loosePier(ask, i, 10, 400));
    }
    ask.startAbutment = 2;
    ask.maxSpan = OptionalLong.of(200);

    var placed = assertTimeoutPreemptively(Duration.ofSeconds(20), ask::placed);

    assertEquals(200, placed.longestSpan());
  }

  @Test
  void searchesManyRowsThatReachOneAnothersPlaces() {
    // 32 piers around the middle that have to spread for max_span.
    var ask = SupportAsk.straight(400, SupportTerrain.flat(54));
    for (int i = 180; i < 212; i++) {
      ask.rows.add(loosePier(ask, i, 400, 40));
    }
    ask.maxSpan = OptionalLong.of(170);

    var placed = assertTimeoutPreemptively(Duration.ofSeconds(30), ask::placed);

    assertEquals(170, placed.longestSpan());
  }

  @Test
  void searchesManyMirroredPairsThatReachOneAnothersPlaces() {
    // 16 piers on either side of the middle, each the mirror image of one on the other.
    var ask = SupportAsk.straight(401, SupportTerrain.flat(54));
    for (int i = 181; i < 197; i++) {
      ask.rows.add(loosePier(ask, i, 401, 40));
      ask.rows.add(loosePier(ask, 401 - i, 401, 40));
    }
    ask.maxSpan = OptionalLong.of(170);

    var placed = assertTimeoutPreemptively(Duration.ofSeconds(30), ask::placed);

    assertTrue(placed.longestSpan() <= 170);
  }
}
