package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/// Holds the authoring member of `component.json` to the build's pin and the classes it names.
final class LibraryTest {
  @Test
  void descriptorNamesThisEntryAndExportsItsPackageAtThePinnedApi() throws IOException {
    String api = System.getProperty("urban_infrastructure.authoringApi");

    // No value holds a space, so the text can be compared without its layout.
    String descriptor = Files.readString(Path.of("component.json")).replaceAll("\\s", "");

    String expected =
        """
        "authoring":{"api":"%s","entry":"%s","exports":["%s"]}\
        """
            .formatted(api, Library.class.getName(), Library.class.getPackageName());
    assertTrue(descriptor.contains(expected), descriptor);
  }
}
