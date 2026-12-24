package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;

/// The joining blocks of lines that are set up by hand, on a straight line with a deck beside them.
/// The line runs along X at Z 0, so that Z is how far a block is to the right of it.
final class JoinedLinesTest {
  private static final Brace.Parts PARTS =
      new Brace.Parts(Part.of(TypeSite.ROLES.body(), "t400", new BlockState("test:tie", Map.of())));

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  private static Frame frame(Position... deck) {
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
    frame.hostDeck.addAll(List.of(deck));
    return frame;
  }

  /// An upright line at station 2, right of the line.
  private static BraceLine upright(long x, long z, long from, long to) {
    return new BraceLine(
        0,
        PARTS,
        Optional.empty(),
        new BraceLine.End(at(x, from, z), 2, 3, z, false),
        new BraceLine.End(at(x, to, z), 2, 3, z, false),
        false);
  }

  private static List<Position> joins(Frame frame, BraceLine... lines) {
    Set<Position> lined =
        Arrays.stream(lines).flatMap(line -> line.blocks().stream()).collect(Collectors.toSet());
    return LineJoins.of(frame, List.of(lines), at -> !lined.contains(at), _ -> false).stream()
        .map(SolvedCell::at)
        .toList();
  }

  @Test
  void aBlockOfAnotherLineHoldsAnEnd() {
    // The deck is two blocks from the top of the first line, toward the line.
    Frame frame = frame(at(5, 66, 1));
    BraceLine first = upright(5, 3, 60, 66);
    BraceLine beside = upright(6, 3, 66, 68);

    assertEquals(List.of(at(5, 66, 2)), joins(frame, first));
    assertEquals(List.of(), joins(frame, first, beside));
  }

  @Test
  void aJoinStandsOverTheDeckOnlyWhenNoOtherBlockReachesIt() {
    // Toward the line the block is beside a deck block and over another. Ahead, toward the middle,
    // it is over none.
    Position under = at(5, 64, 2);
    Position beside = at(5, 66, 1);
    Position ahead = at(7, 66, 3);
    BraceLine line = upright(5, 3, 60, 66);

    assertEquals(List.of(at(6, 66, 3)), joins(frame(under, beside, ahead), line));
    assertEquals(List.of(at(5, 66, 2)), joins(frame(under, beside), line));
  }

  /// A level or climbing line of one block's step, right of the line at station 2.
  private static BraceLine step(Optional<Brace.Parts> joints, Position from, Position to) {
    return new BraceLine(
        0,
        PARTS,
        joints,
        new BraceLine.End(from, 2, 3, from.z(), false),
        new BraceLine.End(to, 2, 3, to.z(), false),
        false);
  }

  @Test
  void aJointOfAnotherLineHoldsAnEnd() {
    Frame frame = frame(at(5, 66, 1));
    BraceLine first = upright(5, 3, 60, 66);
    // Its joint is on top of the first line, and neither of its blocks shares a face with that end.
    Position from = at(4, 67, 3);
    Position to = at(5, 68, 3);

    assertEquals(List.of(at(5, 66, 2)), joins(frame, first, step(Optional.empty(), from, to)));
    assertEquals(List.of(), joins(frame, first, step(Optional.of(PARTS), from, to)));
  }

  @Test
  void aBlockOfItsOwnLineThatIsOnTheDeckHoldsAnEnd() {
    // The block under the upper end shares a face with the deck.
    Frame frame = frame(at(5, 65, 2), at(5, 60, 2));

    assertEquals(List.of(), joins(frame, upright(5, 3, 60, 66)));
  }

  @Test
  void aJointOfItsOwnLineThatIsOnTheDeckHoldsAnEnd() {
    // The joint between the two blocks of the line is on the deck, and neither block is.
    Frame frame = frame(at(5, 66, 3));
    Position from = at(4, 67, 3);
    Position to = at(5, 68, 3);

    assertEquals(
        List.of(at(4, 66, 3), at(5, 67, 3)), joins(frame, step(Optional.empty(), from, to)));
    assertEquals(List.of(), joins(frame, step(Optional.of(PARTS), from, to)));
  }

  /// A road that passes over itself has two decks in one column. What is between them is over the
  /// lower one, where what runs on it goes.
  @Test
  void aJoinStandsOverNoDeckOfAColumnWithTwo() {
    // Toward the line the block is between two deck blocks. Ahead, toward the middle, it is over
    // none.
    Frame frame = frame(at(5, 60, 2), at(5, 68, 2), at(5, 66, 1), at(6, 66, 2));

    assertEquals(List.of(at(6, 66, 3)), joins(frame, upright(5, 3, 60, 66)));
  }
}
