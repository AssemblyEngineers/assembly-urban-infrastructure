package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.edt;

import java.awt.Rectangle;
import java.nio.file.Path;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.theme.Theme;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/// Paints Studio's workspace and its run widget in each theme as a structure of the module goes
/// from needing a solve to solved, and as a solve stops.
@Timeout(240)
class SolveWidgetScreenshotTest {
  @TempDir Path temporary;

  @ParameterizedTest
  @EnumSource(Theme.class)
  void paintsTheRunWidgetThroughASolve(Theme theme) throws Exception {
    SolveWidgetHostTest.write(temporary, SolveWidgetHostTest.BRIDGE);
    try (var window = HostWindow.open(temporary, theme)) {
      SolveWidgetHostTest.select(window, "bridge_1");
      SolveWidgetHostTest.awaitOffered(window, "bridge_1", "Needs solve");
      paint(window, "solve-needed", theme);

      SolveWidgetHostTest.press(window);
      UrbanInfrastructureHostTest.startOfPreview(window);
      SolveWidgetHostTest.awaitWidget(
          window, "Solve main.bridge_1. Solving. Wait for the current solve to finish.");
      paint(window, "solve-solving", theme);

      SolveWidgetHostTest.accept(window, "bridge_1");
      SolveWidgetHostTest.awaitOffered(window, "bridge_1", "Solved");
      paint(window, "solve-solved", theme);
    }
  }

  @ParameterizedTest
  @EnumSource(Theme.class)
  void paintsAStoppedSolve(Theme theme) throws Exception {
    SolveWidgetHostTest.write(temporary, SolveWidgetHostTest.BARE_TUNNEL);
    try (var window = HostWindow.open(temporary, theme)) {
      SolveWidgetHostTest.select(window, "tunnel_1");
      SolveWidgetHostTest.awaitOffered(window, "tunnel_1", "Needs solve");
      SolveWidgetHostTest.press(window);
      UrbanInfrastructureHostTest.startPreview(window);
      SolveWidgetHostTest.awaitOffered(window, "tunnel_1", "Solve stopped");
      window.await(() -> window.shows("blocks of ground over its lining"), "the reason");
      paint(window, "solve-stopped", theme);
    }
  }

  /// Writes the workspace and, from it, the run widget with a margin around it.
  private static void paint(HostWindow window, String subject, Theme theme) throws Exception {
    var whole = edt(() -> Screenshots.workspace(window));
    var area =
        edt(() -> {
          var widget = SolveWidgetHostTest.widget(window).getParent();
          var bounds =
              SwingUtilities.convertRectangle(widget.getParent(), widget.getBounds(), window.view);
          bounds.grow(16, 16);
          return bounds.intersection(new Rectangle(window.view.getSize()));
        });
    Screenshots.write(whole, subject, theme);
    Screenshots.write(
        whole.getSubimage(area.x, area.y, area.width, area.height), subject + "-widget", theme);
  }
}
