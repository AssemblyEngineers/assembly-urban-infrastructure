package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static urban_infrastructure.authoring.check.HandBuilt.at;
import static urban_infrastructure.authoring.check.HandBuilt.failed;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The two rows of a wall that holds water on a wall written by hand that breaks them. The wall
/// runs along x from 0 to 4, 1 thick at z 0, from y 1 on the stone to its top at y 3, and holds
/// water up to y 3. Stone stands past both its ends.
final class WallSealRowsTest {
  /// A log is a full block, which seals nothing only because it goes with its tree.
  private static final Set<String> FULL =
      Set.of("minecraft:stone_bricks", "minecraft:stone", "minecraft:oak_log");

  private static final Set<String> FALLING =
      Set.of("minecraft:gravel", "minecraft:white_concrete_powder");

  private static final Part WALL = HandBuilt.part(role(), "t900", "minecraft:stone_bricks");
  private static final Part PANE = HandBuilt.part(role(), "t900", "minecraft:glass_pane");

  private static org.assemblyengine.extension.api.Role role() {
    return HandBuilt.role("body", SpatialClass.BODY);
  }

  /// What lies past an end of a wall 1 thick: the one column beyond its column at `inside`.
  private static EndWater.End end(Position inside, Position beyond) {
    return new EndWater.End(Set.of(inside), Map.of(beyond, 1), Set.of(beyond), Set.of(beyond));
  }

  private static CheckMembers.Seal seal(List<EndWater.End> ends, Set<Position> followed) {
    var tight =
        new Tight(
            state -> FULL.contains(state.block()) && !state.block().endsWith("_log"),
            state -> state.block().equals("minecraft:gravel"),
            state -> !CheckCells.air(state) && !state.block().equals("minecraft:water"));
    return new CheckMembers.Seal(3, ends, followed, state -> FULL.contains(state.block()), tight);
  }

  private static HandBuilt wall(Position... columns) {
    return wall(Set.of(), columns);
  }

  /// The wall with the columns of its stations, and the cells past its ends that an element
  /// following it wrote.
  private static HandBuilt wall(Set<Position> followed, Position... columns) {
    return wall(
        followed,
        List.of(end(columns[0], at(-1, 0, 0)), end(columns[columns.length - 1], at(5, 0, 0))),
        columns);
  }

  private static HandBuilt wall(
      Set<Position> followed, List<EndWater.End> ends, Position... columns) {
    HandBuilt wall = HandBuilt.nothing().declares(HandBuilt.box(-2, -5, -4, 8, 20, 4));
    var stations = new ArrayList<CheckMembers.Station>();
    for (Position column : columns) {
      stations.add(new CheckMembers.Station(Set.of(column), 3, Set.of(), Map.of()));
      wall.set(column.x(), 1, column.z(), column.x(), 3, column.z(), WALL);
    }
    var asked =
        new CheckMembers.Wall(stations, List.of(), CheckMembers.Bearing.ROCK, 3, 1, true, 0);
    for (long y = 1; y <= 3; y++) {
      wall.world(-1, y, 0, "minecraft:stone").world(5, y, 0, "minecraft:stone");
    }
    return wall.holds(asked, seal(ends, followed));
  }

  private static HandBuilt wall() {
    return wall(at(0, 0, 0), at(1, 0, 0), at(2, 0, 0), at(3, 0, 0), at(4, 0, 0));
  }

  private static HandBuilt wallFollowedBy(Position... followed) {
    return wall(Set.of(followed), at(0, 0, 0), at(1, 0, 0), at(2, 0, 0), at(3, 0, 0), at(4, 0, 0));
  }

  private static Set<String> broken(HandBuilt wall) {
    return failed(wall.check()).keySet();
  }

  private static boolean leaks(HandBuilt wall) {
    return broken(wall).contains("sealed_face");
  }

  @Test
  void aSoundWallPassesEveryRow() {
    CheckReport report = wall().check();

    assertEquals(List.of("sealed_face", "ends_tied"), report.ran().subList(8, 10));
    assertEquals(Set.of(), failed(report).keySet());
  }

  @Test
  void aBlockThatWaterPassesBreaksTheFace() {
    assertEquals(Set.of("sealed_face"), broken(wall().set(2, 2, 0, PANE)));
    assertEquals(Set.of("sealed_face"), broken(wall().set(2, 3, 0, PANE)));
    assertEquals(true, leaks(wall().without(2, 3, 0)));
  }

  @Test
  void whatIsUnderTheWallHasToBeTight() {
    // Gravel that rests on the stone holds, and gravel over air does not.
    assertEquals(false, leaks(wall().world(2, 0, 0, "minecraft:gravel")));
    assertEquals(
        true, leaks(wall().world(2, 0, 0, "minecraft:gravel").world(2, -1, 0, "minecraft:air")));
    assertEquals(true, leaks(wall().world(2, 0, 0, "minecraft:air")));
    assertEquals(true, leaks(wall().world(2, 0, 0, "minecraft:oak_leaves")));
  }

  @Test
  void columnsThatShareNoFaceLeak() {
    assertEquals(
        true, leaks(wall(at(0, 0, 0), at(1, 0, 0), at(2, 0, 1), at(3, 0, 0), at(4, 0, 0))));
    assertEquals(
        false,
        leaks(
            wall(
                at(0, 0, 0),
                at(1, 0, 0),
                at(1, 0, 1),
                at(2, 0, 1),
                at(3, 0, 1),
                at(3, 0, 0),
                at(4, 0, 0))));
  }

  @Test
  void anOpenEndBreaksTheTies() {
    for (long x : new long[] {-1, 5}) {
      for (long y = 1; y <= 3; y++) {
        assertEquals(Set.of("ends_tied"), broken(wall().world(x, y, 0, "minecraft:air")));
      }
      assertEquals(Set.of("ends_tied"), broken(wall().world(x, 2, 0, "minecraft:water")));
      assertEquals(Set.of("ends_tied"), broken(wall().world(x, 2, 0, "minecraft:oak_leaves")));
      assertEquals(Set.of("ends_tied"), broken(wall().world(x, 2, 0, "minecraft:oak_log")));
    }
    // Gravel that rests on the stone ties an end.
    assertEquals(
        Set.of(),
        broken(
            wall()
                .world(5, 1, 0, "minecraft:gravel")
                .world(5, 2, 0, "minecraft:gravel")
                .world(5, 3, 0, "minecraft:gravel")));
  }

  @Test
  void fallingBlocksThatAreNoNaturalGroundTieNoEnd() {
    HandBuilt powder = wall();
    for (long y = 1; y <= 3; y++) {
      powder.world(5, y, 0, "minecraft:white_concrete_powder");
    }

    assertEquals(Set.of("ends_tied"), broken(powder));
  }

  @Test
  void anEndIsJudgedDownToTheFootOfTheWall() {
    HandBuilt wall = wall().set(4, -1, 0, 4, 0, 0, WALL);
    assertEquals(Set.of(), broken(wall));

    assertEquals(Set.of("ends_tied"), broken(wall.world(5, -1, 0, "minecraft:air")));
  }

  @Test
  void anEndIsJudgedDownToItsOwnFootAndNotToTheDeepestOfTheWall() {
    HandBuilt wall = wall().set(0, -2, 0, 0, 0, 0, WALL);

    assertEquals(false, broken(wall.world(5, 0, 0, "minecraft:air")).contains("ends_tied"));
  }

  @Test
  void anEndWhoseColumnHasNoWallBlockBreaksTheTies() {
    Position nowhere = at(0, 0, 2);
    Position[] columns = {at(0, 0, 0), at(1, 0, 0), at(2, 0, 0), at(3, 0, 0), at(4, 0, 0)};
    var ends = List.of(end(nowhere, at(-1, 0, 0)), end(columns[4], at(5, 0, 0)));

    assertEquals(Set.of("ends_tied"), broken(wall(Set.of(), ends, columns)));
  }

  @Test
  void whatIsUnderAColumnIsTightDownToTheFootOfTheColumnBesideIt() {
    HandBuilt wall = wall().set(2, -2, 0, 2, 0, 0, WALL);
    assertEquals(Set.of(), broken(wall));

    assertEquals(true, leaks(wall.world(1, -1, 0, "minecraft:air")));
  }

  @Test
  void anOpenCellThatAnElementFollowingTheWallWroteDoesNotOpenAnEnd() {
    Position cell = at(5, 2, 0);

    assertEquals(
        Set.of(),
        broken(wallFollowedBy(cell).world(cell.x(), cell.y(), cell.z(), "minecraft:water")));
    assertEquals(
        Set.of("ends_tied"), broken(wallFollowedBy(cell).world(5, 3, 0, "minecraft:water")));
  }

  @Test
  void anyPartThatCanBeWaterloggedMayStandInWaterBesideIt() {
    Part slab =
        Part.of(
            role(),
            "t400",
            new BlockState(
                "minecraft:stone_slab", Map.of("waterlogged", "true", "type", "bottom")));

    assertEquals(Set.of(), broken(wall().set(2, 3, 1, slab).world(2, 3, 1, "minecraft:water")));
    Part brick = HandBuilt.part(role(), "t400", "minecraft:stone_bricks");
    assertEquals(
        Set.of("water_unchanged"),
        broken(wall().set(2, 3, 1, brick).world(2, 3, 1, "minecraft:water")));
  }
}
