package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The joining blocks of a bridge turned a quarter at a time are its joining blocks turned. The
/// lines are ones whose other blocks turn with them too, which beside a host's deck not every line
/// does.
final class TurnedJoinTest {
  private record Run(String name, long east, long up, long south) {}

  private static final List<Run> RUNS =
      List.of(
          new Run("std_arch", 85, 10, 51),
          new Run("covered_bridge", 60, 5, 30),
          new Run("covered_bridge", 60, 7, 20),
          new Run("covered_bridge", 85, 14, 43));

  private static Set<Position> joins(String name, long east, long up, long south) {
    String source = EngineSite.builtIn(name).replaceAll("max_span = \\d+", "max_span = 4096");
    TypeLayout layout =
        EngineSite.lay(
            source,
            BRIDGE,
            EngineSite.straight(east, up, south),
            TypeDeck.carried(5, 1),
            Ground.level(70));
    return layout.joins().stream().map(join -> join.at()).collect(Collectors.toSet());
  }

  /// A quarter turn about the start of the lines, which is at X 0 and Z 0.
  private static Position turned(Position at) {
    return new Position(-at.z(), at.y(), at.x());
  }

  @Test
  void theJoinsTurnWithTheBridge() {
    for (Run run : RUNS) {
      long east = run.east();
      long south = run.south();
      Set<Position> expected = joins(run.name(), east, run.up(), south);
      assertFalse(expected.isEmpty(), run::toString);
      for (int turn = 1; turn < 4; turn++) {
        long next = -south;
        south = east;
        east = next;
        expected = expected.stream().map(TurnedJoinTest::turned).collect(Collectors.toSet());

        assertEquals(expected, joins(run.name(), east, run.up(), south), run + " turn " + turn);
      }
    }
  }
}
