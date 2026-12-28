package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;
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
            new Form.Cells(
                Map.of(
                    new Position(101, 69, -23),
                    SolvedExample.LAMP,
                    new Position(105, 62, -19),
                    SolvedExample.WATER)),
            new Form.GuardedSolid(
                cell(103, 61, -19), SolvedExample.GROUND, List.of("minecraft:stone_bricks")),
            new Form.Removal(cell(103, 60, -19), List.of("minecraft:stone_bricks")),
            new Form.Removal(cell(103, 66, -20), List.of("minecraft:oak_leaves"))),
        forms);
  }

  /// A cell of open water keeps its owner once the block that was there to take is gone, so it is
  /// laid as a part whatever it expects.
  @Test
  void openWaterIsLaidWhateverItExpects() {
    var sweep = SolvedExample.line().sweep();
    var dug = new Position(105, 61, -19);

    var forms =
        StructureForms.forms(
            sweep, List.of(new SolvedCell(dug, SolvedExample.BRICKS, SolvedExample.WATER)));

    assertEquals(List.of(sweep, new Form.Cells(Map.of(dug, SolvedExample.WATER))), forms);
  }
}
