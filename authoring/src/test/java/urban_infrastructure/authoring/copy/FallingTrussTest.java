package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.copy.SurveySite.box;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.junit.jupiter.api.Test;

/// A truss bridge 55 blocks long whose deck falls 6 from west to east. Its web is two blocks thick
/// where the deck steps down, so lines that are not the web's run through it as full as those that
/// are.
class FallingTrussTest {
  /// The blocks of the bridge, a line each as `x y z block`, the ground left out.
  private static List<String> cells() {
    try (var reader =
        new BufferedReader(
            new InputStreamReader(
                FallingTrussTest.class.getResourceAsStream("falling_truss.txt"),
                StandardCharsets.UTF_8))) {
      return reader.lines().toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Test
  void aWebOfAFallingDeckIsReadOnce() {
    var site = new SurveySite().fill(box(-4, -29, -5, 50, -24, 5), "stone");
    for (String line : cells()) {
      String[] cell = line.split(" ");
      long x = Long.parseLong(cell[0]);
      long y = Long.parseLong(cell[1]);
      long z = Long.parseLong(cell[2]);
      site.fill(box(x, y, z, x, y, z), cell[3]);
    }

    var proposal = (SurveyProposal) site.surveyed(box(-4, -29, -5, 50, 16, 5)).survey();

    String braces =
        proposal.elements().getFirst().members().stream()
            .filter(edit -> edit.member().text().equals("braces"))
            .findFirst()
            .orElseThrow()
            .text();
    assertTrue(braces.contains("every = 6 step = 1/2"), braces);
    assertTrue(braces.contains("every = 6 step = -1/2"), braces);
    String summary = proposal.summary();
    assertFalse(summary.contains("Added,"), summary);
    var drawn = Pattern.compile("draws (\\d+) of the (\\d+) blocks").matcher(summary);
    assertTrue(drawn.find(), summary);
    assertTrue(Integer.parseInt(drawn.group(2)) - Integer.parseInt(drawn.group(1)) <= 18, summary);
    assertTrue(summary.contains("(6 of minecraft:spruce_planks)"), summary);
  }
}
