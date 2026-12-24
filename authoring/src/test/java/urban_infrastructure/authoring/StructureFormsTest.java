package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.StructureForms;

final class StructureFormsTest {
  private static Box cell(long x, long y, long z) {
    var at = new Position(x, y, z);
    return new Box(at, at);
  }

  @Test
  void aCellThatExpectsABlockIsClearedOrWrittenOverThatBlockAlone() {
    var sweep = SolvedExample.line().sweep();

    var forms = StructureForms.forms(sweep, SolvedExample.cells());

    assertEquals(
        List.of(
            sweep,
            new Form.Cells(Map.of(new Position(101, 69, -23), SolvedExample.LAMP)),
            new Form.GuardedSolid(
                cell(103, 61, -19), SolvedExample.GROUND, List.of("minecraft:stone_bricks")),
            new Form.Removal(cell(103, 60, -19), List.of("minecraft:stone_bricks")),
            new Form.Removal(cell(103, 66, -20), List.of("minecraft:oak_leaves"))),
        forms);
  }
}
