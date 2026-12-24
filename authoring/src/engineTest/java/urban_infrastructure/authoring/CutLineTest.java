package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import earthworks.authoring.Refusal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;

/// Lines that pass through a host's deck. A line whose two ends are clear of the deck's columns
/// stays in place and is saved without the host's blocks, however wide and thick the deck is. Any
/// other stops the solve.
final class CutLineTest {
  /// A guide on each side of the deck, and one brace between the sides. `%s` places its ends.
  private static final String CROSSING =
      """
      bridge_type crossing {
        max_span = 4096
        abutment = abutment
        guides = [{ name = edge side = both across = 1 part = beam }]
        braces = [{ brace = crossbeam from = edge to = edge to_side = opposite every = 6 %s }]
      }
      """;

  private static final List<int[]> DECKS =
      List.of(new int[] {5, 1}, new int[] {5, 4}, new int[] {7, 1}, new int[] {9, 3});

  /// A line level with the surface, and one that rises through a deck of any of these depths.
  private static final List<String> THROUGH = List.of("", "from_up = -5 to_up = 3");

  private static TypeLayout lay(String ends, StructureLine line, int[] deck) {
    return EngineSite.lay(
        CROSSING.formatted(ends),
        BRIDGE,
        line,
        TypeDeck.carried(deck[0], deck[1]),
        Ground.level(70));
  }

  @Test
  void aLineThroughTheDeckWithBothEndsClearOfItStaysAndLeavesTheHostsBlocksOut() {
    StructureLine line = EngineSite.straight(36, 0, 0);
    for (int[] deck : DECKS) {
      Set<Position> host = EngineSite.hostDeck(line, deck[0], deck[1]);
      for (String ends : THROUGH) {
        TypeLayout layout = lay(ends, line, deck);
        var expected = new HashSet<Position>();
        for (BraceLine braced : layout.braceLines()) {
          assertTrue(braced.saved(), ends);
          assertFalse(host.contains(braced.from().at()) || host.contains(braced.to().at()), ends);
          assertTrue(braced.blocks().stream().anyMatch(host::contains), ends);
          braced.blocks().stream().filter(at -> !host.contains(at)).forEach(expected::add);
        }
        assertFalse(expected.isEmpty());

        Set<Position> saved =
            layout.lineCells().stream().map(SolvedCell::at).collect(Collectors.toSet());

        assertEquals(expected, saved, () -> deck[0] + " by " + deck[1] + " " + ends);
        Set<Position> set = EngineSite.lowered(layout.forms()).cells().keySet();
        assertTrue(set.containsAll(expected), ends);
        assertTrue(set.stream().noneMatch(host::contains), ends);
      }
    }
  }

  @Test
  void aLineThroughTheDeckWithAnEndOverOrUnderItStopsTheSolve() {
    StructureLine line = EngineSite.straight(36, 0, 0);
    for (int[] deck : DECKS) {
      // Both ends at the center, and one end there with the other clear of the deck.
      int toCenter = -(deck[0] / 2 + 1);
      for (String ends :
          List.of(
              "from_across = %1$d to_across = %1$d from_up = -5 to_up = 3".formatted(toCenter),
              "to_across = %d from_up = -5 to_up = 3".formatted(toCenter))) {
        var refused = assertThrows(Refusal.class, () -> lay(ends, line, deck));

        assertTrue(
            refused.getMessage().contains("which is the deck of the host"), refused.getMessage());
      }
    }
  }

  /// The arch and the truss run a level crossbeam from under one side to under the other, which the
  /// deck of a climbing host's lower side meets.
  @Test
  void theArchAndTheTrussLayOutOnClimbingHostsWithWiderAndThickerDecks() {
    for (int[] deck : DECKS) {
      for (String name : List.of("std_arch", "std_truss")) {
        String source = EngineSite.builtIn(name).replaceAll("max_span = \\d+", "max_span = 4096");
        for (long[] run : new long[][] {{60, 0}, {42, 42}, {50, 25}, {20, -40}}) {
          StructureLine line = EngineSite.straight(run[0], 7, run[1]);
          TypeLayout layout =
              EngineSite.lay(
                  source, BRIDGE, line, TypeDeck.carried(deck[0], deck[1]), Ground.level(70));

          Set<Position> host = EngineSite.hostDeck(line, deck[0], deck[1]);
          Set<Position> set = EngineSite.lowered(layout.forms()).cells().keySet();
          assertTrue(set.stream().noneMatch(host::contains), () -> name + " " + line.corners());
        }
      }
    }
  }
}
