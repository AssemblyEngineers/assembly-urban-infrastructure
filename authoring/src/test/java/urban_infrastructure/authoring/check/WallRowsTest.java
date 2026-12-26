package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static urban_infrastructure.authoring.check.HandBuilt.at;
import static urban_infrastructure.authoring.check.HandBuilt.failed;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Each row of a wall on a wall written by hand that breaks it. The wall runs along x from 0 to 4,
/// 2 thick at z 0 and 1, from y 1 on the stone to its top at y 3, with a coping at y 4. The ground
/// behind it, at z -1, is low, so it turns back 2 at both ends.
final class WallRowsTest {
  private static final List<String> ROWS =
      List.of(
          "wall_unbroken",
          "wall_courses",
          "wall_returns",
          "wall_top_continuous",
          "footing_on_bearing",
          "no_hanging_cell",
          "supports_reach_bearing",
          "supports_keep_their_size",
          "clearance_below",
          "cells_allowed",
          "inside_declared_box",
          "removals_allowed",
          "water_unchanged");

  private static final Part WALL = HandBuilt.part(role(), "t900", "minecraft:stone_bricks");
  private static final Part BUTTRESS = HandBuilt.part(role(), "t600", "minecraft:stone_bricks");
  private static final Part BRACE = HandBuilt.part(role(), "t400", "minecraft:stone_bricks");

  private static org.assemblyengine.extension.api.Role role() {
    return HandBuilt.role("body", SpatialClass.BODY);
  }

  /// What the wall is asked, with its top at each station.
  private static CheckMembers.Wall asked(long copingOut, long... tops) {
    var stations = new ArrayList<CheckMembers.Station>();
    for (int x = 0; x < tops.length; x++) {
      var coped = new LinkedHashSet<Position>();
      for (long dx = -copingOut; dx <= copingOut; dx++) {
        for (long z = -copingOut; z <= 1 + copingOut; z++) {
          coped.add(at(x + dx, 0, z));
        }
      }
      stations.add(
          new CheckMembers.Station(Set.of(at(x, 0, 0), at(x, 0, 1)), tops[x], coped, Map.of()));
    }
    var ends = new ArrayList<CheckMembers.End>();
    for (long[] end : new long[][] {{0, 1}, {4, 4}}) {
      var returns = new LinkedHashSet<Position>();
      for (long x = end[1] - 1; x <= end[1]; x++) {
        returns.add(at(x, 3, -1));
        returns.add(at(x, 3, -2));
      }
      ends.add(new CheckMembers.End(at(end[0], 3, -1), returns));
    }
    return new CheckMembers.Wall(stations, ends, CheckMembers.Bearing.ROCK, 3, 1, true, copingOut);
  }

  private static HandBuilt wall() {
    HandBuilt wall = HandBuilt.nothing().declares(HandBuilt.box(-2, -5, -4, 8, 20, 4));
    wall.set(0, 1, -2, 1, 4, 1, WALL);
    wall.set(2, 1, 0, 2, 4, 1, WALL);
    wall.set(3, 1, -2, 4, 4, 1, WALL);
    return wall.asks(asked(0, 3, 3, 3, 3, 3));
  }

  private static Set<String> broken(HandBuilt wall) {
    return failed(wall.check()).keySet();
  }

  @Test
  void aSoundWallPassesEveryRow() {
    CheckReport report = wall().check();

    assertEquals(ROWS, report.ran());
    assertEquals(Set.of(), failed(report).keySet());
  }

  @Test
  void aGapInAColumnBreaksIt() {
    assertEquals(
        Set.of("wall_unbroken", "wall_courses", "footing_on_bearing", "no_hanging_cell"),
        broken(wall().without(2, 2, 0)));
  }

  @Test
  void aButtressThatTakesACellOfTheWallLeavesItsColumnWhole() {
    assertEquals(Set.of(), broken(wall().set(2, 2, 0, BUTTRESS)));
    assertEquals(Set.of(), broken(wall().set(2, 4, 0, BUTTRESS)));
  }

  @Test
  void aColumnThatDoesNotReachTheTopBreaksIt() {
    assertEquals(Set.of("wall_unbroken"), broken(wall().without(2, 3, 0).without(2, 4, 0)));
  }

  @Test
  void aColumnAboveTheTopsBesideItBreaksIt() {
    // A column of one station that stands on rock one higher than its neighbors' tops.
    HandBuilt wall = wall().asks(asked(0, 3, 3, 7, 3, 3));
    wall.set(2, 4, 0, 2, 8, 1, WALL);
    for (long z = 0; z <= 1; z++) {
      wall.without(2, 1, z).without(2, 2, z).without(2, 3, z).without(2, 4, z);
      for (long y = 1; y <= 4; y++) {
        wall.world(2, y, z, "minecraft:stone");
      }
    }

    assertEquals(Set.of("wall_unbroken", "wall_top_continuous"), broken(wall));
  }

  @Test
  void anEndColumnThatStopsAboveTheOnlyTopBesideItBreaksIt() {
    for (int end : new int[] {0, 4}) {
      long[] tops = {3, 3, 3, 3, 3};
      tops[end] = 7;
      HandBuilt wall = wall().asks(asked(0, tops));
      wall.set(end, 4, 0, end, 8, 1, WALL);
      for (long z = 0; z <= 1; z++) {
        for (long y = 1; y <= 4; y++) {
          wall.without(end, y, z).world(end, y, z, "minecraft:stone");
        }
      }

      assertEquals(Set.of("wall_unbroken", "wall_top_continuous"), broken(wall));
    }
  }

  @Test
  void tooFewCoursesBreakOnlyTheCourses() {
    // Ground one higher under one column takes its lowest course.
    HandBuilt wall = wall().without(2, 1, 0).world(2, 1, 0, "minecraft:stone");

    assertEquals(Set.of("wall_courses"), broken(wall));
  }

  @Test
  void aMissingReturnBreaksOnlyTheReturns() {
    HandBuilt wall = wall();
    for (long y = 1; y <= 4; y++) {
      wall.without(0, y, -2);
    }

    assertEquals(Set.of("wall_returns"), broken(wall));
    // Ground behind the end that reaches the top leaves nothing to close.
    assertEquals(Set.of(), broken(wall.world(0, 3, -1, "minecraft:stone")));
  }

  @Test
  void aStepAboveTheLargestBreaksOnlyTheTop() {
    HandBuilt wall = wall().asks(asked(0, 3, 3, 3, 3, 5));
    wall.set(4, 4, 0, 4, 6, 1, WALL);

    assertEquals(Set.of("wall_top_continuous"), broken(wall));
  }

  @Test
  void rockThatIsThinnerThanThreeBlocksDoesNotBear() {
    assertEquals(Set.of("footing_on_bearing"), broken(wall().world(2, -2, 0, "minecraft:air")));
  }

  @Test
  void aColumnOverAirHangs() {
    assertEquals(
        Set.of("footing_on_bearing", "no_hanging_cell"),
        broken(wall().world(2, 0, 0, "minecraft:air")));
  }

  @Test
  void aCellOfAnotherPartThatNothingJoinsHangs() {
    assertEquals(Set.of("no_hanging_cell"), broken(wall().set(2, 6, 3, BRACE)));
    assertEquals(Set.of(), broken(wall().set(2, 4, 2, BRACE)));
  }

  @Test
  void theCopingMayReachPastTheWall() {
    HandBuilt wall = wall().asks(asked(1, 3, 3, 3, 3, 3)).set(2, 4, 2, WALL);

    assertEquals(Set.of(), broken(wall));
    // Lower down, it is a cell of the wall with nothing under it.
    assertEquals(Set.of("footing_on_bearing", "no_hanging_cell"), broken(wall.set(2, 3, 2, WALL)));
    // Higher up with no column beside it under its height, it is one too.
    HandBuilt high = wall().asks(asked(1, 3, 3, 3, 3, 3)).set(2, 6, 2, WALL);
    assertEquals(Set.of("footing_on_bearing", "no_hanging_cell"), broken(high));
    // A second cell over it is no coping, so the two are a column, which needs bearing.
    HandBuilt stacked = wall().asks(asked(1, 3, 3, 3, 3, 3)).set(2, 4, 2, WALL).set(2, 5, 2, WALL);
    assertEquals(Set.of("footing_on_bearing", "no_hanging_cell"), broken(stacked));
  }

  @Test
  void aCellWithNothingUnderItHangsThoughAColumnBesideItGoesDeeper() {
    // As a footing over a cave, beside columns that go past it: no coping, so it needs bearing.
    HandBuilt wall = wall().asks(asked(2, 3, 3, 3, 3, 3)).set(2, 2, 2, WALL);

    assertEquals(Set.of("footing_on_bearing", "no_hanging_cell"), broken(wall));
  }

  @Test
  void copingThatJoinsByAnEdgeOnlyHangs() {
    HandBuilt wall = wall().asks(asked(2, 3, 3, 3, 3, 3)).set(2, 4, 3, WALL);

    assertEquals(Set.of("no_hanging_cell"), broken(wall));
    assertEquals(Set.of(), broken(wall.set(2, 4, 2, WALL)));
  }

  @Test
  void theCopingOfAStationMayLieUnderThatOfAHigherOne() {
    HandBuilt wall = wall().asks(asked(1, 3, 3, 3, 4, 4));
    wall.set(3, 4, 0, 4, 5, 1, WALL);
    wall.set(2, 4, 2, WALL).set(2, 5, 2, WALL);

    assertEquals(Set.of(), broken(wall));
  }

  @Test
  void aColumnOfTheWallMayStandInWaterAndNothingElseMay() {
    assertEquals(Set.of(), broken(wall().world(2, 1, 0, "minecraft:water")));
    assertEquals(
        Set.of("water_unchanged"),
        broken(wall().set(2, 4, 2, BRACE).world(2, 4, 2, "minecraft:water")));
  }
}
