package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/// Holds the pictures of the Studio module to the built-in types and the solves they are drawn
/// from.
final class TypePicturesTest {
  @Test
  void thePicturesAreWhatTheTypesSolveToday() throws IOException {
    String written = Files.readString(TypePictures.FILE);

    assertEquals(
        TypePictures.draw(),
        written,
        "the pictures are out of date, so run ./gradlew writeTypePictures and look at them");
  }

  @Test
  void everyBuiltInTypeHasAPictureAndNoOther() {
    Set<String> types = TypeText.read(TypeSources.library()).keySet();

    assertEquals(types, new HashSet<>(TypePictures.names()));
    assertEquals(types.size(), TypePictures.names().size());
  }

  @Test
  void noTwoTypesHaveOnePicture() {
    String[] parts = TypePictures.draw().split("(?m)^picture \\S+ ");
    var drawings = new HashSet<String>(List.of(parts).subList(1, parts.length));

    assertEquals(TypePictures.names().size(), drawings.size());
  }

  /// What Studio's `Contributions.Picture` takes, in the colors the two themes both have.
  @Test
  void everyStrokeIsOneThatStudioTakes() {
    double width = 0;
    double height = 0;
    for (String line : TypePictures.draw().lines().toList()) {
      String[] words = line.split(" ");
      if (words[0].equals("picture")) {
        width = Integer.parseInt(words[2]);
        height = Integer.parseInt(words[3]);
        assertTrue(width > 0 && height > 0, line);
      } else if (!words[0].equals("#")) {
        assertTrue(Set.of("line", "fill").contains(words[0]), line);
        assertTrue(Set.of("-", "text-muted").contains(words[1]), line);
        assertTrue(words.length >= 4, line);
        for (String point : List.of(words).subList(2, words.length)) {
          String[] at = point.split(",");
          int x = Integer.parseInt(at[0]);
          int y = Integer.parseInt(at[1]);
          assertTrue(x >= 0 && x <= width && y >= 0 && y <= height, line);
        }
      }
    }
  }
}
