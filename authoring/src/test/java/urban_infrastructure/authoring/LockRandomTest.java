package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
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

/// Random locks on random ground. Each that solves is built into its world, which is then flooded
/// by the game's rules, a little more freely than the game: no water may stand where the design
/// states none. Sources stay, an empty cell beside two sources over a block or a source becomes
/// one, water runs down, and otherwise up to 7 to the side.
final class LockRandomTest {
  private static final int SITES = 500;
  private static final long UPPER = 64;

  /// How far the canals run past the lock.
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
    final long thick;
    final long gate;
    final long margin;
    final long length;
    final long aside;
    final boolean open;
    final boolean upperChamber;
    final boolean built;
    final boolean named;
    final Map<Long, Long> bumps = new HashMap<>();
    final LockSite site = new LockSite();

    Case(long seed) {
      random = new Random(seed);
      alongZ = random.nextBoolean();
      reversed = random.nextBoolean();
      drop = 1 + random.nextInt(12);
      upperDepth = 1 + random.nextInt(3);
      lowerDepth = 1 + random.nextInt(3);
      upperWidth = 1 + 2 * random.nextInt(5);
      lowerWidth = 1 + 2 * random.nextInt(5);
      clear = 1 + random.nextInt(7);
      thick = 1 + random.nextInt(3);
      gate = 1 + random.nextInt(2);
      margin = 1 + random.nextInt(2);
      length = Math.max(drop, 2 * gate) + random.nextInt(5);
      aside = random.nextInt(4) == 0 ? random.nextInt((int) Math.min(length, 5) + 1) : 0;
      open = random.nextInt(3) == 0;
      upperChamber = random.nextBoolean();
      built = random.nextBoolean();
      named = !built || random.nextBoolean();

      drawLock();
      drawGround();
      drawCavesAndSand();
    }

    /// The y of the lower water.
    private long low() {
      return UPPER - drop;
    }

    /// Writes the lock, its type and the two channels.
    private void drawLock() {
      site.types =
          "\nlock_type drawn { clear_width = "
              + clear
              + " thick = "
              + thick
              + " gate_thick = "
              + gate
              + " margin = "
              + margin
              + (random.nextInt(4) == 0 ? " bearing = ground" : "")
              + " }\n";
      site.lock.put("type", "drawn");
      var path = new ArrayList<>(List.of(at(0, UPPER, 0), at(length, UPPER, aside)));
      if (reversed) {
        java.util.Collections.reverse(path);
      }
      site.lock.put("path", path);
      site.channels.put(
          "head_water",
          new LockSite.Channel(
              List.of(at(-REACH, 0, 0), at(-1, 0, 0)), upperWidth, UPPER, upperDepth, built));
      site.channels.put(
          "tail_water",
          new LockSite.Channel(
              List.of(at(length + 1, 0, aside), at(length + REACH, 0, aside)),
              lowerWidth,
              low(),
              lowerDepth,
              built));
      if (named) {
        site.lock.put("upper", "head_water");
        site.lock.put("lower", "tail_water");
      }
      if (open) {
        site.lock.put("gates", 1);
      }
      if (upperChamber) {
        site.lock.put("chamber", 1);
      }
    }

    private void drawGround() {
      // Ground higher than its water here and there, soil that falls, and caves.
      for (int i = random.nextInt(12); i > 0; i--) {
        bumps.put(key(spot(-6, length + 6), spot(-12, 12)), (long) 1 + random.nextInt(2));
      }
      site.ground =
          (x, z) -> {
            long u = alongZ ? z : x;
            long w = alongZ ? x : z;
            long level = u <= 0 ? UPPER : Math.max(low(), UPPER - u);
            return level + bumps.getOrDefault(key(u, w), 0L);
          };
    }

    private void drawCavesAndSand() {
      for (int i = random.nextInt(4) == 0 ? 1 + random.nextInt(6) : 0; i > 0; i--) {
        long u = spot(-4, length + 4);
        long w = spot(-10, 10);
        long y = low() - lowerDepth - 1 - random.nextInt(8);
        for (long du = 0; du < 2; du++) {
          for (long dw = 0; dw < 2; dw++) {
            site.blocks.put(at(u + du, y, w + dw), LockSite.AIR);
          }
        }
      }
      if (random.nextInt(4) == 0) {
        var sand = new BlockState("minecraft:sand", Map.of());
        for (int i = 1 + random.nextInt(8); i > 0; i--) {
          long u = spot(1, length);
          long w = spot(-10, 10);
          long top = Math.max(low(), UPPER - u);
          site.blocks.put(at(u, top, w), sand);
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

    /// Whether the design states water in a cell of the finished world.
    boolean stated(Position at, Map<Position, BlockState> planned) {
      long u = alongZ ? at.z() : at.x();
      for (LockSite.Channel channel : site.channels.values()) {
        if (channel.covers(at.x(), at.z())
            && at.y() > channel.level() - channel.depth()
            && at.y() <= channel.level()) {
          return true;
        }
      }
      BlockState set = planned.get(at);
      if (set != null && set.block().equals("minecraft:water")) {
        return true;
      }
      if (!open || at.y() > UPPER) {
        return false;
      }
      // What runs through open gates stays between the walls and over the lower channel.
      LockSite.Channel tail = site.channels.get("tail_water");
      return u >= 0 && u <= length && wet.contains(column(at))
          || tail.covers(at.x(), at.z()) && at.y() > tail.level() - tail.depth();
    }

    /// The columns of the lock's chamber and gates.
    final Set<Position> wet = new HashSet<>();

    private static Position column(Position at) {
      return new Position(at.x(), 0, at.z());
    }

    /// The water of the finished world once it has run.
    Set<Position> flooded() {
      var levels = new TreeMap<Position, Integer>();
      var next = new ArrayDeque<Position>();
      for (long u = -REACH - 2; u <= length + REACH + 2; u++) {
        for (long w = -24; w <= 24; w++) {
          for (long y = lowest(); y <= UPPER + 4; y++) {
            Position at = at(u, y, w);
            if (site.now(at).block().equals("minecraft:water")) {
              levels.put(at, 0);
              next.add(at);
            }
          }
        }
      }
      while (!next.isEmpty()) {
        flow(next.remove(), levels, next);
      }
      return levels.keySet();
    }

    /// The y of the lowest cell that the flood looks at.
    private long lowest() {
      return low() - lowerDepth - 12;
    }

    /// Lets the water of one cell run on, down or to its sides.
    private void flow(Position at, Map<Position, Integer> levels, Deque<Position> next) {
      int level = levels.get(at);
      var below = new Position(at.x(), at.y() - 1, at.z());
      if (empty(below, levels) && below.y() >= lowest()) {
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
        if (!solid(side) && within(side) && wets(side, onward, levels)) {
          next.add(side);
        }
      }
    }

    /// Whether water from a neighbor changes the water of a cell, which it then does.
    private boolean wets(Position side, int onward, Map<Position, Integer> levels) {
      Integer there = levels.get(side);
      if (there != null && there == 0) {
        return false;
      }
      int sources = 0;
      for (Position other : sides(side)) {
        sources += levels.getOrDefault(other, -1) == 0 ? 1 : 0;
      }
      var under = new Position(side.x(), side.y() - 1, side.z());
      if (sources >= 2 && (solid(under) || levels.getOrDefault(under, -1) == 0)) {
        levels.put(side, 0);
        return true;
      }
      if (there == null || there != 8 && there > onward) {
        levels.put(side, onward);
        return true;
      }
      return false;
    }

    private boolean within(Position at) {
      long u = alongZ ? at.z() : at.x();
      long w = alongZ ? at.x() : at.z();
      return u >= -REACH - 2 && u <= length + REACH + 2 && w >= -24 && w <= 24;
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
          + " length "
          + length
          + " aside "
          + aside
          + " clear "
          + clear
          + " thick "
          + thick
          + " gate "
          + gate
          + " widths "
          + upperWidth
          + " "
          + lowerWidth
          + " depths "
          + upperDepth
          + " "
          + lowerDepth
          + (open ? " open" : " solid")
          + (upperChamber ? " upper" : " lower")
          + (built ? " built" : " planned")
          + (named ? " named" : " unnamed");
    }
  }

  @Test
  void noWaterStandsWhereTheDesignStatesNone() {
    int solved = 0;
    int solid = 0;
    int slants = 0;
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
      solved++;
      solid += site.open ? 0 : 1;
      slants += site.aside == 0 ? 0 : 1;
      Solved file = site.site.accept((Solution) outcome);
      Map<Position, BlockState> planned = LockSite.planned(file);
      site.site.build(file);
      site.site.dig();
      // The columns of the chamber and the gates are those with a floor or a sill.
      planned.forEach((at, state) -> {
        if (state.block().equals(LockSite.KIT.get("floor"))
            || state.block().equals(LockSite.KIT.get("sill"))) {
          site.wet.add(new Position(at.x(), 0, at.z()));
        }
      });
      Set<Position> water = site.flooded();
      var outside = water.stream().filter(at -> !site.stated(at, planned)).limit(4).toList();
      if (!outside.isEmpty()) {
        failures.add("seed " + seed + " " + site + " at " + outside);
      }
    }
    System.out.println(
        "locks: "
            + SITES
            + " sites, "
            + solved
            + " solved, "
            + solid
            + " with solid gates, "
            + slants
            + " on a slant; stops "
            + stops);
    assertEquals(List.of(), failures.stream().limit(12).toList(), failures.size() + " leak");
    assertTrue(solved >= SITES * 3 / 5, solved + " solved; " + stops);
  }
}
