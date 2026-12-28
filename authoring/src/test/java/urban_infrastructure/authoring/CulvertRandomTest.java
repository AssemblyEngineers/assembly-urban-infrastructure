package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;

/// Random channels under random roads. What each solve leaves is checked without anything of the
/// culvert's own: the game's water is run over the finished blocks, and it has to reach from one
/// end of the path to the other, leave the channel nowhere and touch no earth under the road.
final class CulvertRandomTest {
  private static final int SEEDS = 520;
  private static final int WANTED = 300;
  private static final int TOP_BED = 50;
  private static final int PAST = 20;

  /// The kit blocks of the fake site, which water may stand against.
  private static final List<String> LINING =
      List.of("minecraft:stone_bricks", "minecraft:polished_andesite");

  private enum Shape {
    STRAIGHT,
    SLANT,
    BENT
  }

  /// One random channel and what crosses it, in a frame of `u` along the channel's first leg and
  /// `v` across it. The world has `u` on x, or on z where `turned`.
  private record Scene(
      Shape shape,
      boolean turned,
      boolean reversed,
      boolean named,
      int width,
      int depth,
      int length,
      int leg,
      double slope,
      List<Integer> drops,
      int ground,
      int deck,
      int dam) {
    int first() {
      return -(width - 1) / 2;
    }

    int last() {
      return width / 2;
    }

    int total() {
      return shape == Shape.BENT ? length + leg : length;
    }

    int bed(int along) {
      return TOP_BED - (int) drops.stream().filter(at -> at <= along).count();
    }

    int offset(int u) {
      return shape == Shape.SLANT ? (int) Math.floor(u * slope + 0.5) : 0;
    }

    int crossing() {
      return length / 2;
    }

    Position world(long u, long y, long v) {
      return turned ? new Position(v, y, u) : new Position(u, y, v);
    }

    /// The wet columns in plan, each with how far along the channel it is.
    Map<Position, Integer> columns() {
      var columns = new LinkedHashMap<Position, Integer>();
      int end = shape == Shape.BENT ? length + last() : length + PAST;
      for (int u = -PAST; u <= end; u++) {
        for (int v = first(); v <= last(); v++) {
          columns.put(world(u, 0, offset(u) + v), u);
        }
      }
      if (shape == Shape.BENT) {
        for (int v = last() + 1; v <= leg + PAST; v++) {
          for (int u = first(); u <= last(); u++) {
            columns.putIfAbsent(world(length + u, 0, v), length + v);
          }
        }
      }
      return columns;
    }

    List<Position> path() {
      var path = new ArrayList<Position>();
      int y = TOP_BED + depth;
      path.add(world(0, y, 0));
      if (shape == Shape.BENT) {
        path.add(world(length, y, 0));
        path.add(world(length, y, leg));
      } else {
        path.add(world(length, y, offset(length)));
      }
      if (reversed) {
        Collections.reverse(path);
      }
      return path;
    }

    static Scene of(Random random) {
      Shape shape = Shape.values()[Math.max(0, random.nextInt(5) - 2)];
      boolean named = shape == Shape.STRAIGHT && random.nextInt(3) == 0;
      int width = 1 + random.nextInt(9);
      if (named) {
        width |= 1;
      } else if (shape != Shape.STRAIGHT) {
        width = 3 + random.nextInt(shape == Shape.BENT ? 3 : 5);
      }
      int depth = 1 + random.nextInt(5);
      int length = shape == Shape.BENT ? 12 + random.nextInt(8) : 6 + random.nextInt(19);
      int leg = 12 + random.nextInt(8);
      var drops = new ArrayList<Integer>();
      int steps = named ? 0 : random.nextInt(4);
      int total = shape == Shape.BENT ? length + leg : length;
      for (int i = 0; i < steps; i++) {
        drops.add(2 + random.nextInt(total - 3));
      }
      int ground = TOP_BED + depth + random.nextInt(3);
      // A station across a step of the bed reads a block deeper than the channel is.
      int deck = TOP_BED + Math.max(3, depth + 2) + 3 + random.nextInt(3);
      int dam = named || random.nextBoolean() ? 0 : 3 + random.nextInt(Math.min(7, length - 5));
      return new Scene(
          shape,
          random.nextBoolean(),
          random.nextBoolean(),
          named,
          width,
          depth,
          length,
          leg,
          List.of(0.25, 0.34, 0.5).get(random.nextInt(3)),
          drops,
          ground,
          Math.max(deck, ground + 1),
          dam);
    }

    CulvertSite site() {
      var site = new CulvertSite();
      site.path(path().toArray(Position[]::new));
      site.ground = (_, _) -> ground;
      if (named) {
        site.body(world(-PAST, 0, 0), world(length + PAST, 0, 0), width, TOP_BED + depth, depth);
      } else {
        columns()
            .forEach((column, along) ->
                site.water.put(column, new CulvertSite.Water(bed(along), bed(along) + depth)));
        dam(site);
      }
      int across = offset(crossing());
      site.road(
          world(crossing(), deck, across - PAST), world(crossing(), deck, across + PAST), 3, true);
      return site;
    }

    private void dam(CulvertSite site) {
      int from = crossing() - dam / 2;
      columns()
          .forEach((column, along) -> {
            if (along < from || along >= from + dam) {
              return;
            }
            for (int y = bed(along) + 1; y <= ground; y++) {
              site.blocks.put(new Position(column.x(), y, column.z()), CulvertSite.DIRT);
            }
          });
    }
  }

  /// The blocks of a solved scene once its plan is applied, its water body is dug and the game has
  /// run its water.
  private static final class Finished {
    private final CulvertSite site;
    private final Map<Position, BlockState> dug = new HashMap<>();

    /// How far the water of a wet cell has run, 0 for a source.
    final Map<Position, Integer> water = new HashMap<>();

    Finished(Scene scene, CulvertSite site, Solved solved) {
      this.site = site;
      site.build(solved);
      if (scene.named()) {
        dig(scene, CulvertSite.planned(solved));
      }
      run(scene);
    }

    /// What the earthwork does with a water body: it empties the channel and fills it.
    private void dig(Scene scene, Map<Position, BlockState> planned) {
      scene
          .columns()
          .forEach((column, along) -> {
            for (int y = TOP_BED + 1; y <= scene.ground(); y++) {
              var cell = new Position(column.x(), y, column.z());
              if (!planned.containsKey(cell)) {
                dug.put(cell, y <= TOP_BED + scene.depth() ? CulvertSite.WATER : CulvertSite.AIR);
              }
            }
          });
    }

    BlockState block(Position at) {
      BlockState own = dug.get(at);
      return own != null ? own : site.now(at);
    }

    boolean roofed(Position at) {
      for (long y = at.y() + 1; y <= at.y() + 12; y++) {
        if (LINING.contains(block(new Position(at.x(), y, at.z())).block())) {
          return true;
        }
      }
      return false;
    }

    boolean solid(Position at) {
      String block = block(at).block();
      return !block.equals("minecraft:air") && !block.equals("minecraft:water");
    }

    private void run(Scene scene) {
      var next = new ArrayDeque<Position>();
      scene
          .columns()
          .keySet()
          .forEach(column -> {
            for (int y = TOP_BED - 4; y <= scene.ground(); y++) {
              var cell = new Position(column.x(), y, column.z());
              if (block(cell).block().equals("minecraft:water")) {
                water.put(cell, 0);
                next.add(cell);
              }
            }
          });
      while (!next.isEmpty()) {
        spread(next.remove(), next);
      }
    }

    private void spread(Position at, ArrayDeque<Position> next) {
      var below = new Position(at.x(), at.y() - 1, at.z());
      if (!solid(below) && water.getOrDefault(below, 9) > 0) {
        wet(below, 1, next);
        if (water.get(at) > 0) {
          return;
        }
      }
      for (Position side : sides(at)) {
        int reach = water.get(at) + 1;
        if (!solid(side) && reach <= 7) {
          wet(side, reach, next);
        }
      }
    }

    private void wet(Position at, int reach, ArrayDeque<Position> next) {
      var below = new Position(at.x(), at.y() - 1, at.z());
      long sources = sides(at).stream().filter(side -> water.getOrDefault(side, 9) == 0).count();
      int now = sources >= 2 && (solid(below) || water.getOrDefault(below, 9) == 0) ? 0 : reach;
      if (now < water.getOrDefault(at, 9)) {
        water.put(at, now);
        next.add(at);
        sides(at).stream().filter(water::containsKey).forEach(next::add);
      }
    }

    private static List<Position> sides(Position at) {
      return List.of(
          new Position(at.x() - 1, at.y(), at.z()),
          new Position(at.x() + 1, at.y(), at.z()),
          new Position(at.x(), at.y(), at.z() - 1),
          new Position(at.x(), at.y(), at.z() + 1));
    }
  }

  /// What is wrong with a finished scene, or nothing.
  private static List<String> wrong(Scene scene, Finished finished) {
    var wrong = new ArrayList<String>();
    Map<Position, Integer> columns = scene.columns();
    if (!joined(scene, finished, columns)) {
      wrong.add("water does not reach from end to end");
    }
    for (Position at : finished.water.keySet()) {
      var column = new Position(at.x(), 0, at.z());
      // Water from above a step runs out over the benches beside the lower channel, which is still
      // inside the barrel.
      if (at.y() > TOP_BED + scene.depth() || !near(columns, column) && !finished.roofed(at)) {
        wrong.add("water has left the channel at " + at);
        break;
      }
      Integer along = columns.get(column);
      // Water with lining over it is in the barrel. Where a slant leaves a corner of the channel
      // outside the walls, the water there is the channel's own.
      if (along != null && along >= 2 && along <= scene.total() - 2 && finished.roofed(at)) {
        var touched = new ArrayList<>(Finished.sides(at));
        touched.add(new Position(at.x(), at.y() - 1, at.z()));
        for (Position side : touched) {
          if (finished.solid(side) && !LINING.contains(finished.block(side).block())) {
            wrong.add("water at " + at + " touches " + finished.block(side).block() + " " + side);
          }
        }
      }
    }
    return wrong;
  }

  private static boolean near(Map<Position, Integer> columns, Position column) {
    for (long x = -1; x <= 1; x++) {
      for (long z = -1; z <= 1; z++) {
        if (columns.containsKey(new Position(column.x() + x, 0, column.z() + z))) {
          return true;
        }
      }
    }
    return false;
  }

  /// Whether wet cells join face to face from the start of the path to its end.
  private static boolean joined(Scene scene, Finished finished, Map<Position, Integer> columns) {
    var reached = new ArrayDeque<Position>();
    var seen = new HashSet<Position>();
    finished.water.keySet().stream()
        .filter(at -> columns.getOrDefault(new Position(at.x(), 0, at.z()), 99) <= 0)
        .forEach(at -> {
          seen.add(at);
          reached.add(at);
        });
    while (!reached.isEmpty()) {
      Position at = reached.remove();
      if (columns.getOrDefault(new Position(at.x(), 0, at.z()), -99) >= scene.total()) {
        return true;
      }
      var faces = new ArrayList<>(Finished.sides(at));
      faces.add(new Position(at.x(), at.y() - 1, at.z()));
      faces.add(new Position(at.x(), at.y() + 1, at.z()));
      faces.stream()
          .filter(face -> finished.water.containsKey(face) && seen.add(face))
          .forEach(reached::add);
    }
    return false;
  }

  @Test
  void waterRunsThroughEveryRandomCulvertThatSolves() {
    var failures = new ArrayList<String>();
    var stops = new TreeMap<String, Integer>();
    int solved = 0;
    int dams = 0;
    int bodies = 0;
    for (int seed = 0; seed < SEEDS; seed++) {
      Scene scene = Scene.of(new Random(seed));
      CulvertSite site = scene.site();
      Outcome outcome = site.solve();
      if (outcome instanceof Stopped stopped) {
        stops.merge(stopped.summary().replaceAll("-?\\d+", "N"), 1, Integer::sum);
        continue;
      }
      Solution solution = (Solution) outcome;
      Solution again = site.solved();
      assertEquals(solution.data(), again.data(), "seed " + seed);
      assertEquals(
          solution.others().getFirst().data(), again.others().getFirst().data(), "seed " + seed);
      solved++;
      dams += scene.dam() > 0 ? 1 : 0;
      bodies += scene.named() ? 1 : 0;
      List<String> wrong = wrong(scene, new Finished(scene, site, site.accept(solution)));
      if (!wrong.isEmpty()) {
        failures.add("seed " + seed + " " + scene + ": " + wrong.getFirst());
      }
    }
    System.out.println(
        "random culverts: "
            + SEEDS
            + " run, "
            + solved
            + " solved, of which "
            + dams
            + " through a dam and "
            + bodies
            + " under a water body not yet dug");
    stops.forEach((reason, count) -> System.out.println("stopped " + count + ": " + reason));
    assertTrue(failures.isEmpty(), failures.size() + " failed:\n" + String.join("\n", failures));
    assertTrue(solved >= WANTED, "only " + solved + " solved");
  }
}
