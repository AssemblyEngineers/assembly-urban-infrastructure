package org.assemblyengine.studio.workspace;

import java.awt.Container;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import javax.imageio.ImageIO;
import org.assemblyengine.studio.theme.Theme;

/// The pictures of the screenshot tests, which are for a person to open. A class whose name ends in
/// `ScreenshotTest` is run by `studioScreenshots`, and writes each of its pictures in every theme.
final class Screenshots {
  private static final int WIDTH = 1600;
  private static final int HEIGHT = 1000;

  private Screenshots() {}

  /// Studio's whole workspace, painted off screen. On the event thread.
  static BufferedImage workspace(HostWindow window) {
    return workspace(window, HEIGHT);
  }

  /// The workspace as tall as given, for a pane that scrolls in the usual height. On the event
  /// thread.
  static BufferedImage workspace(HostWindow window, int height) {
    var view = window.view;
    view.setSize(WIDTH, height);
    layOut(view);
    var image = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var graphics = image.createGraphics();
    try {
      view.paint(graphics);
    } finally {
      graphics.dispose();
    }
    return image;
  }

  /// Writes `<subject>-<theme>.png` to the folder that the run names.
  static void write(BufferedImage image, String subject, Theme theme) throws IOException {
    var folder = Path.of(System.getProperty("urban_infrastructure.screenshots"));
    var name = subject + "-" + theme.name().toLowerCase(Locale.ROOT).replace('_', '-');
    Files.createDirectories(folder);
    ImageIO.write(image, "png", folder.resolve(name + ".png").toFile());
  }

  /// Lays every component out again, which nothing does for a window that is not shown.
  static void layOut(Container view) {
    for (int pass = 0; pass < 2; pass++) {
      invalidate(view);
      layout(view);
    }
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
}
