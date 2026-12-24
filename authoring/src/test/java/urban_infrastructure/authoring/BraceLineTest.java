package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Which line has a block that two lines reach, which decides how a saved block is turned.
final class BraceLineTest {
  private static final Brace.Parts PARTS =
      new Brace.Parts(
          Part.of(
              TypeSite.ROLES.body(), "t400", new BlockState("test:hanger", java.util.Map.of())));

  /// An upright or a level line of a record, from one block to another.
  private static BraceLine line(int row, Position from, Position to) {
    return new BraceLine(row, PARTS, Optional.empty(), end(from), end(to), false);
  }

  private static BraceLine.End end(Position at) {
    return new BraceLine.End(at, 0, 0, 0, false);
  }

  private static Position at(long x, long y) {
    return new Position(x, y, 0);
  }

  @Test
  void theLaterLineOfOneRecordHasABlockThatBothReach() {
    BraceLine first = line(0, at(0, 0), at(2, 0));
    BraceLine later = line(0, at(2, 0), at(2, 2));

    var holders = BraceLayout.holders(List.of(first, later));

    assertEquals(later, holders.get(at(2, 0)));
    assertEquals(first, holders.get(at(1, 0)));
  }

  @Test
  void theRecordWrittenFirstHasABlockThatTwoRecordsReach() {
    BraceLine first = line(0, at(0, 0), at(2, 0));
    BraceLine second = line(1, at(2, 0), at(2, 2));

    var holders = BraceLayout.holders(List.of(first, second));

    assertEquals(first, holders.get(at(2, 0)));
    assertEquals(second, holders.get(at(2, 1)));
  }
}
