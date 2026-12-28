package urban_infrastructure.authoring;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// Water in a box of a world by the rules of Minecraft 1.20.1, run until nothing changes. It runs
/// down where it can, and else to the side toward the nearest drop within four blocks, seven blocks
/// from a source or from where it fell. An empty cell beside two sources over a block or a source
/// becomes one.
final class GameWater {
  private static final long[][] SIDES = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
  private static final Set<String> OPEN =
      Set.of("minecraft:air", "minecraft:cave_air", "minecraft:water");

  /// A cell of water. `amount` is 8 in a source and in falling water.
  private record Level(long amount, boolean falling, boolean source) {}

  private static final Level SOURCE = new Level(8, false, true);
  private static final Level FALLING = new Level(8, true, false);

  private final Function<Position, BlockState> world;
  private final Map<Position, Level> wet = new HashMap<>();
  private final Set<Position> open = new HashSet<>();
  private final ArrayDeque<Position> queue = new ArrayDeque<>();
  private final Set<Position> waiting = new HashSet<>();

  private GameWater(Function<Position, BlockState> world) {
    this.world = world;
  }

  /// The water of the box from one corner to the other once it has run.
  static GameWater run(Function<Position, BlockState> world, Position from, Position to) {
    var water = new GameWater(world);
    var first = new ArrayList<Position>();
    for (long x = from.x(); x <= to.x(); x++) {
      for (long y = from.y(); y <= to.y(); y++) {
        for (long z = from.z(); z <= to.z(); z++) {
          var at = new Position(x, y, z);
          if (water.take(at)) {
            first.add(at);
          }
        }
      }
    }
    first.forEach(water::tick);
    water.settle();
    return water;
  }

  /// Takes one cell of the world in, and says whether it holds water.
  private boolean take(Position at) {
    BlockState state = world.apply(at);
    if (OPEN.contains(state.block())) {
      open.add(at);
    }
    if (!state.block().equals("minecraft:water")) {
      return false;
    }
    long level = Long.parseLong(state.properties().getOrDefault("level", "0"));
    wet.put(at, level == 0 ? SOURCE : level >= 8 ? FALLING : new Level(8 - level, false, false));
    return true;
  }

  /// Whether a cell holds water that runs, and no source.
  boolean runs(Position at) {
    Level level = wet.get(at);
    return level != null && !level.source();
  }

  /// The cells that hold water, sources and running water.
  Set<Position> cells() {
    return wet.keySet();
  }

  /// The block of each cell of the box that holds other water than the world had, air for one that
  /// dried.
  Map<Position, BlockState> changed() {
    var changed = new HashMap<Position, BlockState>();
    for (Position at : open) {
      Level level = wet.get(at);
      BlockState was = world.apply(at);
      BlockState is = level == null ? WeirSite.AIR : state(level);
      if (level == null ? was.block().equals("minecraft:water") : !is.equals(was)) {
        changed.put(at, is);
      }
    }
    return changed;
  }

  private static BlockState state(Level level) {
    long held = level.source() ? 0 : level.falling() ? 8 : 8 - level.amount();
    return new BlockState("minecraft:water", Map.of("level", Long.toString(held)));
  }

  private static Position beside(Position at, int side) {
    return new Position(at.x() + SIDES[side][0], at.y(), at.z() + SIDES[side][1]);
  }

  private static Position above(Position at, long by) {
    return new Position(at.x(), at.y() + by, at.z());
  }

  private boolean source(Position at) {
    Level level = wet.get(at);
    return level != null && level.source();
  }

  /// Whether a cell has nothing under it that holds water up.
  private boolean drops(Position at) {
    return open.contains(above(at, -1));
  }

  private boolean passes(Position at) {
    return open.contains(at) && !source(at);
  }

  /// What a cell holds by its neighbours, null where it holds nothing.
  private Level fresh(Position at) {
    long most = 0;
    int sources = 0;
    for (int side = 0; side < 4; side++) {
      Level level = wet.get(beside(at, side));
      if (level != null) {
        sources += level.source() ? 1 : 0;
        most = Math.max(most, level.amount());
      }
    }
    Position under = above(at, -1);
    if (sources >= 2 && (!open.contains(under) || source(under))) {
      return SOURCE;
    }
    if (wet.containsKey(above(at, 1))) {
      return FALLING;
    }
    return most <= 1 ? null : new Level(most - 1, false, false);
  }

  /// How many blocks further the nearest drop is than `far`, looking past every side but `back`.
  private long slope(Position at, long far, int back) {
    long best = 1000;
    for (int side = 0; side < 4; side++) {
      Position next = beside(at, side);
      if (side == back || !passes(next)) {
        continue;
      }
      if (drops(next)) {
        return far;
      }
      if (far < 4) {
        best = Math.min(best, slope(next, far + 1, (side + 2) % 4));
      }
    }
    return best;
  }

  private void tick(Position at) {
    if (wet.containsKey(at) && waiting.add(at)) {
      queue.add(at);
    }
  }

  private void put(Position at, Level level) {
    if (level == null) {
      wet.remove(at);
    } else {
      wet.put(at, level);
    }
    tick(at);
    tick(above(at, 1));
    tick(above(at, -1));
    for (int side = 0; side < 4; side++) {
      tick(beside(at, side));
    }
  }

  private void spread(Position at, Level level) {
    if (level.amount() <= 1 && !level.falling()) {
      return;
    }
    long best = 1000;
    List<Position> chosen = new ArrayList<>();
    for (int side = 0; side < 4; side++) {
      Position next = beside(at, side);
      if (!passes(next)) {
        continue;
      }
      long far = drops(next) ? 0 : slope(next, 1, (side + 2) % 4);
      if (far < best) {
        best = far;
        chosen.clear();
      }
      if (far <= best) {
        chosen.add(next);
      }
    }
    for (Position next : chosen) {
      if (!wet.containsKey(next)) {
        Level fresh = fresh(next);
        if (fresh != null) {
          put(next, fresh);
        }
      }
    }
  }

  private void settle() {
    for (long steps = 0; !queue.isEmpty(); steps++) {
      if (steps > 3_000_000) {
        throw new AssertionError("the water does not settle");
      }
      Position at = queue.remove();
      waiting.remove(at);
      Level level = wet.get(at);
      if (level != null && !level.source()) {
        Level fresh = fresh(at);
        if (!java.util.Objects.equals(fresh, level)) {
          put(at, fresh);
          level = fresh;
        }
      }
      if (level != null && open.contains(at)) {
        flow(at, level);
      }
    }
  }

  private void flow(Position at, Level level) {
    Position under = above(at, -1);
    if (open.contains(under) && !wet.containsKey(under)) {
      Level fresh = fresh(under);
      put(under, fresh == null ? FALLING : fresh);
      long sources =
          Arrays.stream(new int[] {0, 1, 2, 3}).filter(s -> source(beside(at, s))).count();
      if (sources >= 3) {
        spread(at, level);
      }
    } else if (level.source() || !drops(at)) {
      spread(at, level);
    }
  }
}
