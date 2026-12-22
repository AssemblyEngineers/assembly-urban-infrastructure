package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.assemblyengine.studio.api.StudioModule;
import org.assemblyengine.studio.testkit.StudioModuleChecks;
import org.assemblyengine.studio.testkit.TokenLint;
import org.junit.jupiter.api.Test;

/// Exercises Urban Infrastructure as a consumer of the published Studio libraries.
class StudioModuleTest {
  @Test
  void usesStudioDesignTokens() throws IOException {
    TokenLint.assertUsesTokens(Path.of("studio/src/main/java"));
  }

  @Test
  void releasesRegistrationsBeforeTheHostCloses() {
    StudioModuleChecks.assertClosesCleanly(new UrbanInfrastructureStudio());
  }

  @Test
  void descriptorNamesThisEntryAtThePinnedApi() throws IOException {
    // No value holds a space, so the text can be compared without its layout.
    String descriptor = Files.readString(Path.of("component.json")).replaceAll("\\s", "");

    String expected =
        """
        "studio":{"api":"%s","entry":"%s"}\
        """
            .formatted(StudioModule.API_VERSION, UrbanInfrastructureStudio.class.getName());
    assertTrue(descriptor.contains(expected), descriptor);
  }
}
