package fixture.walltunnel.authoring;

import earthworks.authoring.NaturalGround;
import java.util.OptionalLong;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.space.Box;
import urban_infrastructure.authoring.Ground;

/// The ground of a world within the height of the site: it bears on its highest rock, its surface
/// is its highest rock or soil, and it falls away behind an end where that is under the wall's top.
///
/// @param world the world as it was before the wall
/// @param natural which blocks are natural ground
/// @param site the site's bounds
record Terrain(SnapshotWorld world, NaturalGround natural, Box site) implements Ground {
  @Override
  public OptionalLong bearing(long x, long z) {
    return highest(x, z, kind -> kind == NaturalGround.Kind.ROCK);
  }

  @Override
  public long surface(long x, long z) {
    return highest(x, z, kind -> kind == NaturalGround.Kind.ROCK || kind == NaturalGround.Kind.SOIL)
        .orElse(site.min().y() - 1);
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
    return surface(x, z) < top;
  }

  private OptionalLong highest(long x, long z, Predicate<NaturalGround.Kind> wanted) {
    for (long y = site.max().y(); y >= site.min().y(); y--) {
      var block = world.blockState(Math.toIntExact(x), Math.toIntExact(y), Math.toIntExact(z));
      if (wanted.test(natural.kindOf(block))) {
        return OptionalLong.of(y);
      }
    }
    return OptionalLong.empty();
  }
}
