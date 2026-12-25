package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SelectedStructureTest {
  private static final Set<String> KINDS = Set.of("bridge");

  private static final String TEXT =
      """
      road arch { line = [[0, 64, 0], [8, 64, 0]] }
      bridge arch {
        # a comment with a brace }
        path = [[0, 64, 0], [20, 66, 0]]
        deck = { max_grade = -1/6 }
      }
      bridge over { carries = main_street from = 4 }
      """;

  private static Optional<String> kind(String text, String name) {
    return Optional.ofNullable(SelectedStructure.find(text, name, KINDS).structure())
        .map(SelectedStructure::kind);
  }

  private static boolean read(String text, String name) {
    return SelectedStructure.find(text, name, KINDS).read();
  }

  @Test
  void findsTheStructureOfThatName() {
    assertEquals(Optional.of("bridge"), kind(TEXT, "arch"));
    assertEquals(Optional.of("bridge"), kind(TEXT, "over"));
  }

  @Test
  void findsNoStructureUnderAnotherName() {
    assertEquals(Optional.empty(), kind(TEXT, "road"));
    assertEquals(Optional.empty(), kind("", "arch"));
    assertEquals(Optional.empty(), kind("road arch { }", "arch"));
  }

  @Test
  void findsNoStructureInACommentOrAString() {
    assertEquals(Optional.empty(), kind("# bridge arch { }", "arch"));
    assertEquals(Optional.empty(), kind("road r { note = \"bridge arch {\" }", "arch"));
  }

  @Test
  void findsNoStructureInsideAnotherBlock() {
    assertEquals(Optional.empty(), kind("site s { bridge arch { width = 3 } }", "arch"));
  }

  @Test
  void countsNoBracesInAString() {
    var text = "road r { note = \"}\" bridge inner { } } road s { note = \"{\" } bridge arch { }";

    assertEquals(Optional.empty(), kind(text, "inner"));
    assertEquals(Optional.of("bridge"), kind(text, "arch"));
  }

  @Test
  void readsBrokenTextAsFarAsItGoes() {
    assertEquals(Optional.of("bridge"), kind("bridge arch { carries = \"unfinished", "arch"));
  }

  @Test
  void saysWhenBrokenTextKeepsItFromTheElement() {
    for (var above :
        List.of(
            "post extra { size = 3; }",
            "Post extra { }",
            "post extra { size = ",
            "post extra { note = \"unfinished",
            "}",
            "\uFEFF")) {
      var text = above + "\nbridge arch { width = 5 }\n";

      assertEquals(Optional.empty(), kind(text, "arch"), above);
      assertFalse(read(text, "arch"), above);
    }
  }

  @Test
  void countsAnElementThatIsNoStructureAsRead() {
    assertTrue(read(TEXT, "main_street"));
    assertTrue(read(TEXT + "# a last comment", "main_street"));
    assertTrue(read("road main_street { }\nPost extra { }", "main_street"));
  }
}
