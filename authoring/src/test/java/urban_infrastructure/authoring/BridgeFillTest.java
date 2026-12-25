package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.extension.api.lowering.Firmness;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Bridge;

/// Which cells of a plan the game would make a source of, in rows of cells over rock.
final class BridgeFillTest {
  private static final BlockState ROCK = new BlockState("minecraft:stone", Map.of());
  private static final BlockState WATER = new BlockState("minecraft:water", Map.of("level", "0"));
  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());
  private static final BlockState WALL =
      state("minecraft:cobblestone_wall", "waterlogged", "false");

  private final Map<Position, BlockState> planned = new HashMap<>();
  private final Set<Position> open = new HashSet<>();

  private static BlockState state(String block, String name, String value) {
    return new BlockState(block, Map.of(name, value));
  }

  private static Position at(long x, long z) {
    return new Position(x, 1, z);
  }

  private void put(long x, long z, BlockState state) {
    planned.put(at(x, z), state);
  }

  private void open(long x, long z, BlockState state) {
    put(x, z, state);
    open.add(at(x, z));
  }

  /// What fills, with rock under everything and beside whatever no test puts.
  private Set<Position> filled() {
    var after = new HashMap<>(planned);
    return BridgeWater.fill(
        after, open, at -> Optional.of(after.getOrDefault(at, at.y() > 1 ? AIR : ROCK)));
  }

  @Test
  void fillsARowOfWallsOneFromTheNextBetweenASourceAtEachSideOfIt() {
    // The source along the row is at its far end, against the order the cells are tried in.
    put(4, 0, WATER);
    for (long x = 1; x <= 3; x++) {
      put(x, -1, WATER);
      open(x, 0, WALL);
    }

    assertEquals(Set.of(at(1, 0), at(2, 0), at(3, 0)), filled());
  }

  @Test
  void fillsNothingFromOneSource() {
    put(0, 0, WATER);
    open(1, 0, WALL);
    open(2, 0, AIR);

    assertEquals(Set.of(), filled());
  }

  @Test
  void fillsAnEmptyCellAsItFillsAWall() {
    put(0, 0, WATER);
    put(2, 0, WATER);
    open(1, 0, AIR);

    assertEquals(Set.of(at(1, 0)), filled());
  }

  @Test
  void countsNoWaterThatFlows() {
    put(0, 0, WATER);
    put(2, 0, state("minecraft:water", "level", "1"));
    open(1, 0, WALL);

    assertEquals(Set.of(), filled());
  }

  @Test
  void fillsNothingOverAnEmptyCellOrFlowingWaterOrAPlantInTheAir() {
    for (BlockState below :
        new BlockState[] {
          AIR,
          state("minecraft:water", "level", "1"),
          new BlockState("minecraft:short_grass", Map.of())
        }) {
      put(0, 0, WATER);
      put(2, 0, WATER);
      open(1, 0, WALL);
      planned.put(new Position(1, 0, 0), below);

      assertEquals(Set.of(), filled(), below.block());
    }
    for (BlockState below :
        new BlockState[] {WATER, new BlockState("minecraft:cactus", Map.of())}) {
      planned.put(new Position(1, 0, 0), below);

      assertEquals(Set.of(at(1, 0)), filled(), below.block());
    }
  }

  @Test
  void countsASourceOnlyThroughFacesThatLeaveAGap() {
    // Leaves close every side of themselves, and a stair closes the side it faces.
    put(0, 0, state("minecraft:oak_leaves", "waterlogged", "true"));
    put(2, 0, WATER);
    open(1, 0, WALL);

    assertEquals(Set.of(), filled());

    var stairs = new HashMap<>(Map.of("facing", "west", "half", "bottom", "shape", "straight"));
    stairs.put("waterlogged", "false");
    put(0, 0, WATER);
    open(1, 0, new BlockState("minecraft:oak_stairs", stairs));

    assertEquals(Set.of(), filled());

    stairs.put("facing", "north");
    open(1, 0, new BlockState("minecraft:oak_stairs", stairs));

    assertEquals(Set.of(at(1, 0)), filled());
  }

  @Test
  void keepsWhatElseTheKitSaysOfABlockThatItWaterlogs() {
    var said = new HashMap<>(Map.of("facing", "east", "waterlogged", "false"));
    Part dry =
        Part.earth(Bridge.GROUND, "ground", new BlockState("test:pier", said), Firmness.YIELDING);

    Part wet = BridgeWater.waterlogged(dry);

    said.put("waterlogged", "true");
    assertEquals(new BlockState("test:pier", said), wet.content());
    assertEquals(dry.role(), wet.role());
    assertEquals(dry.tag(), wet.tag());
  }
}
