package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/// Holds the check to sharing no layout code with a solver. It reads the sources, since a constant
/// of another class leaves no trace in a class file.
final class CheckImportsTest {
  private static final Path SOURCES =
      Path.of("authoring/src/main/java/urban_infrastructure/authoring/check");

  private static final Pattern OURS = Pattern.compile("urban_infrastructure(\\.\\w+)+");

  /// The check itself, the two classes of the authoring part that are no layout, and the reader of
  /// a solved file.
  private static final Pattern ALLOWED =
      Pattern.compile(
          "urban_infrastructure\\.(authoring(\\.check(\\..*)?|\\.KeepOut|\\.Refusal)?"
              + "|Solved(Cell)?)");

  @Test
  void theCheckNamesNoClassOfALayout() throws IOException {
    var sources = new ArrayList<Path>();
    try (var files = Files.newDirectoryStream(SOURCES, "*.java")) {
      files.forEach(sources::add);
    }
    var named = new ArrayList<String>();

    for (Path source : sources) {
      var found = OURS.matcher(Files.readString(source));
      while (found.find()) {
        if (!ALLOWED.matcher(found.group()).matches()) {
          named.add(source.getFileName() + " " + found.group());
        }
      }
    }

    assertFalse(sources.isEmpty());
    assertEquals(List.of(), named);
  }
}
