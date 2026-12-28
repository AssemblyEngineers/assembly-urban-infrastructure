package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Rectangle;
import java.nio.file.Path;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.theme.Theme;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/// Paints Studio's workspace off screen in each theme, and the part of it that holds the module's
/// toolbar items. The pictures are for a person to open.
@Timeout(240)
class ToolbarScreenshotTest {
  @TempDir Path temporary;

  @ParameterizedTest
  @EnumSource(Theme.class)
  void paintsTheToolbar(Theme theme) throws Exception {
    try (var window = HostWindow.open(temporary, theme)) {
      var whole = edt(() -> Screenshots.workspace(window));
      var rail = edt(() -> moduleItems(window));
      Screenshots.write(whole, "workspace", theme);
      Screenshots.write(
          whole.getSubimage(rail.x, rail.y, rail.width, rail.height), "toolbar", theme);
    }
  }

  /// The strip of the toolbar from its first item to its last, with room around it.
  private static Rectangle moduleItems(HostWindow window) {
    var first = window.button("bridge");
    var area = SwingUtilities.convertRectangle(first.getParent(), first.getBounds(), window.view);
    for (var id :
        new String[] {
          "wall",
          "tunnel",
          "conduit",
          "fixtures",
          "lock",
          "culvert",
          "weir",
          "new-kit",
          "copy-style",
          "new-section",
          "solve",
          "solve-stale",
          "see-into"
        }) {
      var button = window.button(id);
      area.add(
          SwingUtilities.convertRectangle(button.getParent(), button.getBounds(), window.view));
    }
    assertTrue(area.width > 0 && area.height > 0, area.toString());
    area.grow(24, 24);
    return area.intersection(new Rectangle(window.view.getSize()));
  }
}
