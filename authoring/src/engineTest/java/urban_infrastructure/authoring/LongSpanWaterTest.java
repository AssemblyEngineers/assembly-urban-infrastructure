package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureForms;

/// A suspension bridge with both towers in wide water, under a kit whose tower block can be
/// waterlogged, as a wall can.
final class LongSpanWaterTest {
  private static final long SURFACE = 40;

  private static final String TOWER = "test:tower";

  private static BridgeSite towersInWater() {
    BridgeSite site = BridgeSite.straight("std_suspension", 96);
    site.engine = forms -> EngineLowering.lower(EngineSite.BOX, forms);
    site.bridge.put("width", 5L);
    site.ground = (x, _) -> x <= 12 || x >= 84 ? 63 : 35;
    for (long x = 13; x <= 83; x++) {
      for (long y = 36; y <= SURFACE; y++) {
        for (long z = -12; z <= 12; z++) {
          site.blocks.put(new Position(x, y, z), "minecraft:water");
        }
      }
    }
    site.bridge.put("in_water", 1);
    site.defaults.put(TOWER, Map.of("waterlogged", "false"));
    return site;
  }

  /// The cells of the tower block in the finished bridge whose part says this of `waterlogged`,
  /// where a part that says nothing is dry.
  private static Set<Position> towers(BridgeSite site, Solved solved, String waterlogged) {
    var parts = solved.cells().stream().filter(cell -> cell.expected() == null).toList();
    var lowered = (Lowered) site.asLowered(StructureForms.forms(solved.line().sweep(), parts));
    return lowered.cells().entrySet().stream()
        .filter(cell -> {
          var content = cell.getValue().part().orElseThrow().content();
          return content.block().equals(TOWER)
              && content.property("waterlogged", "false").equals(waterlogged);
        })
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }

  @Test
  void standsTheTowersOfASuspensionBridgeInWaterAndWritesThemWaterlogged() {
    BridgeSite site = towersInWater();

    Solution solution = site.solved();
    Solved solved = site.accept(solution);

    Set<Position> wet = towers(site, solved, "true");
    Set<Position> dry = towers(site, solved, "false");
    assertFalse(wet.isEmpty());
    assertEquals(Set.of(), wet.stream().filter(at -> at.y() > SURFACE).collect(Collectors.toSet()));
    assertFalse(dry.isEmpty());
    assertEquals(
        Set.of(), dry.stream().filter(at -> at.y() <= SURFACE).collect(Collectors.toSet()));
    assertTrue(solution.summary().contains("water_unchanged"), solution.summary());
  }
}
