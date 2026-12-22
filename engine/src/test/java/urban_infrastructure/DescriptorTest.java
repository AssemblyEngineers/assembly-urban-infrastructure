package urban_infrastructure;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/// Holds the engine members of `component.json` to the build's pin and the classes they name.
final class DescriptorTest {
  @Test
  void namesTheEngineEntryAtThePinnedApiAndRequiresEarthworks() throws IOException {
    String api = System.getProperty("urban_infrastructure.extensionApi");

    // No value holds a space, so the text can be compared without its layout.
    String descriptor = Files.readString(Path.of("component.json")).replaceAll("\\s", "");

    String expected =
        """
        {"id":"urban_infrastructure","api":"%s","entry":"%s",\
        "exports":["urban_infrastructure"],"requires":["earthworks"],\
        """
            .formatted(api, Engine.class.getName());
    assertTrue(descriptor.startsWith(expected), descriptor);
  }
}
