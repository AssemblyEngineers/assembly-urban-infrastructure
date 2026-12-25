package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SelectedStructureTest {
  private static final Set<String> KINDS = Set.of("bridge");

  private static final String TEXT =
      """
      # bridge arch { carries = commented_out }
      road arch { line = [[0, 64, 0], [8, 64, 0]] }
      bridge other { note = "bridge arch {" width = 5 }
      bridge arch {
        # carries = not_this
        path = [[0, 64, 0], [20, 66, 0]]
        deck = { carries = nested max_grade = -1/6 }
        width = 7
      }
      bridge over { carries = main_street from = 4 }
      """;

  private static Optional<Map<String, String>> members(String text, String name) {
    return SelectedStructure.find(text, name, KINDS).map(SelectedStructure::members);
  }

  @Test
  void readsTheMembersOfTheStructureOfThatName() {
    var arch = members(TEXT, "arch").orElseThrow();
    var over = members(TEXT, "over").orElseThrow();

    assertEquals(Set.of("path", "deck", "width"), arch.keySet());
    assertEquals("7", arch.get("width"));
    assertEquals(Map.of("carries", "main_street", "from", "4"), over);
  }

  @Test
  void findsNoStructureUnderAnotherName() {
    assertEquals(Optional.empty(), members(TEXT, "road"));
    assertEquals(Optional.empty(), members(TEXT, "commented_out"));
    assertEquals(Optional.empty(), members("", "arch"));
  }

  @Test
  void findsNoStructureInsideAnotherBlock() {
    var nested = "site s { bridge arch { width = 3 } } bridge arch { width = 5 }";

    assertEquals(Optional.of(Map.of("width", "5")), members(nested, "arch"));
  }

  @Test
  void readsBrokenTextAsFarAsItGoes() {
    var open = members("bridge arch { carries = road from = \"unfinished", "arch");

    assertEquals(Optional.of(Map.of("carries", "road")), open);
  }

  @Test
  void stopsAtTheEndOfTheBlock() {
    var first = members("bridge a { width = 5 } bridge b { carries = road }", "a");

    assertEquals(Optional.of(Map.of("width", "5")), first);
  }
}
