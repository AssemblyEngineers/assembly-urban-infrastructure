package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.DrawnSite.UI;
import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.assemblyengine.studio.api.Workspace.CameraPlace;
import org.assemblyengine.studio.api.Workspace.Point;
import org.assemblyengine.studio.theme.Theme;
import org.assemblyengine.studio.view3d.DrawnViews;
import org.assemblyengine.studio.view3d.ViewMode;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/// Paints the drawing of each solved structure that is not a bridge, in each theme: its layers in
/// the 3D, Top and Side views, and its profile. The pictures are for a person to open.
@Timeout(240)
class KindDrawingScreenshotTest {
  @TempDir Path temporary;

  /// A structure to paint.
  ///
  /// @param at a block of the middle of it, which the views are aimed at
  /// @param layers the layers that it has to have before it is painted
  record Painted(SolveWidgetHostTest.Structure structure, Point at, List<String> layers) {
    @Override
    public String toString() {
      return structure.kind();
    }
  }

  /// A tunnel with the box of its bore, which comes out in the wall of the gorge.
  private static final Painted TUNNEL =
      new Painted(
          new SolveWidgetHostTest.Structure(
              "tunnel",
              "tunnel_1",
              """
              tunnel tunnel_1 {
                path = [[31, -58, 25], [21, -58, 25]]
                clear_width = 5
                guard = bore
              }
              """),
          new Point(26, -56, 25),
          List.of("openings", "cover", "protection"));

  private static final Painted CONDUIT =
      new Painted(SolveWidgetHostTest.CONDUIT, new Point(24, -57, 26), List.of("cover"));

  private static final Painted WALL =
      new Painted(SolveWidgetHostTest.WALL, new Point(4, -46, 26), List.of("faces"));

  private static final Painted CULVERT =
      new Painted(SolveWidgetHostTest.CULVERT, new Point(15, -58, 16), List.of("faces"));

  private static final Painted LOCK =
      new Painted(SolveWidgetHostTest.LOCK, new Point(14, -58, 16), List.of("faces"));

  private static final Painted WEIR =
      new Painted(SolveWidgetHostTest.WEIR, new Point(12, -58, 16), List.of("faces"));

  private static final Painted FIXTURES =
      new Painted(SolveWidgetHostTest.FIXTURES, new Point(15, -46, 27), List.of("fixture-places"));

  static Stream<Arguments> pictures() {
    return Stream.of(TUNNEL, CONDUIT, WALL, CULVERT, LOCK, WEIR, FIXTURES)
        .flatMap(
            painted -> Arrays.stream(Theme.values()).map(theme -> Arguments.of(painted, theme)));
  }

  @ParameterizedTest
  @MethodSource("pictures")
  void paintsTheDrawingOfAStructure(Painted painted, Theme theme) throws Exception {
    SolveWidgetHostTest.write(temporary, painted.structure());
    var name = painted.structure().name();
    var kind = painted.structure().kind();
    try (var window = HostWindow.open(temporary, theme)) {
      SolveWidgetHostTest.select(window, name);
      SolveWidgetHostTest.awaitOffered(window, name, "Needs solve");
      SolveWidgetHostTest.press(window);
      SolveWidgetHostTest.accept(window, name);
      SolveWidgetHostTest.awaitOffered(window, name, "Solved");
      for (var layer : painted.layers()) DrawnSite.layer(window, UI + layer);
      DrawnSite.layOut(window);

      Point at = painted.at();
      show(window, ViewMode.SCENE);
      onEdt(() ->
          window
              .view
              .extensionSession()
              .loadedModules()
              .getLast()
              .context()
              .camera()
              .requestMove(new CameraPlace(new Point(at.x() + 14, at.y() + 18, at.z() + 22), at)));
      shoot(window, kind + "-3d", theme);
      cut(window, true, at);
      shoot(window, kind + "-top", theme);
      cut(window, false, at);
      shoot(window, kind + "-side", theme);
      show(window, ViewMode.PROFILE);
      shoot(window, kind + "-profile", theme);
    }
  }

  private static void show(HostWindow window, ViewMode mode) throws Exception {
    onEdt(() -> window.view.view3dPane().setMode(mode));
    DrawnSite.layOut(window);
  }

  /// The Top or Side view on the section through a block.
  private static void cut(HostWindow window, boolean top, Point at) throws Exception {
    show(window, top ? ViewMode.PLAN : ViewMode.ELEVATION);
    onEdt(() ->
        DrawnViews.cut(
            window.view.view3dPane(), top, (int) at.x(), (int) at.y(), (int) at.z(), 17));
    DrawnSite.layOut(window);
  }

  private static void shoot(HostWindow window, String subject, Theme theme) throws Exception {
    Screenshots.write(edt(() -> Screenshots.workspace(window)), subject, theme);
  }
}
