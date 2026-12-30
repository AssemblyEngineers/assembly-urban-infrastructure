package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

  /// The cells that the site does not hold.
  private final Set<Position> outside = new HashSet<>();

  private Function<Position, Optional<BlockState>> world(Map<Position, BlockState> over) {
    return at ->
        outside.contains(at)
            ? Optional.empty()
            : Optional.of(over.getOrDefault(at, at.y() <= 0 ? STONE : AIR));
  }

  private static BlockState wet(String block, Map<String, String> properties) {
    var all = new HashMap<>(properties);
    all.put("waterlogged", "true");
    return new BlockState(block, all);
  }

  /// Flowing water from a source `steps` cells east of `end`, which has that level there.
  private void stream(Position end, int steps) {
    for (int x = 0; x < steps; x++) {
      before.put(new Position(end.x() + x, end.y(), end.z()), water(Math.min(7, steps - x)));
    }
    before.put(new Position(end.x() + steps, end.y(), end.z()), water(0));
  }

  /// Water over a hole, which a source some cells to the east feeds, and nothing else.
  private void hole(int steps) {
    before.clear();
    before.put(UNDER, AIR);
    stream(WATER, steps);
  }

  private static Optional<StructureWater.Turned> flowsInto(Position cell) {
    return Optional.of(new StructureWater.Turned(WATER, UNDER, cell, false));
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
    hole(3);

    assertEquals(flowsInto(NORTH), turned());
  }

  @Test
  void leavesWaterAtItsLastLevelWhereItIs() {
    hole(7);

    assertEquals(Optional.empty(), turned());
  }

  /// The plan covers the source, so the stream runs dry although each cell of it is beside one that
  /// is nearer to the source.
  @Test
  void leavesAStreamThatRunsDryFromItsSourceAlone() {
    hole(3);
    plan.put(new Position(3, 1, 0), STONE);

    assertEquals(Optional.empty(), turned());
  }

  /// The source beside the water goes, and a neighbor at the same level, which another source
  /// feeds, keeps the water at the next one.
  @Test
  void keepsWaterThatANeighborAtTheSameLevelStillFeeds() {
    hole(1);
    before.put(NORTH, water(1));
    before.put(new Position(0, 1, -2), water(0));
    plan.put(EAST, STONE);

    assertEquals(flowsInto(SOUTH), turned());
  }

  @Test
  void stopsWaterThatThePlanBringsToItsLastLevel() {
    hole(6);
    before.put(WATER, water(1));
    before.put(NORTH, water(0));
    plan.put(NORTH, STONE);
    assertEquals(flowsInto(SOUTH), turned());

    hole(7);
    before.put(WATER, water(1));
    before.put(NORTH, water(0));
    assertEquals(Optional.empty(), turned());
  }

  @Test
  void startsWaterAtItsLastLevelSpreadingWhereThePlanBringsASourceNearer() {
    hole(7);
    plan.put(NORTH, wet("minecraft:oak_fence", Map.of()));

    assertEquals(flowsInto(SOUTH), turned());
  }

  /// Water keeps the level that any water beside it gives, also water that goes on downward. The
  /// hole to the west is as near as the one that the water comes past.
  @Test
  void keepsWaterThatIsFedPastAHole() {
    hole(3);
    before.put(new Position(1, 0, 0), AIR);
    before.put(new Position(-1, 0, 0), AIR);

    assertEquals(flowsInto(WEST), turned());
  }

  @Test
  void leavesWaterBesideAFallThatIsCutOffHigherUpAlone() {
    before.clear();
    before.put(UNDER, AIR);
    before.put(WATER, water(1));
    before.put(EAST, water(8));
    before.put(new Position(1, 2, 0), water(8));
    before.put(new Position(1, 3, 0), water(0));
    assertEquals(flowsInto(NORTH), turned());

    plan.put(new Position(1, 2, 0), STONE);
    assertEquals(Optional.empty(), turned());
  }

  /// A stream two blocks higher falls beside the water, and the plan takes the source of that
  /// stream.
  @Test
  void leavesWaterBesideAFallAloneWhereTheStreamAboveItIsCutOff() {
    before.clear();
    before.put(UNDER, AIR);
    before.put(WATER, water(1));
    before.put(EAST, water(8));
    before.put(new Position(2, 1, 0), STONE);
    before.put(new Position(3, 1, 0), STONE);
    stream(new Position(1, 2, 0), 2);
    assertEquals(flowsInto(NORTH), turned());

    plan.put(new Position(3, 2, 0), STONE);
    assertEquals(Optional.empty(), turned());
  }

  @Test
  void keepsWaterThatItsSideFeedsWhereThePlanCutsItsFallOff() {
    before.put(EAST, water(0));
    plan.put(new Position(0, 2, 0), STONE);

    assertEquals(into(NORTH), turned());
  }

  /// A source seven cells away still lets water fall from the end of its stream, and one eight
  /// cells away does not.
  @Test
  void followsAStreamAsFarAsItsSourceReaches() {
    before.remove(new Position(0, 3, 0));
    for (int x = 1; x <= 8; x++) {
      before.put(new Position(x, 1, 0), STONE);
    }

    stream(new Position(0, 2, 0), 7);
    assertEquals(into(NORTH), turned());

    stream(new Position(0, 2, 0), 8);
    assertEquals(Optional.empty(), turned());
  }

  @Test
  void takesWaterToBeFedFromPastTheEdgeOfTheSite() {
    hole(3);
    plan.put(new Position(3, 1, 0), STONE);
    outside.add(SOUTH);
    assertEquals(flowsInto(NORTH), turned());

    outside.clear();
    outside.add(new Position(0, 2, 0));
    assertEquals(flowsInto(NORTH), turned());
  }

  /// A ladder closes the side that it faces away from, and a bottom slab its underside.
  @Test
  void takesNoWaterThroughAClosedFaceOfAWaterloggedBlock() {
    hole(1);
    before.put(EAST, wet("minecraft:ladder", Map.of("facing", "east")));
    assertEquals(Optional.empty(), turned());

    before.put(EAST, wet("minecraft:ladder", Map.of("facing", "west")));
    assertEquals(flowsInto(NORTH), turned());

    before.put(EAST, STONE);
    before.put(new Position(0, 2, 0), wet("minecraft:stone_slab", Map.of("type", "bottom")));
    assertEquals(Optional.empty(), turned());

    before.put(new Position(0, 2, 0), wet("minecraft:stone_slab", Map.of("type", "top")));
    assertEquals(flowsInto(NORTH), turned());
  }

  /// The full side of the stairs is toward the falling water, and their water runs round the corner
  /// to it.
  @Test
  void followsAStreamRoundTheClosedFaceOfItsSource() {
    hole(1);
    before.put(EAST, wet("minecraft:stone_stairs", Map.of("facing", "west")));
    before.put(new Position(1, 1, 1), water(1));
    before.put(SOUTH, water(2));
    before.put(WATER, water(3));

    assertEquals(flowsInto(NORTH), turned());
  }

  @Test
  void countsTheWaterOfAWaterloggedBlockThatThePlanClears() {
    before.put(NORTH, STONE);
    before.put(SOUTH, STONE);
    before.put(WEST, STONE);
    before.put(EAST, wet("minecraft:oak_fence", Map.of()));
    plan.put(EAST, AIR);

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
    plan.put(UNDER, wet("minecraft:oak_fence", Map.of()));
    assertEquals(Optional.empty(), turned());

    for (BlockState closed :
        List.of(
            wet("minecraft:stone_slab", Map.of("type", "top")),
            wet("minecraft:oak_stairs", Map.of("half", "top")),
            wet("minecraft:oak_trapdoor", Map.of("half", "top", "open", "false")),
            wet("minecraft:oak_leaves", Map.of()),
            wet("minecraft:mangrove_roots", Map.of()))) {
      plan.put(UNDER, closed);
      assertEquals(into(NORTH), turned(), closed.block());
    }

    plan.put(UNDER, wet("minecraft:oak_trapdoor", Map.of("half", "bottom", "open", "false")));
    assertEquals(Optional.empty(), turned());
    plan.put(UNDER, wet("minecraft:oak_trapdoor", Map.of("half", "top", "open", "true")));
    assertEquals(Optional.empty(), turned());
  }
}
