package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongBinaryOperator;
import java.util.function.LongPredicate;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// Bridges of each built-in type solved over uneven ground, for the tests that hold Studio to what
/// the solver's review says of them. It stands in this package to reach the authoring tests' sites.
public final class UnevenBridges {
  private static final List<String> TYPES =
      List.of(
          "std_piers",
          "std_bents",
          "std_flared",
          "std_beam",
          "std_arch",
          "std_truss",
          "std_suspension");

  private UnevenBridges() {}

  /// @param review the solve's summary
  /// @param solved the solved file's payload
  public record Solve(String name, String review, byte[] solved) {}

  /// The three ways a support can meet the rock ridge under its cap: the cap rests on it, one leg
  /// is in it, and the support was moved there and then rests on it.
  public static List<Solve> ridges() {
    BridgeSite kept = BridgeSolverTest.overARidge(-9, 9);
    kept.bridge.put("keep", List.of(new Box(new Position(26, 0, -9), new Position(27, 63, 9))));
    return List.of(
        solve("cap on rock", BridgeSolverTest.overARidge(-9, 9)),
        solve("left leg in rock", BridgeSolverTest.overARidge(-9, 0)),
        solve("moved with the cap on rock", kept));
  }

  /// Two bents whose caps each rest on a ridge of rock, so that both are told from their caps.
  public static Solve twoCaps() {
    BridgeSite site = BridgeSite.straight("std_bents", 40);
    site.ground = (x, _) -> x >= 11 && x <= 17 || x >= 23 && x <= 29 ? 61 : valley(x, 40);
    return solve("two caps on rock", site);
  }

  /// Bents over lines of odd length with rock under the cap of the middle one, which two first
  /// stations have as their middle.
  public static List<Solve> oddMiddles() {
    var found = new ArrayList<Solve>();
    for (long length : new long[] {23, 25, 27, 29, 43, 51}) {
      found.add(solve("length " + length, middle(length)));
    }
    return found;
  }

  /// The shortest of them with a keep box that moves the bent one station along, and one that moves
  /// it one station back.
  public static List<Solve> movedFromAnOddMiddle() {
    var found = new ArrayList<Solve>();
    for (long keep : new long[] {11, 12}) {
      BridgeSite site = middle(23);
      var box = new Box(new Position(keep, 0, -9), new Position(keep, 63, 9));
      site.bridge.put("keep", List.of(box));
      found.add(solve("length 23 keep " + keep, site));
    }
    return found;
  }

  private static BridgeSite middle(long length) {
    BridgeSite site = BridgeSite.straight("std_bents", length);
    site.ground = (x, _) -> Math.abs(2 * x - length) <= 7 ? 61 : valley(x, length);
    return site;
  }

  /// Bents with `spacing = fixed`, wanted over the stations 5, 17 and 29 and the one after each:
  /// one that a keep box moves over a valley, one under whose cap a ridge of rock stands, and that
  /// one moved back along the ridge.
  public static List<Solve> fromAStart() {
    BridgeSite moved = started(x -> false);
    moved.bridge.put("keep", List.of(new Box(new Position(17, 0, -9), new Position(17, 63, 9))));
    LongPredicate ridge = x -> x >= 25 && x <= 34;
    BridgeSite shifted = started(ridge);
    shifted.bridge.put("keep", List.of(new Box(new Position(30, 0, -9), new Position(30, 63, 9))));
    return List.of(
        solve("moved from a start", moved),
        solve("a start with the cap on rock", started(ridge)),
        solve("moved from a start with the cap on rock", shifted));
  }

  private static BridgeSite started(LongPredicate ridge) {
    BridgeSite site = BridgeSite.straight("started", 40);
    site.types =
        TypeSources.library()
            + """
            bridge_type started {
              guides = [{ name = edge side = both }]
              supports = [
                { part = leg every = 12 spacing = fixed start = 5 side = both cap = cap
                  cap_deep = 2 footing = footing }
              ]
            }
            """;
    site.ground = (x, _) -> ridge.test(x) ? 61 : valley(x, 40);
    return site;
  }

  /// Bents wanted at the last station, where a ridge of rock stands under their cap: one that a
  /// start and a spacing count to there, and one that `at` stands there.
  public static List<Solve> atTheLastStation() {
    return List.of(
        solve("counted to the last station", ended("every = 8 spacing = fixed")),
        solve("at the last station", ended("at = 1")));
  }

  private static BridgeSite ended(String places) {
    BridgeSite site = BridgeSite.straight("ended", 48);
    site.types =
        TypeSources.library()
            + """
            bridge_type ended {
              guides = [{ name = edge side = both }]
              supports = [
                { part = leg %s long = 1 side = both cap = cap cap_deep = 2 footing = footing }
              ]
            }
            """
                .formatted(places);
    site.ground = (x, _) -> x >= 41 ? 61 : 40;
    return site;
  }

  /// Two entries that want a support at one station, which a keep box moves to two others.
  public static Solve twoAtOneStation() {
    BridgeSite site = BridgeSite.straight("mine", 84);
    site.types =
        TypeSources.library()
            + """
            bridge_type mine {
              guides = [{ name = edge side = both }]
              supports = [
                { part = pier every = 15 long = 4 cap = cap cap_deep = 2
                  footing = footing bearing = ground },
                { part = pier at = 1/3 within = 4 long = 4 cap = cap cap_deep = 2 cap_out = 1
                  side = both }
              ]
            }
            """;
    // It carries a road from its second column.
    site.road.put("line", List.of(new Position(-1, 64, 0), new Position(87, 64, 0)));
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.bridge.put("from", 1L);
    site.bridge.put("keep", List.of(new Box(new Position(31, 0, 0), new Position(33, 51, 9))));
    return solve("two entries at one station", site);
  }

  /// Every type at some lengths over grounds that step, slope across and rise to the deck, with a
  /// keep box here and there. Those that have no layout are left out.
  public static List<Solve> everyType() {
    var found = new ArrayList<Solve>();
    for (String type : TYPES) {
      for (long length : new long[] {14, 30, 40, 64, 96}) {
        for (int ground = 0; ground < 6; ground++) {
          for (long keep : new long[] {0, length / 2, length * 2 / 3}) {
            BridgeSite site = BridgeSite.straight(type, length);
            site.ground = ground(ground, length);
            if (keep > 0) {
              var box = new Box(new Position(keep, 0, -9), new Position(keep + 1, 55, 9));
              site.bridge.put("keep", List.of(box));
            }
            if (site.solve() instanceof Solution) {
              String name = type + " " + length + " ground " + ground + " keep " + keep;
              found.add(solve(name, site));
            }
          }
        }
      }
    }
    return found;
  }

  private static LongBinaryOperator ground(int which, long length) {
    return switch (which) {
      // A valley with rock up to the deck across the whole of it, a third of the way.
      case 0 -> (x, _) -> x >= length / 3 && x <= length / 3 + 5 ? 63 : valley(x, length);
      // The same under the left side alone.
      case 1 -> (x, z) -> x >= length / 2 && x <= length / 2 + 7 && z <= 0 ? 62 : valley(x, length);
      // Ground that slopes across the line.
      case 2 -> (x, z) -> Math.max(40, Math.min(63, valley(x, length) + 3 * z + 6));
      // Steps along the line.
      case 3 -> (x, _) -> Math.max(valley(x, length), 48 + Math.floorMod(x, 17L) / 4 * 5);
      // A ridge under each side by turns.
      case 4 ->
          (x, z) ->
              Math.floorMod(x, 24L) < 6 && z >= -1 == Math.floorMod(x, 48L) < 24
                  ? 61
                  : valley(x, length);
      default -> (x, _) -> valley(x, length);
    };
  }

  private static long valley(long x, long length) {
    return Math.max(40, Math.max(63 - x, 63 - (length - x)));
  }

  private static Solve solve(String name, BridgeSite site) {
    Solution solution = site.solved();
    var data = solution.data().duplicate();
    var bytes = new byte[data.remaining()];
    data.get(bytes);
    return new Solve(name, solution.summary(), bytes);
  }
}
