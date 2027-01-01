package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.assemblyengine.studio.UrbanInfrastructureSite;
import org.assemblyengine.studio.extensions.ExtensionSession.LoadedModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/// Studio finds the module in the component jar just built and loads it after the Earthworks it
/// requires. Studio's own helper copies the fixture site, so this also holds the site that this
/// repository builds to what Studio's tests can open.
@Timeout(240)
class UrbanInfrastructureDiscoveryTest {
  @TempDir Path temporary;

  @Test
  void findsTheModuleOfTheBuiltComponentBesideEarthworks() throws Exception {
    var fixture = UrbanInfrastructureSite.copyTo(temporary.resolve("site"));
    HostWindow.convert(fixture.site());
    var preferences = fixture.preferences(temporary.resolve("state"));
    preferences.setEnginePath(Path.of(System.getProperty("urban_infrastructure.ae")));
    var built = fingerprint(Path.of(System.getProperty("urban_infrastructure.jar")));

    try (var window = HostWindow.openWithoutEngine(fixture.site(), preferences)) {
      var modules = edt(() -> window.view.extensionSession().loadedModules());
      var groups =
          edt(() ->
              window.view.workspaceToolbar().extensionGroups().stream()
                  .map(group -> group.title())
                  .toList());

      assertEquals(List.of("earthworks", "urban_infrastructure"), window.asked);
      assertEquals(
          List.of("earthworks", "urban_infrastructure"),
          modules.stream().map(LoadedModule::name).toList());
      assertEquals("sha256:" + fixture.earthworksDigest(), modules.getFirst().fingerprint());
      assertEquals(built, modules.getLast().fingerprint());
      assertEquals(List.of("Earthworks", "Urban Infrastructure"), groups);
    }
  }

  /// The name Studio gives the bytes of a component jar.
  private static String fingerprint(Path jar) throws IOException, NoSuchAlgorithmException {
    var digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar));
    return "sha256:" + HexFormat.of().formatHex(digest);
  }
}
