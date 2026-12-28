package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.extension.api.lowering.Firmness;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Bridge;
import urban_infrastructure.authoring.check.ShapedSides;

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
    return StructureWater.fill(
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

  /// North, east, south and west of a cell, in the order of [ShapedSides].
  private static final List<Position> BESIDE = List.of(at(0, -1), at(1, 0), at(0, 1), at(-1, 0));

  @Test
  void countsASourceWhereTheTwoFacesBetweenLeaveAQuarterOpen() {
    for (ShapedSides.Shaped into : ShapedSides.all()) {
      for (ShapedSides.Shaped from : ShapedSides.all()) {
        for (int side = 0; side < 4; side++) {
          planned.clear();
          open.clear();
          BESIDE.forEach(beside -> planned.put(beside, ROCK));
          // One plain source on another side that lets water in, and the block under test.
          for (int other = 0; other < 4; other++) {
            if (other != side && into.sides().get(other) != 15) {
              planned.put(BESIDE.get(other), WATER);
              break;
            }
          }
          planned.put(BESIDE.get(side), from.wet());
          open(0, 0, into.dry());

          boolean passes = (into.sides().get(side) | from.sides().get((side + 2) % 4)) != 15;

          assertEquals(
              passes,
              filled().contains(at(0, 0)),
              into.dry() + " from " + from.dry() + " on side " + side);
        }
      }
    }
  }

  @Test
  void findsAWayOutOfASourceThroughEachSideThatItLeavesOpenAndUnderIt() {
    Position at = at(0, 0);
    var below = new Position(0, 0, 0);
    for (ShapedSides.Shaped source : ShapedSides.all()) {
      for (int side = 0; side < 4; side++) {
        Position beside = BESIDE.get(side);

        assertEquals(
            source.sides().get(side) != 15 ? Optional.of(beside) : Optional.empty(),
            StructureWater.wayOut(
                at, source.wet(), next -> Optional.of(next.equals(beside) ? AIR : ROCK)),
            source.dry() + " on side " + side);
      }
      assertEquals(
          source.under() ? Optional.empty() : Optional.of(below),
          StructureWater.wayOut(
              at, source.wet(), next -> Optional.of(next.equals(below) ? AIR : ROCK)),
          source.dry() + " under");
    }
  }

  @Test
  void letsWaterOutIntoWhatItRunsIntoAndNothingElse() {
    Position beside = BESIDE.getFirst();
    for (BlockState there :
        List.of(
            AIR,
            state("minecraft:water", "level", "3"),
            new BlockState("minecraft:torch", Map.of()),
            new BlockState("minecraft:short_grass", Map.of()),
            new BlockState("minecraft:white_carpet", Map.of()),
            new BlockState("minecraft:snow", Map.of("layers", "1")))) {
      assertEquals(Optional.of(beside), wayOut(beside, there), there.block());
    }
    for (BlockState there :
        List.of(
            ROCK,
            WATER,
            WALL,
            new BlockState("minecraft:ladder", Map.of()),
            new BlockState("minecraft:sugar_cane", Map.of()),
            new BlockState("minecraft:piston_head", Map.of()))) {
      assertEquals(Optional.empty(), wayOut(beside, there), there.block());
    }
  }

  @Test
  void waterloggedCampfiresHoldWaterBackBelowButLetItOutBesideThem() {
    Position at = at(0, 0);
    var below = new Position(0, 0, 0);
    Position beside = BESIDE.getFirst();
    for (String block : List.of("minecraft:campfire", "minecraft:soul_campfire")) {
      BlockState fire = state(block, "waterlogged", "true");

      assertEquals(
          Optional.empty(),
          StructureWater.wayOut(at, fire, next -> Optional.of(next.equals(below) ? AIR : ROCK)),
          block);
      assertEquals(
          Optional.of(beside),
          StructureWater.wayOut(at, fire, next -> Optional.of(next.equals(beside) ? AIR : ROCK)),
          block);
    }
  }

  private static Optional<Position> wayOut(Position beside, BlockState there) {
    return StructureWater.wayOut(
        at(0, 0), WATER, next -> Optional.of(next.equals(beside) ? there : ROCK));
  }

  @Test
  void keepsWhatElseTheKitSaysOfABlockThatItWaterlogs() {
    var said = new HashMap<>(Map.of("facing", "east", "waterlogged", "false"));
    Part dry =
        Part.earth(Bridge.GROUND, "ground", new BlockState("test:pier", said), Firmness.YIELDING);

    Part wet = StructureWater.waterlogged(dry);

    said.put("waterlogged", "true");
    assertEquals(new BlockState("test:pier", said), wet.content());
    assertEquals(dry.role(), wet.role());
    assertEquals(dry.tag(), wet.tag());
  }
}
