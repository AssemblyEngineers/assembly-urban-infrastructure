package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/// Holds the page and the pictures of the shipped kits to the kits they are drawn from.
final class KitPicturesTest {
  private static final String REMEDY = ", so run ./gradlew writeKitPictures and look at them";

  @Test
  void everyPictureIsWrittenAsTheKitsDrawItToday() throws IOException {
    var missing = new ArrayList<String>();
    var outOfDate = new ArrayList<String>();
    for (var file : KitPictures.draw().entrySet()) {
      if (!Files.exists(file.getKey())) {
        missing.add(file.getKey().toString());
      } else if (!Files.readString(file.getKey()).equals(file.getValue())) {
        outOfDate.add(file.getKey().toString());
      }
    }

    assertEquals(List.of(), missing, "pictures are missing" + REMEDY);
    assertEquals(List.of(), outOfDate, "pictures are out of date" + REMEDY);
  }

  @Test
  void noPictureIsLeftOver() throws IOException {
    var drawn = KitPictures.draw().keySet();
    var leftOver = KitPictures.written().stream().filter(file -> !drawn.contains(file)).toList();

    assertEquals(List.of(), leftOver, "pictures that no kit draws are left" + REMEDY);
  }

  @Test
  void noTwoMaterialsShareAColor() {
    var materials = BlockLooks.Material.values();
    long colors = Arrays.stream(materials).mapToInt(BlockLooks.Material::color).distinct().count();

    assertEquals(materials.length, colors, "two materials of the pictures have one color");
  }
}
