package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.testkit.FakeStudioContext;
import org.junit.jupiter.api.Test;

/// Holds the module's resources to Studio's color tokens. `TokenLint` reads Java alone, so it does
/// not see them.
class ResourceColorsTest {
  private static final Path RESOURCES = Path.of("studio/src/main/resources");

  /// A color written out, as hex digits or as a call.
  private static final Pattern LITERAL =
      Pattern.compile("#\\p{XDigit}{6}|\\b0x\\p{XDigit}{6}|\\b(?:rgba?|hsla?)\\(");

  /// A stroke of a picture, with the color it names. A `-` leaves the color to Studio.
  private static final Pattern STROKE = Pattern.compile("(?m)^(?:line|fill) (\\S+) ");

  @Test
  void writeNoColorOut() throws IOException {
    var found = new ArrayList<String>();
    for (var file : resources()) {
      var matcher = LITERAL.matcher(Files.readString(file));
      while (matcher.find()) {
        found.add(file + ": " + matcher.group());
      }
    }

    assertEquals(List.of(), found);
  }

  @Test
  void drawPicturesInColorsThatStudioHas() throws Exception {
    var named = new ArrayList<String>();
    for (var file : resources()) {
      var matcher = STROKE.matcher(Files.readString(file));
      while (matcher.find()) {
        named.add(matcher.group(1));
      }
    }
    var colors = named.stream().filter(name -> !name.equals("-")).distinct().sorted().toList();

    assertFalse(colors.isEmpty(), "no stroke names a color");
    SwingUtilities.invokeAndWait(() -> {
      try (var context = new FakeStudioContext()) {
        // Studio's tokens throw on a name they do not have.
        colors.forEach(context.tokens()::color);
      }
    });
  }

  private static List<Path> resources() throws IOException {
    try (var files = Files.walk(RESOURCES)) {
      return files.filter(Files::isRegularFile).sorted().toList();
    }
  }
}
