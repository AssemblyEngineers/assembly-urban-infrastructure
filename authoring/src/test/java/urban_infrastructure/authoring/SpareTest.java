package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.StructureType.Kind.WALL;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;

/// Which part a saved block takes when two stretches that were given up reach it.
final class SpareTest {
  private static final Part HIGH = part("high");
  private static final Part LOW = part("low");

  private static Part part(String name) {
    return Part.of(TypeSite.ROLES.body(), "t500", new BlockState("test:" + name, Map.of()));
  }

  /// A line on the diagonal, where neighboring offsets have blocks in common.
  private static Frame frame() {
    var types = TypeText.read("wall_type t { part = stone }");
    var type = StructureType.read(TypeSite.problem(types), new Name("t"), WALL);
    StructureLine line =
        TypeSite.line(List.of(new Position(0, 64, 0), new Position(20, 64, 20)), List.of(0L, 0L));
    return new Frame(
        type.spec(),
        new TypeRequest(
            line,
            TypeSite.engine(),
            TypeSite.kit(),
            Ground.level(54),
            TypeSite.ROLES,
            TypeDeck.none()));
  }

  private static List<Columns.Span> span(Part part, int rank) {
    return List.of(new Columns.Span(0, 0, part, rank, null));
  }

  /// A station's column of each of two offsets that have a block in common.
  private record Shared(long near, int nearAt, long far, int farAt, Position block) {}

  private static Shared shared(Frame frame) {
    for (int one = 4; one < 16; one++) {
      for (int other = 4; other < 16; other++) {
        for (long across = 1; across < 6; across++) {
          for (Position block : frame.blocks(across, one, 0)) {
            if (frame.blocks(across + 1, other, 0).contains(block)) {
              return new Shared(across, one, across + 1, other, block);
            }
          }
        }
      }
    }
    throw new AssertionError("no two offsets have a block in common");
  }

  private static String at(Spare spare, Position block) {
    List<SolvedCell> cells = spare.cells(Set.of());
    var found = cells.stream().filter(cell -> cell.at().equals(block)).toList();
    assertEquals(1, found.size());
    return found.getFirst().part().content().block();
  }

  @Test
  void theHigherRankHasTheBlockAndThenTheOffsetNearerTheLine() {
    Frame frame = frame();
    Shared shared = shared(frame);
    Position block = shared.block();

    var ranked = new Spare(frame);
    ranked.add(shared.near(), shared.nearAt(), span(LOW, 400));
    ranked.add(shared.far(), shared.farAt(), span(HIGH, 500));
    var reversed = new Spare(frame);
    reversed.add(shared.far(), shared.farAt(), span(HIGH, 500));
    reversed.add(shared.near(), shared.nearAt(), span(LOW, 400));
    var near = new Spare(frame);
    near.add(shared.far(), shared.farAt(), span(LOW, 500));
    near.add(shared.near(), shared.nearAt(), span(HIGH, 500));

    assertTrue(frame.reserved.isEmpty());
    assertEquals("test:high", at(ranked, block));
    assertEquals("test:high", at(reversed, block));
    assertEquals("test:high", at(near, block));
  }

  @Test
  void aBlockThatAStretchOfTheSweepStillTakesIsNotSavedAgain() {
    Frame frame = frame();
    Shared shared = shared(frame);
    frame.columns.claim(shared.near(), shared.nearAt(), 0, 0, LOW, 400, null);

    var spare = new Spare(frame);
    spare.add(shared.far(), shared.farAt(), span(HIGH, 500));

    assertTrue(spare.cells(Set.of()).stream().noneMatch(cell -> cell.at().equals(shared.block())));
  }

  @Test
  void aBraceTakesABlockFromALowerRankAndNotFromAHigherOne() {
    Frame frame = frame();
    Shared shared = shared(frame);

    var lower = new Spare(frame);
    lower.add(shared.far(), shared.farAt(), span(LOW, PartClasses.BRACE - 1));
    var higher = new Spare(frame);
    higher.add(shared.far(), shared.farAt(), span(HIGH, PartClasses.BRACE + 1));

    Set<Position> braced = Set.of(shared.block());
    assertTrue(lower.cells(braced).stream().noneMatch(cell -> cell.at().equals(shared.block())));
    assertTrue(higher.cells(braced).stream().anyMatch(cell -> cell.at().equals(shared.block())));
  }
}
