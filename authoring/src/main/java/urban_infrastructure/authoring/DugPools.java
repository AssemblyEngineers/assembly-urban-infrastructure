package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.Weir;

/// The world with each pool that another element dug under the water of a dam with a spillway shown
/// as the ground it was dug from.
///
/// An earthwork fills a pool that shrinks or goes only where the dam lets it, and the dam holds its
/// columns at the ground it reads. Read as it stands, the old bed would keep the dam down there for
/// good.
///
/// A column is read as it was only where the pool there leaves or gets smaller: an earthwork that
/// fits the dam dug it, and it is not planned as deep again. A pool that such an earthwork keeps
/// and no spillway names reads as ground too, which is safe, as the earthwork digs it again in the
/// same plan. A solve can't ask whether the water body of a pool is still in the design, so the
/// world is read as it stands in two more cases. One is every column of a dam with a spillway that
/// stays and names no `lower`, since that spillway takes the water of the world. The other is a
/// column with water that an earthwork not fitting the dam dug, as that earthwork does not dig
/// around the dam.
final class DugPools implements SnapshotWorld {
  private static final String WATER = "minecraft:water";
  private static final Name FITS = new Name("fits");

  private final Problem problem;
  private final SnapshotWorld world;
  private final Box site;

  /// The dam and its spillways, whose own water is no pool.
  private final List<Name> own;

  /// The earthworks that fit the dam.
  private final List<Name> diggers;

  /// The pools that are planned under the spillways.
  private final PoolBeds beds;

  /// The water level of the dam. Water that stands as high is its lake, which it was built into.
  private final long level;

  /// The cells of each column that read as they were.
  private final Map<Position, Map<Long, BlockState>> columns = new HashMap<>();

  private DugPools(Problem problem, List<Name> own, PoolBeds beds, long level) {
    this.problem = problem;
    this.world = problem.world();
    this.site = problem.bounds();
    this.own = own;
    this.diggers = problem.namedBy(FITS);
    this.beds = beds;
    this.level = level;
  }

  /// The world for the survey of a dam, the given one where no weir names the dam. A weir that is
  /// taken out counts, since its pool may go with it. The problem with its world read this way, or
  /// the problem itself where the wall has no spillway and no water level.
  static Problem under(Problem problem) {
    return read(problem, true);
  }

  /// The world of [#under] with the pools that are still planned shown as ground too. A solve that
  /// was dropped can count on that ground, while such a pool stays dug until a plan is applied.
  static SnapshotWorld beforeAnyPool(Problem problem) {
    return read(problem, false).world();
  }

  private static Problem read(Problem problem, boolean keepsPlanned) {
    Element dam = problem.element();
    // A wall that holds no water has no spillway, and asking for weirs would change its solve.
    if (!WeirDam.solvesWater(problem)) {
      return problem;
    }
    var own = new ArrayList<Name>();
    List<Element> weirs = problem.peers(Weir.KIND);
    for (Element weir : weirs) {
      if (weir.has(Weir.DAM.name()) && weir.element(Weir.DAM.name()).equals(dam.name())) {
        // A spillway without a lower pool takes the water of the world, whichever pool it is.
        if (!weir.has(Weir.LOWER.name()) && !TakeOut.removed(weir)) {
          return problem;
        }
        own.add(weir.name());
      }
    }
    if (own.isEmpty()) {
      return problem;
    }
    own.add(dam.name());
    OptionalLong level = WeirDam.level(problem, dam);
    if (level.isEmpty()) {
      return problem;
    }
    var planned = PoolBeds.of(problem, keepsPlanned ? weirs : List.of(), dam.name());
    var dug = new DugPools(problem, List.copyOf(own), planned, level.getAsLong());
    return new Reread(problem, Map.of(), dug);
  }

  @Override
  public String block(int x, int y, int z) {
    return blockState(x, y, z).block();
  }

  @Override
  public BlockState blockState(int x, int y, int z) {
    BlockState was = columns.computeIfAbsent(new Position(x, 0, z), this::refilled).get((long) y);
    return was == null ? world.blockState(x, y, z) : was;
  }

  @Override
  public boolean hasBlockEntity(int x, int y, int z) {
    return world.hasBlockEntity(x, y, z);
  }

  @Override
  public String biome(int x, int y, int z) {
    return world.biome(x, y, z);
  }

  /// The cells of one column that a dig changed, as they were before it. A column with water at the
  /// dam's level is its lake. The edge of a pool can be cut with no water in it, so the air that an
  /// earthwork left counts too. Water that stays keeps its whole column as it is.
  private Map<Long, BlockState> refilled(Position column) {
    var cut = new ArrayList<Position>();
    var water = new HashSet<Position>();
    long floor = site.min().y() - 1;
    for (long y = site.max().y(); y >= site.min().y(); y--) {
      var at = new Position(column.x(), y, column.z());
      var there = StructureBlocks.block(world, at);
      if (there.isEmpty()) {
        continue;
      }
      if (WATER.equals(there.get().block())) {
        if (y >= level) {
          return Map.of();
        }
        water.add(at);
        cut.add(at);
      } else if (!open(there.get()) && !ofSpillway(at)) {
        floor = y;
        break;
      } else if (y < level) {
        cut.add(at);
      }
    }
    if (cut.isEmpty() || dugAsPlanned(column, floor)) {
      return Map.of();
    }
    Map<Position, Builder> builders = problem.builders(cut);
    if (water.stream().anyMatch(at -> stays(builders.get(at)))) {
      return Map.of();
    }
    boolean edge = cut.stream().anyMatch(at -> !water.contains(at) && !builders.containsKey(at));
    boolean beside = edge && besideDugWater(column);
    var dug =
        cut.stream().filter(at -> dugBy(builders.get(at), water.contains(at), beside)).toList();
    Optional<Name> digger =
        dug.reversed().stream()
            .flatMap(at -> Optional.ofNullable(builders.get(at)).stream())
            .map(Builder::element)
            .findFirst();
    return dug.isEmpty() ? Map.of() : originals(dug, digger);
  }

  /// Whether a block belongs to a spillway. The scan passes over it, since a fresh solve reads the
  /// ground under the walls that hang over a pool.
  private boolean ofSpillway(Position at) {
    var by = problem.builders(List.of(at)).get(at);
    return by != null
        && !by.element().equals(problem.element().name())
        && own.contains(by.element());
  }

  /// Whether water was dug by an element that does not dig it again around the dam. Water of the
  /// world and of the spillways themselves is no one's pool.
  private boolean stays(@Nullable Builder water) {
    return water != null && !own.contains(water.element()) && !diggers.contains(water.element());
  }

  /// Whether a cell was dug: an earthwork that fits the dam left its water or air. A cut also
  /// leaves air that names no builder, which counts beside dug water. Only the cells that first
  /// held a block get one back.
  private boolean dugBy(@Nullable Builder builder, boolean water, boolean beside) {
    return builder == null ? !water && beside : diggers.contains(builder.element());
  }

  /// Whether this column or one next to it holds water dug under the level by an earthwork that
  /// fits the dam.
  private boolean besideDugWater(Position column) {
    var around =
        List.of(
            column,
            new Position(column.x() - 1, 0, column.z()),
            new Position(column.x() + 1, 0, column.z()),
            new Position(column.x(), 0, column.z() - 1),
            new Position(column.x(), 0, column.z() + 1));
    return around.stream().anyMatch(this::holdsDugWater);
  }

  private boolean holdsDugWater(Position column) {
    var water = new ArrayList<Position>();
    for (long y = Math.min(level - 1, site.max().y()); y >= site.min().y(); y--) {
      var at = new Position(column.x(), y, column.z());
      var there = StructureBlocks.block(world, at);
      if (there.isPresent() && WATER.equals(there.get().block())) {
        water.add(at);
      }
    }
    return !water.isEmpty()
        && problem.builders(water).values().stream().anyMatch(by -> diggers.contains(by.element()));
  }

  /// Whether the pool planned over a column is dug at least this far down again, so that the dam
  /// reads the bed of that pool whatever stood there before.
  private boolean dugAsPlanned(Position column, long floor) {
    var bed = beds.bed(column.x(), column.z());
    return bed.isPresent() && floor >= bed.getAsLong() - 1;
  }

  private static boolean open(BlockState state) {
    return SupportBlocks.AIR.contains(state.block());
  }

  /// The original blocks of a dug column: the dug cells from the top, the air the cut left over
  /// them up to the old ground, and the bed that the same element laid under them.
  private Map<Long, BlockState> originals(List<Position> dug, Optional<Name> digger) {
    var cells = new ArrayList<Position>(dug);
    for (long y = dug.getLast().y() - 1; y >= site.min().y(); y--) {
      var at = new Position(dug.getLast().x(), y, dug.getLast().z());
      var builder = problem.builders(List.of(at)).get(at);
      if (builder == null || digger.filter(builder.element()::equals).isEmpty()) {
        break;
      }
      cells.add(at);
    }
    var found = new HashMap<Long, BlockState>();
    problem.originalBlocks(cells).forEach((at, was) -> found.put(at.y(), was));
    for (long y = dug.getFirst().y() + 1; y <= site.max().y(); y++) {
      var at = new Position(dug.getFirst().x(), y, dug.getFirst().z());
      var was = problem.originalBlocks(List.of(at)).get(at);
      if (was == null || open(was)) {
        break;
      }
      found.put(y, was);
    }
    return found;
  }
}
