package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;

final class StructureWaterTest {
  private static final BlockState STONE = new BlockState("minecraft:stone", Map.of());

  /// A cell cleared between two sources becomes one. It is a spill where it could pour out, but not
  /// where the only way out is a cell that the structure means water to run into.
  @Test
  void aNewSourceThatPoursOnlyIntoTheWaterwayIsNoSpill() {
    var cleared = new Position(1, 64, 0);
    var ahead = new Position(2, 64, 0);

    assertEquals(
        List.of(new StructureWater.Spill(cleared, ahead, false)),
        water(cleared, ahead, _ -> false, _ -> false).spills());
    assertEquals(List.of(), water(cleared, ahead, ahead::equals, _ -> false).spills());
    assertEquals(Set.of(cleared), water(cleared, ahead, ahead::equals, _ -> false).flooded());
  }

  /// A dam fills one of the two sources beside a cell of its spillway, though the lake still stands
  /// there when the weir is solved.
  @Test
  void aCellBecomesNoSourceWhereAnotherElementFillsOneBesideIt() {
    var cleared = new Position(1, 64, 0);
    var ahead = new Position(2, 64, 0);
    var beside = new Position(0, 64, 0);

    assertEquals(Set.of(), water(cleared, ahead, ahead::equals, beside::equals).flooded());
  }

  private static StructureWater.Water water(
      Position cleared,
      Position ahead,
      Predicate<Position> waterway,
      Predicate<Position> filledToo) {
    var sources = Set.of(new Position(0, 64, 0), new Position(1, 64, 1));
    Function<Position, Optional<BlockState>> before =
        at ->
            Optional.of(
                sources.contains(at) ? WeirSite.WATER : at.equals(ahead) ? WeirSite.AIR : STONE);
    return StructureWater.of(
        before,
        new WeirSite().record(),
        new Lowered(Map.of(), Map.of()),
        List.of(new SolvedCell(cleared, null, null)),
        Map.of(),
        waterway,
        waterway,
        filledToo);
  }
}
