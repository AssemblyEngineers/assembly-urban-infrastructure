package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;

/// Which blocks are free for a block that joins a loose end, and which filled ones are still set.
final class ClosingTest {
  private static Frame frame() {
    var types = TypeText.read("bridge_type t {\n abutment = abutment\n}");
    var type = StructureType.read(TypeSite.problem(types), new Name("t"), BRIDGE);
    return new Frame(
        type.spec(),
        new TypeRequest(
            TypeSite.straight(16),
            TypeSite.engine(),
            TypeSite.kit(),
            TypeCells.BED,
            TypeSite.ROLES,
            TypeDeck.carried(5, 1),
            TypeRequest.Choices.none()));
  }

  /// A sweep along the line with a block on it at every station, or with none.
  private static Form.Sweep sweep(boolean filled) {
    Part part = Part.of(TypeSite.ROLES.body(), "t700", new BlockState("test:laid", Map.of()));
    List<Section> sections = filled ? List.of(new Section(0, 0, part)) : List.of();
    return new Form.Sweep(
        List.of(new Anchor.At(new Position(0, 64, 0)), new Anchor.At(new Position(16, 64, 0))),
        List.of(0L, 0L),
        Path.Laying.WALKED,
        List.of(),
        List.of(),
        List.of(new Key(new Place.Station(0), sections)),
        List.of());
  }

  /// A joint gives way to a block that the Engine filled, so that block is saved where only the
  /// filling gave it.
  @Test
  void aFilledBlockWhereAJointWouldBeIsSet() {
    var cells = new ArrayList<SolvedCell>();
    var at = new Position(5, 64, 0);
    var closing = new Closing(frame(), Set.of(), Set.of(at), cells);

    closing.fills(sweep(false), sweep(true));

    assertTrue(cells.stream().anyMatch(cell -> cell.at().equals(at)));
  }

  @Test
  void aBlockThatIsBuiltOrReservedOrLeadsOutOfAMouthIsNotFree() {
    Frame frame = frame();
    var joint = new Position(5, 68, 4);
    var braced = new Position(5, 65, 4);
    var reserved = new Position(5, 66, 4);
    var free = new Position(5, 67, 4);
    // A clear block at the near end of the line, and the block before it, past the end.
    Set<Position> clear = Set.of(new Position(0, 65, 0));
    var mouth = new Position(-1, 65, 0);
    frame.reserved.add(reserved);

    var closing = new Closing(frame, Set.of(braced), Set.of(joint), new ArrayList<>());

    assertFalse(closing.free(braced, clear));
    assertFalse(closing.free(joint, clear));
    assertFalse(closing.free(reserved, clear));
    assertFalse(closing.free(mouth, clear));
    assertTrue(closing.free(free, clear));
    assertTrue(closing.free(mouth, Set.of()));
  }
}
