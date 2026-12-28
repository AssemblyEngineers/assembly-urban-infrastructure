package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// How far the blocks of a weir reach into its ground and its waters, on [WeirSite]. The straight
/// site has rock up to Y 64 to the crest's column and up to Y 60 past it, its lower water over a
/// bed at Y 58, and walls at z -2 and 2.
final class WeirReachTest {
  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  private static Map<Position, BlockState> planned(WeirSite site) {
    return WeirSite.planned(site.accept(site.solved()));
  }

  /// The block that the solve plans at a cell, or null where it leaves the cell as it is.
  private static String block(Map<Position, BlockState> planned, long x, long y, long z) {
    BlockState state = planned.get(at(x, y, z));
    return state == null ? null : state.block().substring("minecraft:".length());
  }

  @Test
  void theHeadWallRunsOutToANotchSomeColumnsPastItsEnd() {
    var site = WeirSite.straight();
    for (long x = -1; x <= 1; x++) {
      for (long y = 62; y <= 64; y++) {
        site.put(at(x, y, 5), WeirSite.AIR);
      }
    }

    assertEquals("stone_bricks", block(planned(site), 0, 63, 5));
  }

  @Test
  void theHeadWallCrossesWaterThatAnEarthworkStillHasToDigBesideIt() {
    var site = WeirSite.straight();
    // A channel that turns back to the crest's column at z 5, where rock stands now.
    site.channels.put(
        "head_water",
        new LockSite.Channel(
            List.of(at(-1, 0, 0), at(-10, 0, 0), at(-10, 0, 5), at(0, 0, 5)), 1, 64, 2, false));

    assertEquals("stone_bricks", block(planned(site), 0, 63, 5));
  }

  @Test
  void aWallInTheLowerWaterStartsAtItsSurface() {
    var site = WeirSite.straight();
    site.lake("tail_water", 1, 30, 9, 60, 2, false);

    Map<Position, BlockState> planned = planned(site);

    for (long z : new long[] {-2, 2}) {
      assertEquals("stone_bricks", block(planned, 1, 61, z), "z " + z);
      assertEquals(null, block(planned, 1, 60, z), "z " + z);
    }
  }

  @Test
  void theSillStandsFromTwoBlocksUnderTheLowerBed() {
    Map<Position, BlockState> planned = planned(WeirSite.straight());

    for (long z = -1; z <= 1; z++) {
      assertEquals("stone_bricks", block(planned, 0, 57, z), "z " + z);
      assertEquals(null, block(planned, 0, 56, z), "z " + z);
    }
  }

  @Test
  void groundOverTheWeirsTopIsCutFromOverTheSillAndTheFall() {
    var site = WeirSite.straight();
    // A hump 3 over the weir's top, which is at Y 65.
    site.ground = (x, z) -> (x == 0 || x == 1) && Math.abs(z) <= 1 ? 68 : x <= 0 ? 64 : 60;

    Map<Position, BlockState> planned = planned(site);

    for (long z = -1; z <= 1; z++) {
      assertEquals("air", block(planned, 0, 68, z), "over the sill at z " + z);
      assertEquals("air", block(planned, 1, 68, z), "over the fall at z " + z);
    }
  }
}
