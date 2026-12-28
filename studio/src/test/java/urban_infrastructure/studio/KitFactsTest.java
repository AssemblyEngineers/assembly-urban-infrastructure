package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/// What the Inspector says of a kit, which is design text too.
final class KitFactsTest {
  @Test
  void listsTheSectionsOfTheShippedKits() throws IOException {
    for (String kit : List.of("plain_stone", "modern_concrete")) {
      byte[] file = Files.readAllBytes(Path.of("library/data/kits/" + kit + ".aekit"));

      assertEquals(
          List.of(
              "deck_5",
              "deck_7",
              "deck_9",
              "wall_face",
              "bore",
              "culvert",
              "conduit",
              "lock",
              "weir"),
          KitFacts.of(file).sections(),
          kit);
    }
  }
}
