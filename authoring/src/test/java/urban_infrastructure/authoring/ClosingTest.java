package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import java.util.ArrayList;
import java.util.Set;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Which blocks are free for a block that joins a loose end.
final class ClosingTest {
  @Test
  void aBlockThatIsBuiltOrReservedOrLeadsOutOfAMouthIsNotFree() {
    var types = TypeText.read("bridge_type t {\n abutment = abutment\n}");
    var type = StructureType.read(TypeSite.problem(types), new Name("t"), BRIDGE);
    var frame =
        new Frame(
            type.spec(),
            new TypeRequest(
                TypeSite.straight(16),
                TypeSite.engine(),
                TypeSite.kit(),
                TypeCells.BED,
                TypeSite.ROLES,
                TypeDeck.carried(5, 1),
                TypeRequest.Choices.none()));
    var braced = new Position(5, 65, 4);
    var reserved = new Position(5, 66, 4);
    var free = new Position(5, 67, 4);
    // A clear block at the near end of the line, and the block before it, past the end.
    Set<Position> clear = Set.of(new Position(0, 65, 0));
    var mouth = new Position(-1, 65, 0);
    frame.reserved.add(reserved);

    var closing = new Closing(frame, Set.of(braced), new ArrayList<>());

    assertFalse(closing.free(braced, clear));
    assertFalse(closing.free(reserved, clear));
    assertFalse(closing.free(mouth, clear));
    assertTrue(closing.free(free, clear));
    assertTrue(closing.free(mouth, Set.of()));
  }
}
