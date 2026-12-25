package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Container;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import javax.imageio.ImageIO;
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
      String name = theme.name().toLowerCase(Locale.ROOT).replace('_', '-');
      var whole = edt(() -> paint(window));
      var rail = edt(() -> moduleItems(window));
      write(whole, "workspace-" + name);
      write(whole.getSubimage(rail.x, rail.y, rail.width, rail.height), "toolbar-" + name);
    }
  }

  private static BufferedImage paint(HostWindow window) {
    var view = window.view;
    view.setSize(1600, 1000);
    for (int pass = 0; pass < 2; pass++) {
      invalidate(view);
      layout(view);
    }
    var image = new BufferedImage(1600, 1000, BufferedImage.TYPE_INT_RGB);
    var graphics = image.createGraphics();
    try {
      view.paint(graphics);
    } finally {
      graphics.dispose();
    }
    return image;
  }

  /// The strip of the toolbar from its first item to its last, with room around it.
  private static Rectangle moduleItems(HostWindow window) {
    var first = window.button("bridge");
    var area = SwingUtilities.convertRectangle(first.getParent(), first.getBounds(), window.view);
    for (var id :
        new String[] {"bridge-on-road", "new-kit", "new-section", "solve", "solve-stale"}) {
      var button = window.button(id);
      area.add(
          SwingUtilities.convertRectangle(button.getParent(), button.getBounds(), window.view));
    }
    assertTrue(area.width > 0 && area.height > 0, area.toString());
    area.grow(24, 24);
    return area.intersection(new Rectangle(window.view.getSize()));
  }

  private static void invalidate(Container container) {
    for (var child : container.getComponents())
      if (child instanceof Container nested) invalidate(nested);
    container.invalidate();
  }

  private static void layout(Container container) {
    container.doLayout();
    for (var child : container.getComponents())
      if (child instanceof Container nested) layout(nested);
  }

  private static void write(BufferedImage image, String name) throws IOException {
    var folder = Path.of("build/screenshots");
    Files.createDirectories(folder);
    ImageIO.write(image, "png", folder.resolve(name + ".png").toFile());
  }
}
