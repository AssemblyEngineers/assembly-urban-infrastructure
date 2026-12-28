package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Weirs drawn plainly, straight and on a slant: each that solves is built and flooded by the
/// game's rules, and water from its crest has to lie on the lower water.
final class WeirSlantTest {
  private static final long UPPER = 64;

  /// How far the two channels run past the weir.
  private static final long REACH = 20;

  private record Drawing(long crest, long clear, long drop, long length, long aside) {
    /// The channels are two wider than the weir, the lower one starting where the path ends.
    WeirSite site() {
      var site = new WeirSite();
      long low = UPPER - drop;
      site.channels.put(
          "head_water",
          new LockSite.Channel(List.of(at(-REACH, 0), at(-1, 0)), clear + 2, UPPER, 2, false));
      site.channels.put(
          "tail_water",
          new LockSite.Channel(
              List.of(at(length, aside), at(length + REACH, aside)), clear + 2, low, 2, false));
      site.types = "\nweir_type drawn { clear_width = " + clear + " crest = " + crest + " }\n";
      site.weir.put("type", "drawn");
      site.weir.put("path", List.of(new Position(0, UPPER, 0), new Position(length, low, aside)));
      site.weir.put("upper", "head_water");
      site.weir.put("lower", "tail_water");
      site.ground = (x, _) -> x <= 0 ? UPPER : Math.max(low, UPPER - x);
      return site;
    }

    private static Position at(long x, long z) {
      return new Position(x, 0, z);
    }

    /// Whether water that runs lies just over a source of the lower water once the built weir has
    /// flooded.
    boolean arrives(WeirSite site) {
      long low = UPPER - drop;
      long side = clear + Math.abs(aside) + 6;
      var water =
          site.flooded(
              new Position(-REACH - 2, low - 4, -side),
              new Position(length + REACH + 2, UPPER + 4, side));
      return water.cells().stream()
          .anyMatch(over ->
              over.y() == low + 1
                  && over.x() >= 1
                  && water.runs(over)
                  && WeirSite.WATER.equals(site.now(new Position(over.x(), low, over.z()))));
    }
  }

  /// Builds the drawings that solve, and names those whose water does not arrive.
  private static List<Drawing> dry(List<Drawing> drawings, List<Drawing> solved) {
    var dry = new ArrayList<Drawing>();
    for (Drawing drawing : drawings) {
      WeirSite site = drawing.site();
      Outcome outcome = site.solve();
      if (outcome instanceof Solution solution) {
        solved.add(drawing);
        var file = site.accept(solution);
        site.dig();
        site.build(file);
        if (!drawing.arrives(site)) {
          dry.add(drawing);
        }
      }
    }
    return dry;
  }

  private static List<Drawing> table(long[] asides) {
    var drawings = new ArrayList<Drawing>();
    for (long crest : new long[] {1, 2}) {
      for (long clear : new long[] {1, 3, 5}) {
        for (long drop : new long[] {1, 2, 4, 6}) {
          for (long length : new long[] {4, 6, 8, 10}) {
            for (long aside : asides) {
              if (Math.abs(aside) <= length) {
                drawings.add(new Drawing(crest, clear, drop, length, aside));
              }
            }
          }
        }
      }
    }
    return drawings;
  }

  @Test
  void theWaterOfEveryPlainWeirArrivesInTheLowerWater() {
    var solved = new ArrayList<Drawing>();

    List<Drawing> dry = dry(table(new long[] {0, 1, 2, 3, 4, 6, 8}), solved);

    assertEquals(List.of(), dry.stream().limit(12).toList(), dry.size() + " of " + solved.size());
    assertTrue(solved.size() >= 400, "solved " + solved.size());
  }

  /// A slant to the other side is not the mirror image: a middle halfway between two columns goes
  /// to the same one on both sides, so the steps fall in other rows.
  @Test
  void aSlantToTheOtherSideKeepsWaterToTheEndToo() {
    var solved = new ArrayList<Drawing>();

    List<Drawing> dry = dry(table(new long[] {-1, -2, -3, -4, -6, -8}), solved);

    assertEquals(List.of(), dry.stream().limit(12).toList(), dry.size() + " of " + solved.size());
    assertTrue(solved.size() >= 330, "solved " + solved.size());
  }

  @Test
  void theReviewedSlantsKeepWaterToTheEnd() {
    var reviewed =
        List.of(
            new Drawing(1, 3, 6, 8, 4),
            new Drawing(1, 3, 4, 6, 3),
            new Drawing(1, 3, 2, 6, 6),
            new Drawing(1, 3, 1, 6, 3),
            new Drawing(1, 1, 4, 10, 8));
    var solved = new ArrayList<Drawing>();

    assertEquals(List.of(), dry(reviewed, solved));
  }
}
