package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import earthworks.authoring.Refusal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Why a saved line stops a solve: the Engine does not lower it. The stop names the record of the
/// line at fault, which here is the second of two.
final class LineBlocksTest {
  private static final String BAD = "test:rail";

  private static BraceLine line(int row, String block, long x) {
    var parts =
        new Brace.Parts(Part.of(TypeSite.ROLES.body(), "t400", new BlockState(block, Map.of())));
    return new BraceLine(
        row,
        parts,
        Optional.empty(),
        new BraceLine.End(new Position(x, 66, 3), 2, 3, 3, false),
        new BraceLine.End(new Position(x, 68, 3), 2, 3, 3, false),
        true);
  }

  private static boolean has(List<Form> forms, String block) {
    return forms.stream()
        .flatMap(form -> ((Form.Sweep) form).braces().stream())
        .anyMatch(brace -> brace.parts().flat().content().block().equals(block));
  }

  /// The stop for two lines, the second of the block that `lower` does not take.
  private static String stop(Function<List<Form>, Lowering> lower) {
    var types = TypeText.read("bridge_type t {\n abutment = abutment\n}");
    var type = StructureType.read(TypeSite.problem(types), new Name("t"), BRIDGE);
    var frame =
        new Frame(
            type.spec(),
            new TypeRequest(
                TypeSite.straight(16),
                lower,
                TypeSite.kit(),
                TypeCells.BED,
                TypeSite.ROLES,
                TypeDeck.carried(5, 1),
                TypeRequest.Choices.none()));
    var lines = List.of(line(0, "test:tie", 4), line(1, BAD, 6));

    return assertThrows(Refusal.class, () -> LineBlocks.lower(frame, lines)).getMessage();
  }

  /// A lowering that refuses whatever has the bad block in it.
  private static Function<List<Form>, Lowering> refusing(String cause) {
    return forms ->
        has(forms, BAD) ? new LoweringRefused(List.of(cause)) : TypeSite.engine().apply(forms);
  }

  /// A lowering that leaves one block of the second line out of what it gives.
  private static Function<List<Form>, Lowering> without(Position left) {
    return forms -> {
      var lowered = (Lowered) TypeSite.engine().apply(forms);
      Map<Position, LoweredCell> cells = new LinkedHashMap<>(lowered.cells());
      cells.remove(left);
      return new Lowered(cells, lowered.slots());
    };
  }

  @Test
  void theEnginesReasonIsPassedOnAtTheRecordOfTheLineItRefuses() {
    assertEquals(
        "The type t cannot be laid out: record 2 of braces: a line cannot be planned:"
            + " undeclared_direction.",
        stop(refusing("undeclared_direction")));
  }

  @Test
  void aLineThatTheEngineRefusesAsOutsideTheSiteSaysSoAtItsRecord() {
    assertEquals(
        "The type t cannot be laid out: record 2 of braces: a line reaches outside the assembly.",
        stop(refusing("outside_bounds")));
  }

  @Test
  void aLineWithAnEndThatIsNotLoweredStopsAtItsRecord() {
    for (Position end : List.of(new Position(6, 66, 3), new Position(6, 68, 3))) {
      assertEquals(
          "The type t cannot be laid out: record 2 of braces: a line reaches outside the assembly.",
          stop(without(end)));
    }
  }
}
