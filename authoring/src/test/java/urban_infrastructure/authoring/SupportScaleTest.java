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
    var ask = SupportAsk.straight(2000, SupportTerrain.flat(54)).keep(900, 1100);
    ask.rows.add(ask.bent(5, new Supports.Every(40, 20)));
    ask.rows.add(ask.bent(5, new Supports.Every(40, 20)));
    ask.maxSpan = OptionalLong.of(60);

    var refused = assertTimeoutPreemptively(Duration.ofSeconds(10), ask::refused);

    assertEquals("max_span", refused.reason());
  }

  /// A pier at a fraction of the structure that may move 40 stations.
  private static Supports.Row loosePier(SupportAsk ask, long numerator, long denominator) {
    return ask.pier(new Supports.At(at(numerator, denominator).at(), 40));
  }

  @Test
  void searchesManyRowsThatReachOneAnothersPlaces() {
    // 32 piers around the middle that have to spread for max_span.
    var ask = SupportAsk.straight(400, SupportTerrain.flat(54));
    for (int i = 180; i < 212; i++) {
      ask.rows.add(loosePier(ask, i, 400));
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
      ask.rows.add(loosePier(ask, i, 401));
      ask.rows.add(loosePier(ask, 401 - i, 401));
    }
    ask.maxSpan = OptionalLong.of(170);

    var placed = assertTimeoutPreemptively(Duration.ofSeconds(30), ask::placed);

    assertTrue(placed.longestSpan() <= 170);
  }
}
