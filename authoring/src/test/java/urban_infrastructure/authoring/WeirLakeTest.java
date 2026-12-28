package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;

/// A weir in a lake of the world, moved after its water has run. The lake reaches from x -20 to x
/// 23 with its surface at Y 64, over a bed at Y 61, and the lower water starts at x 25 at Y 58.
final class WeirLakeTest {
  private static final Position FROM = new Position(-20, 55, -10);
  private static final Position TO = new Position(32, 67, 10);

  private static WeirSite lake() {
    var site = new WeirSite();
    for (long x = -20; x <= 23; x++) {
      for (long y = 62; y <= 64; y++) {
        for (long z = -8; z <= 8; z++) {
          site.blocks.put(new Position(x, y, z), WeirSite.WATER);
        }
      }
    }
    site.channel("tail_water", 25, 40, 58, true);
    site.ground = (x, z) -> x >= 25 ? 58 : x == 24 || Math.abs(z) > 8 ? 64 : 61;
    return site;
  }

  private static void draw(WeirSite site, long first) {
    site.weir.put("path", List.of(new Position(first, 64, 0), new Position(31, 64, 0)));
  }

  /// Solves, builds and lets the water run.
  private static Solved built(WeirSite site) {
    Solved solved = site.accept(site.solved());
    site.build(solved);
    site.flooded(FROM, TO).changed().forEach(site::put);
    return solved;
  }

  private static Map<Position, BlockState> standing(WeirSite site) {
    var all = new LinkedHashMap<Position, BlockState>();
    for (long x = FROM.x(); x <= TO.x(); x++) {
      for (long y = FROM.y(); y <= TO.y(); y++) {
        for (long z = FROM.z(); z <= TO.z(); z++) {
          var at = new Position(x, y, z);
          all.put(at, site.now(at));
        }
      }
    }
    return all;
  }

  /// The crest moved back to the lake's edge is where the lake is meant to pour, and the lake's own
  /// cells that the weir had dug are its sources again, as though it had never stood further in.
  @Test
  void aWeirMovedBackToTheLakesEdgeLeavesTheWorldOfOneDrawnThere() {
    WeirSite fresh = lake();
    draw(fresh, 24);
    built(fresh);
    for (long first : new long[] {23, 22}) {
      for (int solvesBetween : new int[] {0, 1}) {
        WeirSite site = lake();
        draw(site, first);
        built(site);
        // A solve without a change sees the water that has run, and keeps what it knows of the
        // lake.
        for (int again = 0; again < solvesBetween; again++) {
          built(site);
        }
        draw(site, 24);
        built(site);
        built(site);
        assertEquals(standing(fresh), standing(site), "from " + first + " after " + solvesBetween);
      }
    }
  }
}
