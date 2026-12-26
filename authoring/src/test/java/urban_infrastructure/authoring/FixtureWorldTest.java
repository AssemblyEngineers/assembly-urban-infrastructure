package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import earthworks.authoring.NaturalGround;
import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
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
    var world =
        new FixtureWorld(
            unknown, null, Map.of(), Set.of(), _ -> List.of(), _ -> false, new HashSet<>());

    assertEquals(FixtureWorld.Holds.BUILT, world.holds(new Position(0, 40, 0)));
  }

  @Test
  void aBlockOfTheHostIsJudgedWithoutAskingTheEngine() {
    var crate = new Position(0, 40, 0);
    var carpet = new Position(1, 40, 0);
    var host =
        Map.of(
            crate, new BlockState("garden:crate", Map.of()),
            carpet, new BlockState("minecraft:white_carpet", Map.of()));
    var ground = NaturalGround.read(FixtureSite.path(48).problem());
    var world =
        new FixtureWorld(
            null,
            ground,
            host,
            Set.of(),
            _ -> List.of(),
            _ -> {
              throw new AssertionError("asked");
            },
            new HashSet<>());
    var post = new BlockState("minecraft:oak_fence", Map.of());

    assertEquals(true, world.bears(crate, post));
    assertEquals(false, world.bears(carpet, post));
  }

  @Test
  void aFootOnABlockOfTheHostIsJudgedByWhatItNeeds() {
    var chest = new Position(0, 40, 0);
    var world =
        new FixtureWorld(
            null,
            NaturalGround.read(FixtureSite.path(48).problem()),
            Map.of(chest, new BlockState("minecraft:chest", Map.of())),
            Set.of(),
            _ -> List.of(),
            _ -> false,
            new HashSet<>());

    assertEquals(true, world.bears(chest, new BlockState("minecraft:oak_fence", Map.of())));
    assertEquals(false, world.bears(chest, new BlockState("minecraft:torch", Map.of())));
  }

  @Test
  void aPowderOfTheHostStaysWhereTheHostLeavesSomethingUnderIt() {
    var held = new Position(0, 40, 0);
    var hollow = new Position(1, 40, 0);
    var powder = new BlockState("minecraft:red_concrete_powder", Map.of());
    var host =
        Map.of(
            held,
            powder,
            new Position(0, 39, 0),
            new BlockState("minecraft:stone", Map.of()),
            hollow,
            powder);
    var world =
        new FixtureWorld(
            null,
            NaturalGround.read(FixtureSite.path(48).problem()),
            host,
            Set.of(new Position(1, 39, 0)),
            _ -> List.of(),
            _ -> {
              throw new AssertionError("asked");
            },
            new HashSet<>());
    var post = new BlockState("minecraft:oak_fence", Map.of());

    assertEquals(true, world.bears(held, post));
    assertEquals(false, world.bears(hollow, post));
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
