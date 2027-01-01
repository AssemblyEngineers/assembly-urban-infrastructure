package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.InspectorSections.FACTS;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.assemblyengine.studio.theme.Theme;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/// Paints the Inspector of a solved bridge, of fixtures beside a road and at a slot, and of a type
/// in each theme. The window is taller than usual so that the sections under the form show without
/// scrolling. The pictures are for a person to open.
@Timeout(240)
class InspectorScreenshotTest {
  private static final int TALL = 2000;

  @TempDir Path temporary;

  @ParameterizedTest
  @EnumSource(Theme.class)
  void paintsTheInspector(Theme theme) throws Exception {
    try (var window = HostWindow.open(temporary, theme)) {
      var lamps = new StringBuilder("fixtures posts {\n  carries = lane\n");
      lamps.append("  part = lamp_single\n  side = right\n  offset = 3\n  every = 2\n");
      lamps.append("  keep = [{ box = { min = [8, -64, 7] max = [24, -40, 13] } }]\n}\n");
      DrawnSite.solve(window, Map.of("lamps.ae", lamps));
      DrawnSite.select(window, "arch");
      // The window is too narrow for the Inspector to stand open beside the views.
      window.run("view.inspector");
      InspectorSections.await(window, FACTS, "Supports at stations");
      shoot(window, "inspector-solved", theme);

      var own = window.assembly.resolve("data/kits/own.aekit");
      Files.createDirectories(own.getParent());
      try (var files = Files.walk(window.root.resolve(".ae-world/libraries"))) {
        var shipped = files.filter(file -> file.endsWith("data/kits/plain_stone.aekit"));
        Files.copy(shipped.findFirst().orElseThrow(), own);
      }
      var design = window.assembly.resolve("crossing.ae");
      String asDrawn = Files.readString(design);
      Files.writeString(
          design,
          Files.readString(design)
              .replace("  span = 7\n", "  span = 7\n  kit = \"kits/own.aekit\"\n"));
      Files.writeString(own, Files.readString(own) + "# A darker stone.\n");
      InspectorSections.await(window, FACTS, "Needs solving. The kit changed");
      shoot(window, "inspector-kit-changed", theme);

      DrawnSite.select(window, "ford");
      InspectorSections.await(window, FACTS, "A support at station");
      InspectorSections.types(window);
      shoot(window, "inspector-types", theme);

      DrawnSite.select(window, "posts");
      InspectorSections.await(window, FACTS, "Carries lane");
      shoot(window, "inspector-fixtures", theme);

      Files.writeString(
          window.assembly.resolve("lamps.ae"),
          "fixtures posts {\n  carries = arch\n  slot = parapet\n  part = lamp_single\n}\n");
      InspectorSections.await(window, FACTS, "Slot on arch");
      shoot(window, "inspector-slot", theme);

      var settings = window.assembly.resolve("settings.ae");
      window.changeOutside(
          () -> {
            Files.writeString(
                settings, "settings urban_infrastructure {\n  clear_over_road = 10\n}\n");
            Files.writeString(design, asDrawn);
          },
          settings,
          design);
      DrawnSite.select(window, "arch");
      // With the shipped kit again, the sentence says that Studio has read the setting.
      InspectorSections.await(window, FACTS, "Needs solving. Something it was solved from");
      window.press("solve");
      UrbanInfrastructureHostTest.startPreview(window);
      window.await(() -> window.shows("which needs 10"), "why the solve stopped");
      shoot(window, "inspector-stopped", theme);
    }
  }

  private static void shoot(HostWindow window, String subject, Theme theme) throws Exception {
    Screenshots.write(edt(() -> Screenshots.workspace(window, TALL)), subject, theme);
  }
}
