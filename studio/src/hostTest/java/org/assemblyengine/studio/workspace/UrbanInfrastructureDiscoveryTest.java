package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import org.assemblyengine.studio.extensions.ExtensionSession.LoadedModule;
import org.assemblyengine.studio.settings.StudioPreferences;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/// Studio finds the module in the component jar just built and loads it after the Earthworks it
/// requires. Each module has to come from the jar that the fixture world locks.
@Timeout(240)
class UrbanInfrastructureDiscoveryTest {
  @TempDir Path temporary;

  @Test
  void findsTheModuleOfTheBuiltComponentBesideEarthworks() throws Exception {
    var site = temporary.resolve("site");
    HostWindow.copy(Path.of(System.getenv("AE_URBAN_INFRASTRUCTURE_FIXTURE")), site);
    var preferences =
        new StudioPreferences(temporary.resolve("state").resolve("preferences.properties"));
    preferences.setEnginePath(Path.of(System.getProperty("urban_infrastructure.ae")));
    var built = fingerprint(Path.of(System.getProperty("urban_infrastructure.jar")));

    try (var window = HostWindow.openWithoutEngine(site, preferences)) {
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
      assertEquals(locked(site, "earthworks"), modules.getFirst().fingerprint());
      assertEquals(built, modules.getLast().fingerprint());
      assertEquals(List.of("Earthworks", "Urban Infrastructure"), groups);
    }
  }

  /// The digest of a component's jar that the world at `root` locks.
  private static String locked(Path root, String component) throws IOException {
    var line = Pattern.compile("\"" + component + "\": \"(sha256:[0-9a-f]{64})\"");
    var found = line.matcher(Files.readString(root.resolve("world.lock")));
    assertTrue(found.find(), component);
    return found.group(1);
  }

  /// The name Studio gives the bytes of a component jar.
  private static String fingerprint(Path jar) throws IOException, NoSuchAlgorithmException {
    var digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar));
    return "sha256:" + HexFormat.of().formatHex(digest);
  }
}
