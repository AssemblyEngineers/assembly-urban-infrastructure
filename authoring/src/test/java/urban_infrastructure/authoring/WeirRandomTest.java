package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;

/// Random weirs on random ground. Each that solves is built into its world, which is then flooded
/// by the game's rules, a little more freely than the game: water may come to stand only between
/// the two points of the path, or over the crest where that is longer, and within the weir's width
/// of the line between them, and past the crest the plan takes no water of either canal. Sources
/// stay, an empty cell beside two sources over a block or a source becomes one, water runs down,
/// and otherwise up to 7 to the side.
final class WeirRandomTest {
  private static final int SITES = 500;
  private static final long UPPER = 64;

  /// How far the canals run past the weir.
  private static final long REACH = 14;

  /// One random site. `u` runs along the canal and `w` across it.
  private static final class Case {
    final Random random;
    final boolean alongZ;
    final boolean reversed;
    final long drop;
    final long upperDepth;
    final long lowerDepth;
    final long upperWidth;
    final long lowerWidth;
    final long clear;
    final long crest;

    /// Where the lower water starts, and where the path ends in it.
    final long foot;

    final long length;
    final long aside;
    final boolean built;
    final boolean named;
    final Map<Long, Long> bumps = new HashMap<>();
    final WeirSite site = new WeirSite();

    Case(long seed) {
      random = new Random(seed);
      alongZ = random.nextBoolean();
      reversed = random.nextBoolean();
      drop = 1 + random.nextInt(random.nextBoolean() ? 6 : 24);
      upperDepth = 1 + random.nextInt(3);
      lowerDepth = 1 + random.nextInt(3);
      upperWidth = 1 + 2 * random.nextInt(5);
      lowerWidth = 1 + 2 * random.nextInt(5);
      clear = 1 + random.nextInt(7);
      crest = 1 + random.nextInt(3);
      foot = random.nextBoolean() ? 1 : 1 + random.nextInt(24);
      length = Math.max(2, foot + random.nextInt(4));
      aside = random.nextInt(4) == 0 ? random.nextInt((int) Math.min(length, 5) + 1) : 0;
      built = random.nextBoolean();
      named = !built || random.nextBoolean();
      design();
      ground();
      strew();
    }

    private void design() {
      long low = UPPER - drop;
      site.types =
          "\nweir_type drawn { clear_width = "
              + clear
              + " crest = "
              + crest
              + " thick = "
              + (1 + random.nextInt(3))
              + " margin = "
              + (1 + random.nextInt(2))
              + (random.nextInt(4) == 0 ? " bearing = ground" : "")
              + " }\n";
      site.weir.put("type", "drawn");
      var path = new ArrayList<>(List.of(at(0, UPPER, 0), at(length, UPPER, aside)));
      if (reversed) {
        java.util.Collections.reverse(path);
      }
      site.weir.put("path", path);
      site.channels.put(
          "head_water",
          new LockSite.Channel(
              List.of(at(-REACH, 0, 0), at(-1, 0, 0)), upperWidth, UPPER, upperDepth, built));
      site.channels.put(
          "tail_water",
          new LockSite.Channel(
              List.of(at(foot, 0, aside), at(foot + REACH + 4, 0, aside)),
              lowerWidth,
              low,
              lowerDepth,
              built));
      if (named) {
        site.weir.put("upper", "head_water");
        site.weir.put("lower", "tail_water");
      }
    }

    /// The banks, higher than their water here and there.
    private void ground() {
      long low = UPPER - drop;
      for (int i = random.nextInt(12); i > 0; i--) {
        bumps.put(key(spot(-6, length + 6), spot(-12, 12)), (long) 1 + random.nextInt(2));
      }
      long slope = random.nextInt(3) == 0 ? 1 : drop;
      site.ground =
          (x, z) -> {
            long u = alongZ ? z : x;
            long w = alongZ ? x : z;
            long level = u <= 0 ? UPPER : Math.max(low, UPPER - u * slope);
            return level + bumps.getOrDefault(key(u, w), 0L);
          };
    }

    /// Caves under the ground and soil that falls.
    private void strew() {
      long low = UPPER - drop;
      for (int i = random.nextInt(5) == 0 ? 1 + random.nextInt(6) : 0; i > 0; i--) {
        long u = spot(-4, length + 4);
        long w = spot(-10, 10);
        long y = low - lowerDepth - 1 - random.nextInt(8);
        for (long du = 0; du < 2; du++) {
          for (long dw = 0; dw < 2; dw++) {
            site.blocks.put(at(u + du, y, w + dw), WeirSite.AIR);
          }
        }
      }
      if (random.nextInt(4) == 0) {
        var sand = new BlockState("minecraft:sand", Map.of());
        for (int i = 1 + random.nextInt(8); i > 0; i--) {
          long u = spot(1, length);
          long w = spot(-10, 10);
          Position at = at(u, Math.max(low, UPPER - u), w);
          // In a canal's water the earthwork that fills it takes the sand away.
          boolean wet =
              site.channels.values().stream()
                  .anyMatch(one -> one.covers(at.x(), at.z()) && at.y() <= one.level());
          if (!wet) {
            site.blocks.put(at, sand);
          }
        }
      }
    }

    private long spot(long from, long to) {
      return from + random.nextInt((int) (to - from) + 1);
    }

    private static long key(long u, long w) {
      return u * 1000 + w;
    }

    Position at(long u, long y, long w) {
      return alongZ ? new Position(w, y, u) : new Position(u, y, w);
    }

    /// Whether water may stand in a cell of the finished world: in a canal as it was, or between
    /// the two points of the path, within half the width of the weir of the line between them. A
    /// crest longer than the path reaches past its second point, and the fall is just past it.
    boolean allowed(Position at) {
      long u = alongZ ? at.z() : at.x();
      long w = alongZ ? at.x() : at.z();
      for (LockSite.Channel channel : site.channels.values()) {
        if (channel.covers(at.x(), at.z())
            && at.y() > channel.level() - channel.depth()
            && at.y() <= channel.level()) {
          return true;
        }
      }
      return u >= 0
          && u <= Math.max(length, crest)
          && at.y() <= UPPER
          && w >= Math.min(0, aside) - clear / 2 - 1
          && w <= Math.max(0, aside) + clear / 2 + 1;
    }

    /// The water of the finished world once it has run.
    Set<Position> flooded() {
      long low = UPPER - drop - lowerDepth - 12;
      var levels = new TreeMap<Position, Integer>();
      var next = new ArrayDeque<Position>();
      for (long u = -REACH - 2; u <= far(); u++) {
        for (long w = -24; w <= 24; w++) {
          for (long y = low; y <= UPPER + 4; y++) {
            Position at = at(u, y, w);
            if (site.now(at).block().equals("minecraft:water")) {
              levels.put(at, 0);
              next.add(at);
            }
          }
        }
      }
      while (!next.isEmpty()) {
        run(next.remove(), low, levels, next);
      }
      return levels.keySet();
    }

    private long far() {
      return foot + REACH + 6;
    }

    private void run(
        Position at, long low, Map<Position, Integer> levels, ArrayDeque<Position> next) {
      int level = levels.get(at);
      var below = new Position(at.x(), at.y() - 1, at.z());
      if (empty(below, levels) && below.y() >= low) {
        levels.put(below, 8);
        next.add(below);
        if (level != 0) {
          return;
        }
      }
      if (level != 0 && !solid(below)) {
        return;
      }
      int onward = level == 0 || level == 8 ? 1 : level + 1;
      if (onward > 7) {
        return;
      }
      for (Position side : sides(at)) {
        if (!solid(side) && within(side) && levels.getOrDefault(side, -1) != 0) {
          spread(side, onward, levels, next);
        }
      }
    }

    private void spread(
        Position side, int onward, Map<Position, Integer> levels, ArrayDeque<Position> next) {
      long sources = sides(side).stream().filter(o -> levels.getOrDefault(o, -1) == 0).count();
      var under = new Position(side.x(), side.y() - 1, side.z());
      Integer there = levels.get(side);
      if (sources >= 2 && (solid(under) || levels.getOrDefault(under, -1) == 0)) {
        levels.put(side, 0);
        next.add(side);
      } else if (there == null || there != 8 && there > onward) {
        levels.put(side, onward);
        next.add(side);
      }
    }

    private boolean within(Position at) {
      long u = alongZ ? at.z() : at.x();
      long w = alongZ ? at.x() : at.z();
      return u >= -REACH - 2 && u <= far() && w >= -24 && w <= 24;
    }

    private boolean solid(Position at) {
      String block = site.now(at).block();
      return !block.equals("minecraft:air") && !block.equals("minecraft:water");
    }

    private boolean empty(Position at, Map<Position, Integer> levels) {
      return !solid(at) && !levels.containsKey(at);
    }

    private static List<Position> sides(Position at) {
      return List.of(
          new Position(at.x() - 1, at.y(), at.z()),
          new Position(at.x() + 1, at.y(), at.z()),
          new Position(at.x(), at.y(), at.z() - 1),
          new Position(at.x(), at.y(), at.z() + 1));
    }

    @Override
    public String toString() {
      return "drop "
          + drop
          + " along "
          + (alongZ ? "z" : "x")
          + " foot "
          + foot
          + " length "
          + length
          + " aside "
          + aside
          + " clear "
          + clear
          + " crest "
          + crest
          + " widths "
          + upperWidth
          + " "
          + lowerWidth
          + " depths "
          + upperDepth
          + " "
          + lowerDepth
          + (built ? " built" : " planned")
          + (named ? " named" : " unnamed")
          + site.types;
    }
  }

  @Test
  void waterFallsNowhereButBetweenTheWalls() {
    int solved = 0;
    int slants = 0;
    int landings = 0;
    int stairs = 0;
    var stops = new TreeMap<String, Integer>();
    var failures = new ArrayList<String>();
    for (long seed = 0; seed < SITES; seed++) {
      var site = new Case(seed);
      Outcome outcome = site.site.solve();
      if (outcome instanceof Stopped stopped) {
        String kind = stopped.summary().replaceAll("-?[0-9]+", "N");
        stops.merge(kind.substring(0, Math.min(90, kind.length())), 1, Integer::sum);
        continue;
      }
      var solution = (Solution) outcome;
      solved++;
      slants += site.aside == 0 ? 0 : 1;
      landings += solution.summary().contains("A floor") ? 1 : 0;
      stairs += solution.summary().contains(" steps.") ? 1 : 0;
      SolvedDrawing drawing = DrawnSolve.of(solution.data());
      var invert = drawing.tracks().getFirst().heights();
      var water = drawing.tracks().getLast().heights();
      for (int at = 0; at < invert.size(); at++) {
        if (invert.get(at).orElse(Long.MIN_VALUE) >= water.get(at).orElseThrow()) {
          failures.add("seed " + seed + " " + site + " draws its floor over the water at " + at);
          break;
        }
      }
      Solved file = site.site.accept(solution);
      Map<Position, BlockState> planned = WeirSite.planned(file);
      assertTrue(planned.values().stream().noneMatch(WeirSite.WATER::equals), "seed " + seed);
      site.site.dig();
      // Past the crest, which stands in whatever water is under it, no block and no air of the plan
      // takes a cell of either canal's water.
      var taken =
          planned.keySet().stream()
              .filter(at -> (site.alongZ ? at.z() : at.x()) >= site.crest)
              .filter(at -> WeirSite.WATER.equals(site.site.now(at)))
              .limit(4)
              .toList();
      if (!taken.isEmpty()) {
        failures.add("seed " + seed + " " + site + " takes " + taken);
      }
      site.site.build(file);
      var outside = site.flooded().stream().filter(at -> !site.allowed(at)).limit(4).toList();
      if (!outside.isEmpty()) {
        failures.add("seed " + seed + " " + site + " at " + outside);
      }
    }
    System.out.println(
        "weirs: "
            + SITES
            + " sites, "
            + solved
            + " solved, "
            + slants
            + " on a slant, "
            + landings
            + " with a floor, "
            + stairs
            + " with stairs; stops "
            + stops);
    assertEquals(
        List.of(), failures.stream().limit(12).toList(), failures.size() + " leak or take water");
    assertTrue(solved >= SITES * 3 / 5, solved + " solved; " + stops);
  }
}
