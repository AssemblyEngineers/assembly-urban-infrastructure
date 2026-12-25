package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/// What the module reads of design text.
final class DesignTextTest {
  private static List<String> names(String text) {
    return DesignText.elements(text).stream().map(DesignText.Element::name).toList();
  }

  @Test
  void readsEachElementWithItsRecordsAndLists() {
    var elements =
        DesignText.elements(
            """
            # A bridge { with braces in a comment
            settings urban_infrastructure { clear_over_road = 4 }
            bridge_type beam {
              abutments = none
              supports = [{ part = pier every = 16 }, { part = tower at = 1/2 }]
            }
            """);

    assertEquals(
        List.of("urban_infrastructure", "beam"),
        elements.stream().map(DesignText.Element::name).toList());
    var fields = elements.getLast().fields();
    assertEquals(Optional.of("none"), fields.word("abutments"));
    assertEquals(2, fields.records("supports").size());
    assertEquals(Optional.of("1/2"), fields.records("supports").getLast().word("at"));
  }

  @Test
  void readsABrokenTextUpToTheElementItBreaks() {
    assertEquals(List.of("a"), names("road a { line = [] }\nroad b { line = }\nroad c { }"));
    assertEquals(List.of(), names("road a { line = ["));
    assertEquals(List.of(), names("road a { a = " + "[".repeat(100_000)));
  }
}
