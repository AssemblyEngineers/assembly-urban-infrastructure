package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// The ground a wall is laid over, read from the world as it was before the wall.
///
/// Its surface is the highest natural rock or soil of a column. What a wall stands on is the
/// highest block at or under a height that has the bearing of its type: rock three blocks deep, one
/// block of firm ground, or with no bearing asked the first natural ground, whatever it is.
///
/// Under a planned pool, both end under its bed (see [#toBeDug]).
final class WallTerrain implements Ground {
  private final SupportWorld world;
  private final java.util.function.Function<BlockState, NaturalGround.Kind> natural;
  private final Box site;

  /// How far the top stands over the ground it follows, so that ground this much under it has not
  /// fallen away.
  private final long above;

  /// Whether the wall holds water. Such a wall goes a block into the ground at the least.
  private final boolean holds;

  private final boolean facesBack;

  /// The lowest block of its own that the wall had in each column when it was last solved.
  private final Map<Position, Long> written;

  private final SupportColumns rock;
  private final SupportColumns firm;
  private final Map<Position, Long> surfaces = new HashMap<>();
  private final Map<Position, OptionalLong> beds = new HashMap<>();

  /// The water bodies that are to be dug beside the wall, none where it has no spillway.
  private final Optional<PoolBeds> pools;

  /// What the wall stands on under a pool, and how many of its courses have to end under the bed.
  private final Supports.Bearing poolBearing;

  private final long courses;

  WallTerrain(
      SupportWorld world,
      NaturalGround natural,
      Box site,
      long above,
      boolean holds,
      boolean facesBack,
      Map<Position, Long> written) {
    this(world, natural::kindOf, site, above, holds, facesBack, written);
  }

  /// A survey uses the same ground tables with the site's additions read from its settings.
  WallTerrain(
      SupportWorld world,
      java.util.function.Function<BlockState, NaturalGround.Kind> natural,
      Box site,
      long above,
      boolean holds,
      boolean facesBack,
      Map<Position, Long> written) {
    this.world = world;
    this.natural = natural;
    this.site = site;
    this.above = above;
    this.holds = holds;
    this.facesBack = facesBack;
    this.written = written;
    this.rock = new SupportColumns(world, false);
    this.firm = new SupportColumns(world, true);
    this.pools = Optional.empty();
    this.poolBearing = Supports.Bearing.NONE;
    this.courses = 1;
  }

  private WallTerrain(WallTerrain standing, PoolBeds pools, TypeSpec.Wall wall) {
    this.world = standing.world;
    this.natural = standing.natural;
    this.site = standing.site;
    this.above = standing.above;
    this.holds = standing.holds;
    this.facesBack = standing.facesBack;
    this.written = standing.written;
    this.rock = standing.rock;
    this.firm = standing.firm;
    this.pools = Optional.of(pools);
    this.poolBearing = wall.bearing();
    this.courses = Math.max(1, wall.footingDeep());
  }

  /// The same ground for a wall of a type with a spillway over these pools.
  WallTerrain over(PoolBeds pools, TypeSpec.Wall wall) {
    return new WallTerrain(this, pools, wall);
  }

  /// Whether a column is in a planned pool and something under it can bear the wall. There the
  /// footing and the ground held over it end below the bed, as [#surface] and [#bearing] read it.
  /// Where nothing bears that low, the column is read as it stands, and the weir says to dig the
  /// pool first.
  boolean toBeDug(long x, long z) {
    return bed(x, z).isPresent();
  }

  @Override
  public OptionalLong bearing(long x, long z) {
    return bearing(x, z, Supports.Bearing.ROCK);
  }

  /// Whether the wall holds ground at its back, including a choice that overrides the type.
  boolean facesBack() {
    return facesBack;
  }

  /// Whether a top that follows the ground follows only the ground behind the wall, as for one that
  /// holds ground and water: the ground in front of it is dug out for the water.
  boolean crestBehind() {
    return holds && facesBack;
  }

  /// As a buttress beside the wall stands: on the bearing under the surface of its column.
  @Override
  public OptionalLong bearing(long x, long z, Supports.Bearing bearing) {
    return under(x, z, bearing, surface(x, z));
  }

  @Override
  public OptionalLong bearing(long x, long z, Supports.Bearing bearing, long height) {
    return under(x, z, bearing, holds ? Math.min(height, surface(x, z) - 1) : height);
  }

  /// The lowest block of its own that the wall had in a column when it was last solved, empty where
  /// it had none.
  OptionalLong written(long x, long z) {
    Long lowest = written.get(new Position(x, 0, z));
    return lowest == null ? OptionalLong.empty() : OptionalLong.of(lowest);
  }

  /// The bed of the pool that is to be dug in a column, empty as [#toBeDug] is false.
  private OptionalLong bed(long x, long z) {
    if (pools.isEmpty()) {
      return OptionalLong.empty();
    }
    return beds.computeIfAbsent(
        new Position(x, 0, z),
        _ -> {
          OptionalLong bed = pools.get().bed(x, z);
          return bed.isPresent()
                  && standingUnder(x, z, poolBearing, bed.getAsLong() - courses - 1).isPresent()
              ? bed
              : OptionalLong.empty();
        });
  }

  private OptionalLong under(long x, long z, Supports.Bearing bearing, long height) {
    OptionalLong bed = bed(x, z);
    return standingUnder(
        x, z, bearing, bed.isPresent() ? Math.min(height, bed.getAsLong() - courses - 1) : height);
  }

  private OptionalLong standingUnder(long x, long z, Supports.Bearing bearing, long height) {
    long from = Math.min(height, site.max().y());
    if (bearing == Supports.Bearing.NONE) {
      return ground(x, z, from);
    }
    try {
      SupportColumns columns = bearing == Supports.Bearing.ROCK ? rock : firm;
      return columns.below(x, z, from).bearing();
    } catch (SupportColumns.Uncaptured uncaptured) {
      return OptionalLong.empty();
    }
  }

  /// The highest rock or soil that is to be in a column: what stands there, and under a planned
  /// pool no higher than a block under its bed.
  @Override
  public long surface(long x, long z) {
    OptionalLong bed = bed(x, z);
    return bed.isPresent() ? Math.min(standing(x, z), bed.getAsLong() - 1) : standing(x, z);
  }

  /// The highest rock or soil that stands in a column now.
  long standing(long x, long z) {
    return surfaces.computeIfAbsent(
        new Position(x, 0, z), _ -> ground(x, z, site.max().y()).orElse(site.min().y() - 1));
  }

  @Override
  public Stand stand(SupportPlace place) {
    return Stand.here();
  }

  @Override
  public int abutment(boolean atStart) {
    return 1;
  }

  @Override
  public boolean fallsAway(long x, long z, long top) {
    return surface(x, z) < top - above;
  }

  /// Whether the block at a cell is natural rock or soil.
  boolean solid(Position at) {
    return world.block(at).filter(this::solid).isPresent();
  }

  /// Whether a block is natural rock or soil.
  boolean solid(BlockState state) {
    if (SupportBlocks.BEDROCK.equals(state.block())) {
      return true;
    }
    NaturalGround.Kind kind = natural.apply(state);
    return kind == NaturalGround.Kind.ROCK || kind == NaturalGround.Kind.SOIL;
  }

  /// The highest rock or soil of a column at or under a height, within the site.
  private OptionalLong ground(long x, long z, long from) {
    for (long y = from; y >= site.min().y(); y--) {
      if (solid(new Position(x, y, z))) {
        return OptionalLong.of(y);
      }
    }
    return OptionalLong.empty();
  }
}
