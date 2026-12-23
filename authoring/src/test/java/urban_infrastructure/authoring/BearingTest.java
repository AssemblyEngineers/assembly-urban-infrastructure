package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;
import static urban_infrastructure.authoring.StructureType.Kind.WALL;
import static urban_infrastructure.authoring.TypeCells.LINE;

import java.util.OptionalLong;
import java.util.function.LongBinaryOperator;
import org.assemblyengine.extension.api.Name;
import org.junit.jupiter.api.Test;

/// What each part of a structure does where a column of ground bears nothing.
final class BearingTest {
  /// Ground 10 blocks under the line, except for the columns where `height` gives the line's own
  /// lowest value, which bear nothing.
  private record Holed(LongBinaryOperator height) implements Ground {
    @Override
    public OptionalLong bearing(long x, long z) {
      long found = height.applyAsLong(x, z);
      return found == Long.MIN_VALUE ? OptionalLong.empty() : OptionalLong.of(found);
    }

    @Override
    public long surface(long x, long z) {
      return LINE - 10;
    }

    @Override
    public Stand stand(SupportPlace place) {
      return Stand.here();
    }

    @Override
    public int abutment(boolean atStart) {
      return 1;
    }

    @Override
    public boolean fallsAway(long x, long z, long top) {
      return false;
    }
  }

  private static Ground holes(LongBinaryOperator height) {
    return new Holed(height);
  }

  private static Ground hole(long station) {
    return holes((x, _) -> x == station ? Long.MIN_VALUE : LINE - 10);
  }

  private static TypeCells bridge(Ground ground) {
    return TypeCells.of(
        BRIDGE,
        "abutment = abutment supports = [ { part = pier at = 1/2 } ]",
        16,
        TypeDeck.section(new Name("deck_5")),
        ground,
        TypeRequest.Choices.none());
  }

  private static TypeCells wall(String members, Ground ground) {
    return TypeCells.of(
        WALL,
        "part = stone top_height = 4 " + members,
        16,
        TypeDeck.none(),
        ground,
        TypeRequest.Choices.none());
  }

  private static String stop(Runnable lay) {
    return assertThrows(Refusal.class, lay::run).getMessage();
  }

  @Test
  void aSupportOverAHoleIsLeftOutWhole() {
    TypeCells cells = bridge(hole(8));

    assertEquals("0 deck", cells.column(8, 0));
    assertEquals("no_bearing", cells.layout.line().supports().getFirst().reason());
  }

  @Test
  void anAbutmentWithNoBearingStops() {
    assertEquals(
        "The ground bears nothing under the abutment at station 0.", stop(() -> bridge(hole(0))));
  }

  @Test
  void aColumnOfAWallOverAHoleStops() {
    assertEquals(
        "The ground bears nothing under a column of the wall at station 8.",
        stop(() -> wall("", hole(8))));
  }

  @Test
  void aBatteredFaceThatWouldStandOverAHoleStops() {
    Ground front = holes((_, z) -> z == 1 ? Long.MIN_VALUE : LINE - 10);

    assertEquals(
        "The ground bears nothing under a column of the wall at station 0.",
        stop(() -> wall("batter = 1/4", front)));
  }

  @Test
  void thereIsNoWallAndNoCopingWhereTheGroundStandsAboveItsTop() {
    Ground hill = holes((x, _) -> x == 8 ? LINE + 10 : LINE - 10);

    TypeCells cells = wall("coping = coping", hill);

    assertEquals("", cells.column(8, 0));
    assertEquals("-9..4 stone, 5 coping", cells.column(7, 0));
  }
}
