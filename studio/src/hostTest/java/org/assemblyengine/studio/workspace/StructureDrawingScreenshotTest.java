package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.DrawnSite.BRIDGE_LAYERS;
import static org.assemblyengine.studio.workspace.DrawnSite.EARTHWORK_LAYERS;
import static org.assemblyengine.studio.workspace.DrawnSite.UI;
import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.assemblyengine.studio.api.Workspace.CameraPlace;
import org.assemblyengine.studio.api.Workspace.Point;
import org.assemblyengine.studio.theme.Theme;
import org.assemblyengine.studio.view3d.DrawnViews;
import org.assemblyengine.studio.view3d.ViewMode;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/// Paints the drawing of a solved bridge in each theme: its layers in the 3D, Top and Side views,
/// its profile, the same with too little clear height, and beside them the layers of the earthwork
/// on the same site. The pictures are for a person to open.
@Timeout(240)
class StructureDrawingScreenshotTest {
  private static final CameraPlace BRIDGE =
      new CameraPlace(new Point(32, -38, 30), new Point(15, -52, 5));

  /// Aims over the cut and fill. With the outlines off and no world drawn, Studio writes in the
  /// middle of the view, so they stand below it.
  private static final CameraPlace EARTHWORK =
      new CameraPlace(new Point(30, -24, 56), new Point(5, -44, 26));

  @TempDir Path temporary;

  @ParameterizedTest
  @EnumSource(Theme.class)
  void paintsTheDrawingOfABridge(Theme theme) throws Exception {
    try (var window = HostWindow.open(temporary, theme)) {
      DrawnSite.solve(window);
      DrawnSite.select(window, "arch");
      DrawnSite.awaitLayers(window, BRIDGE_LAYERS);
      DrawnSite.layOut(window);

      look(window, BRIDGE);
      shoot(window, "bridge-3d", theme);
      cut(window, true, -54);
      shoot(window, "bridge-top", theme);
      cut(window, true, -46);
      shoot(window, "bridge-top-deck", theme);
      cut(window, false, -52);
      shoot(window, "bridge-side", theme);
      show(window, ViewMode.PROFILE);
      shoot(window, "bridge-profile", theme);

      show(window, ViewMode.SCENE);
      DrawnSite.select(window, "grade");
      DrawnSite.awaitLayers(window, EARTHWORK_LAYERS);
      // Studio's outlines of the design lie on the boxes that Earthworks draws, so they are off for
      // this picture.
      onEdt(() -> window.view.view3dPane().toggleOutlines());
      look(window, EARTHWORK);
      shoot(window, "earthwork-3d", theme);
      onEdt(() -> window.view.view3dPane().toggleOutlines());

      show(window, ViewMode.SCENE);
      DrawnSite.select(window, "arch");
      DrawnSite.awaitLayers(window, BRIDGE_LAYERS);
      Files.writeString(
          window.assembly.resolve("settings.ae"),
          "settings urban_infrastructure {\n  clear_over_road = 10\n  clear_over_water = 6\n}\n");
      window.await(
          () -> {
            var drawn = DrawnViews.layer(window.view.view3dPane(), UI + "clearance");
            return drawn != null && !drawn.caption().isEmpty();
          },
          "the short clear height of a stale solve");
      look(window, BRIDGE);
      shoot(window, "bridge-short-3d", theme);
      cut(window, true, -54);
      shoot(window, "bridge-short-top", theme);
      cut(window, false, -52);
      shoot(window, "bridge-short-side", theme);
      show(window, ViewMode.PROFILE);
      shoot(window, "bridge-short-profile", theme);

      show(window, ViewMode.SCENE);
      DrawnSite.select(window, "grade");
      DrawnSite.awaitLayers(window, EARTHWORK_LAYERS);
      DrawnSite.damage(window, "arch");
      DrawnSite.select(window, "arch");
      DrawnSite.awaitLayers(window, List.of());
      DrawnSite.awaitSentence(window);
      // The window is too narrow for the Inspector to stand open beside the views.
      window.run("view.inspector");
      look(window, BRIDGE);
      shoot(window, "bridge-unread-3d", theme);
    }
  }

  private static void show(HostWindow window, ViewMode mode) throws Exception {
    onEdt(() -> window.view.view3dPane().setMode(mode));
    DrawnSite.layOut(window);
  }

  private static void look(HostWindow window, CameraPlace place) throws Exception {
    show(window, ViewMode.SCENE);
    onEdt(() ->
        window
            .view
            .extensionSession()
            .loadedModules()
            .getLast()
            .context()
            .camera()
            .requestMove(place));
  }

  /// The Top view on a layer, or the Side view on the section through the middle of the arch.
  private static void cut(HostWindow window, boolean top, int y) throws Exception {
    show(window, top ? ViewMode.PLAN : ViewMode.ELEVATION);
    onEdt(() -> DrawnViews.cut(window.view.view3dPane(), top, 15, y, 5, 17));
    DrawnSite.layOut(window);
  }

  private static void shoot(HostWindow window, String subject, Theme theme) throws Exception {
    Screenshots.write(edt(() -> Screenshots.workspace(window)), subject, theme);
  }
}
