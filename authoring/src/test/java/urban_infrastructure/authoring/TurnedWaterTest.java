package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Where water that falls or flows goes once a block is under it. The ground is a flat floor of
/// stone at height 0 with air over it, the water is at height 1 over the cell at the origin, and
/// the block goes into that cell.
final class TurnedWaterTest {
  private static final BlockState STONE = new BlockState("minecraft:stone", Map.of());
  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  private static final Position UNDER = new Position(0, 0, 0);
  private static final Position WATER = new Position(0, 1, 0);
  private static final Position NORTH = new Position(0, 1, -1);
  private static final Position EAST = new Position(1, 1, 0);
  private static final Position SOUTH = new Position(0, 1, 1);
  private static final Position WEST = new Position(-1, 1, 0);

  private static BlockState water(int level) {
    return new BlockState("minecraft:water", Map.of("level", Integer.toString(level)));
  }

  /// A world whose fall comes from a source two blocks over it, into a hole in the floor.
  private final Map<Position, BlockState> before =
      new HashMap<>(
          Map.of(
              UNDER,
              water(8),
              WATER,
              water(8),
              new Position(0, 2, 0),
              water(8),
              new Position(0, 3, 0),
              water(0)));

  /// What the plan writes over the world.
  private final Map<Position, BlockState> plan = new HashMap<>(Map.of(UNDER, STONE));

  private Function<Position, Optional<BlockState>> world(Map<Position, BlockState> over) {
    return at -> Optional.of(over.getOrDefault(at, at.y() <= 0 ? STONE : AIR));
  }

  private Optional<StructureWater.Turned> turned(Position... waterway) {
    var after = new HashMap<>(before);
    after.putAll(plan);
    return StructureWater.turned(
        world(before), world(after), plan.keySet(), List.of(waterway)::contains);
  }

  private static Optional<StructureWater.Turned> into(Position cell) {
    return Optional.of(new StructureWater.Turned(WATER, UNDER, cell, true));
  }

  /// A source to the east, a wall to the north, a fall beside to the south, and dry air over more
  /// air to the west.
  private void cliff() {
    before.put(EAST, water(0));
    before.put(NORTH, STONE);
    before.put(SOUTH, water(8));
    before.put(new Position(0, 0, 1), water(8));
    before.put(new Position(-1, 0, 0), AIR);
  }

  @Test
  void runsIntoTheDrySideThatHasADrop() {
    cliff();

    assertEquals(into(WEST), turned());
  }

  @Test
  void isHarmlessWhereTheOnlyWayOutCarriesWaterAlready() {
    cliff();
    before.put(WEST, STONE);

    assertEquals(Optional.empty(), turned());
  }

  @Test
  void leavesADrySideAloneWhereAnotherSideIsNearerADrop() {
    cliff();
    before.remove(new Position(-1, 0, 0));

    assertEquals(Optional.empty(), turned());
  }

  @Test
  void runsToEveryOpenSideWhereNoDropIsNear() {
    assertEquals(into(NORTH), turned());

    before.put(NORTH, STONE);
    assertEquals(into(EAST), turned());
  }

  /// A walled passage to the west with a hole in its floor, and open floor to the east.
  private void passage(int drop) {
    before.put(NORTH, STONE);
    before.put(SOUTH, STONE);
    for (int x = 1; x <= drop; x++) {
      before.put(new Position(-x, 1, -1), STONE);
      before.put(new Position(-x, 1, 1), STONE);
    }
    before.put(new Position(-drop - 1, 1, 0), STONE);
    before.put(new Position(-drop, 0, 0), AIR);
  }

  @Test
  void findsADropFourBlocksAway() {
    passage(4);

    assertEquals(into(WEST), turned());
  }

  @Test
  void findsADropFiveBlocksAway() {
    passage(5);

    assertEquals(into(WEST), turned());
  }

  @Test
  void findsNoDropSixBlocksAway() {
    passage(6);

    assertEquals(into(EAST), turned());
  }

  @Test
  void leavesAStreamThatDoesNotFallAlone() {
    before.clear();
    before.put(WEST, water(1));
    before.put(WATER, water(2));
    before.put(EAST, water(3));
    plan.clear();
    plan.put(WATER, STONE);

    assertEquals(Optional.empty(), turned());
  }

  @Test
  void startsWaterThatFlowsOverAHoleSpreading() {
    before.clear();
    before.put(UNDER, AIR);
    before.put(WATER, water(3));
    before.put(EAST, water(2));

    assertEquals(Optional.of(new StructureWater.Turned(WATER, UNDER, NORTH, false)), turned());
  }

  @Test
  void leavesWaterAtItsLastLevelWhereItIs() {
    before.clear();
    before.put(UNDER, AIR);
    before.put(WATER, water(7));
    before.put(EAST, water(6));

    assertEquals(Optional.empty(), turned());
  }

  @Test
  void letsWaterRunIntoAWaterway() {
    before.put(NORTH, STONE);
    before.put(EAST, STONE);
    before.put(SOUTH, STONE);

    assertEquals(into(WEST), turned());
    assertEquals(Optional.empty(), turned(WEST));
  }

  @Test
  void isHarmlessWhereThePlanCutsTheFallOff() {
    plan.put(new Position(0, 2, 0), STONE);

    assertEquals(Optional.empty(), turned());
  }

  /// A block that holds water takes what falls into it, unless its top is closed.
  @Test
  void keepsAFallThatEndsInAWaterloggedBlock() {
    plan.put(UNDER, new BlockState("minecraft:oak_fence", Map.of("waterlogged", "true")));
    assertEquals(Optional.empty(), turned());

    plan.put(
        UNDER,
        new BlockState("minecraft:stone_slab", Map.of("type", "top", "waterlogged", "true")));
    assertEquals(into(NORTH), turned());
  }
}
