package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// What fixtures take a cell to hold, and the cells they keep out of.
final class FixtureWorldTest {
  @Test
  void aCellThatTheSnapshotLacksIsBuilt() {
    var unknown =
        (SnapshotWorld)
            Proxy.newProxyInstance(
                SnapshotWorld.class.getClassLoader(),
                new Class<?>[] {SnapshotWorld.class},
                (_, _, _) -> {
                  throw new IllegalStateException("not captured");
                });
    var world = new FixtureWorld(unknown, null, Map.of(), Set.of(), _ -> List.of());

    assertEquals(FixtureWorld.Holds.BUILT, world.holds(new Position(0, 40, 0)));
  }

  @Test
  void aRoadKeepsItsSurfaceAndTheClearHeightOverIt() {
    var surface = new Position(0, 40, 0);
    var limits =
        new FixtureLimits(
            new Box(new Position(-8, 0, -8), new Position(8, 127, 8)),
            new KeepOut(new Name("lamps"), List.of(), List.of()),
            Map.of(new Position(0, 0, 0), List.of(surface)),
            4);

    var road = Optional.of(FixtureSkip.IN_ROADWAY);
    assertEquals(Optional.empty(), limits.kept(new Position(0, 39, 0)));
    assertEquals(road, limits.kept(surface));
    assertEquals(road, limits.kept(new Position(0, 44, 0)));
    assertEquals(Optional.empty(), limits.kept(new Position(0, 45, 0)));
  }
}
