package fixture.walltunnel.authoring;

import java.util.OptionalLong;
import urban_infrastructure.authoring.Ground;

/// A stand-in for the ground: it bears at the floor of the site, its surface is at `height`, and it
/// falls away behind both ends, so that a wall turns back as far as its type says.
///
/// @param bed the height every column bears at
/// @param height the height of the surface
record StandIn(long bed, long height) implements Ground {
  @Override
  public OptionalLong bearing(long x, long z) {
    return OptionalLong.of(bed);
  }

  @Override
  public long surface(long x, long z) {
    return height;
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
    return true;
  }
}
