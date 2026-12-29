package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.all;
import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JSplitPane;
import org.assemblyengine.studio.api.Workspace.CameraPlace;
import org.assemblyengine.studio.api.Workspace.Point;
import org.assemblyengine.studio.theme.Theme;
import org.assemblyengine.studio.view3d.DrawnViews;
import org.assemblyengine.studio.view3d.View3dPane;
import org.assemblyengine.studio.view3d.ViewMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/// Paints the five screens of the design on whole terrains with their blocks drawn, untextured,
/// since textures need Minecraft's assets: a picked line and its profile, the types of a bridge
/// over wide water, the kit editor, a tunnel through its hill, and a wall along a cut that Solve
/// stale solves again before the earthwork. The pictures are for a person to open.
@Timeout(400)
class FiveScreensScreenshotTest {
  /// How long the preview takes to draw a world after it was asked to paint one.
  private static final long DRAWING_MILLIS = 3_000;

  private static final CameraPlace VALLEY =
      new CameraPlace(new Point(60, 36, 84), new Point(90, -2, 30));
  private static final CameraPlace RIDGE =
      new CameraPlace(new Point(96, 34, 80), new Point(150, 0, 30));
  private static final CameraPlace CUT =
      new CameraPlace(new Point(24, 34, 66), new Point(52, 6, 26));
  private static final CameraPlace STRAIT =
      new CameraPlace(new Point(20, 52, 130), new Point(80, -4, 24));

  private static final String BAY =
      """
      bridge bay {
        path = [[14, 8, 24], [145, 8, 24]]
        width = 7
        type = std_suspension
        in_water = yes
      }
      """;

  private static final String CUT_AND_WALL =
      """
      wall cut_face {
        path = [[36, 14, 26], [64, 14, 26]]
        top = line
        top_height = 2
      }

      earthwork grade {
        areas = [{ box = { min = [30, -16, 8] max = [70, 36, 56] } }]
        pads = [{ box = { min = [38, -16, 21] max = [62, 36, 23] } level = 16 }]
        cut_slope = 12
        fill_slope = 12
        fits = [cut_face]
      }
      """;

  @TempDir Path temporary;

  /// Screens 1 and 4 share the site with every structure of the proof case.
  @Test
  void paintsTheProfileOfABridgeAndATunnelThroughItsHill() throws Exception {
    try (var window = opened(Theme.LIGHT, "built")) {
      solveAndAccept(window);

      // The module draws no profile for a road, so the picked line has its profile once a
      // structure that carries it is solved.
      DrawnSite.select(window, "street");
      mode(window, ViewMode.PROFILE);
      shoot(window, "screen-1-road-picked", Theme.LIGHT);
      DrawnSite.select(window, "crossing");
      awaitMarker(window, "Support");
      shoot(window, "screen-1-profile", Theme.LIGHT);

      mode(window, ViewMode.SCENE);
      DrawnSite.select(window, "passage");
      window.press("see-into");
      awaitMarker(window, "Portal");
      awaitMarker(window, "Rib");
      shoot(window, "screen-4-profile", Theme.LIGHT);
      look(window, RIDGE);
      // The preview works out what to see through as it paints.
      window.await(
          () -> {
            Screenshots.workspace(window);
            return window.shows("in front of passage partly transparent");
          },
          "the dimmed hill");
      shoot(window, "screen-4-tunnel", Theme.LIGHT);

      DrawnSite.select(window, "crossing");
      look(window, VALLEY);
      shoot(window, "screen-1-bridge", Theme.LIGHT);
    }
  }

  /// Screen 2.
  @Test
  void paintsTheTypesOfABridgeOverWideWater() throws Exception {
    try (var window = opened(Theme.LIGHT, "strait")) {
      Files.writeString(window.site.resolve("bay.ae"), BAY);
      // Selecting opens the design file, and Accept waits for open design files to close.
      solveAndAccept(window);
      DrawnSite.select(window, "bay");
      window.run("view.inspector");
      InspectorSections.types(window);
      look(window, STRAIT);
      shoot(window, "screen-2-bridge-types", Theme.LIGHT);
    }
  }

  /// Screen 3.
  @Test
  void paintsTheEditorOfAKit() throws Exception {
    try (var window = opened(Theme.LIGHT, "city")) {
      var own = window.site.resolve("data/kits/own.aekit");
      try (var files = Files.walk(window.site.resolve(".ae/libraries"))) {
        var shipped = files.filter(file -> file.endsWith("data/kits/plain_stone.aekit"));
        Files.copy(shipped.findFirst().orElseThrow(), own);
      }
      onEdt(() -> window.view.kitPanes().openKit(Path.of("data/kits/own.aekit"), true));
      window.await(() -> window.shows("Space paints"), "the kit's sections");
      onEdt(() -> {
        Screenshots.workspace(window);
        // The editor stands in the bottom dock, which is too low for its palette and preview.
        all(window.view, JSplitPane.class, split -> split.getOrientation() == 0)
            .getFirst()
            .setDividerLocation(330);
        Screenshots.layOut(window.view);
        var sections =
            all(window.view, JList.class, list -> "kitSections".equals(list.getName())).getFirst();
        for (int row = 0; row < sections.getModel().getSize(); row++)
          if (String.valueOf(sections.getModel().getElementAt(row)).contains("bore"))
            sections.setSelectedIndex(row);
        layOutRows(
            all(window.view, JList.class, list -> "kitPalette".equals(list.getName())).getFirst());
      });
      // The preview builds away from the event thread, and keeps the last section until it has.
      window.await(() -> previewSettled(window), "the preview of the bore");
      shoot(window, "screen-3-kit", Theme.LIGHT);
    }
  }

  /// Screen 5, in every theme since no other case paints it.
  @ParameterizedTest
  @EnumSource(Theme.class)
  void paintsAWallThatHoldsBackACutAndSolvesItBeforeTheEarthwork(Theme theme) throws Exception {
    try (var window = opened(theme, "city")) {
      // The road stops short of the valley. Nothing here carries it over, and the pictures would
      // show that as errors.
      var road = window.site.resolve("road.ae");
      Files.writeString(road, Files.readString(road).replace("[200, 4, 32]", "[72, 4, 32]"));
      var design = window.site.resolve("cut.ae");
      Files.writeString(design, CUT_AND_WALL);
      solveAndAccept(window);
      DrawnSite.select(window, "cut_face");
      look(window, CUT);
      shoot(window, "screen-5-wall", theme);

      // A longer wall. A higher one would leave the earthwork's pad no ground it can fit.
      Files.writeString(design, Files.readString(design).replace("[64, 14, 26]", "[68, 14, 26]"));
      window.run("view.inspector");
      InspectorSections.await(window, InspectorSections.FACTS, "Needs solving.");
      look(window, CUT);
      shoot(window, "screen-5-wall-changed", theme);
      DrawnSite.select(window, "grade");
      shoot(window, "screen-5-earthwork", theme);

      window.press("solve-stale");
      var start = UrbanInfrastructureHostTest.startOfPreview(window);
      // The card stands before the engine has named what it will solve.
      window.await(() -> !named(start).isEmpty(), "the elements of the preview");
      assertEquals(List.of("cut_face", "grade"), edt(() -> named(start)));
      shoot(window, "screen-5-solve-stale", theme);
      UrbanInfrastructureHostTest.startPreview(window);
      awaitReview(window, 2);
      assertEquals(List.of("1. cut_face", "2. grade"), reviewed(window));
      shoot(window, "screen-5-solved-in-order", theme);
    }
  }

  /// The elements the preview that `start` begins names, from the top.
  private static List<String> named(AbstractButton start) {
    var card = start.getParent();
    while (!card.getClass().getSimpleName().equals("SolvePreviewCard")) card = card.getParent();
    return all(card, JComponent.class, line -> "solvePreviewElement".equals(line.getName()))
        .stream()
        .map(line -> line.getAccessibleContext().getAccessibleName())
        .filter(name -> name.matches("cut_face|grade"))
        .toList();
  }

  private HostWindow opened(Theme theme, String name) throws Exception {
    var window = HostWindow.openBeside(temporary, theme, name);
    // The preview starts its renderer only in a window that is shown.
    var start = View3dPane.class.getDeclaredMethod("start");
    start.setAccessible(true);
    var pane = window.view.view3dPane();
    edt(() -> start.invoke(pane));
    return window;
  }

  private static boolean previewSettled(HostWindow window) {
    try {
      var preview =
          all(
                  window.view,
                  JComponent.class,
                  part -> part.getClass().getSimpleName().equals("KitPreviewCanvas"))
              .getFirst();
      var settled = preview.getClass().getDeclaredMethod("settled");
      settled.setAccessible(true);
      return (Boolean) settled.invoke(preview);
    } catch (ReflectiveOperationException failure) {
      throw new AssertionError(failure);
    }
  }

  /// Lays out each row of a list as it is painted. A row made of several components is laid out by
  /// its window, and with none it paints blank.
  @SuppressWarnings("unchecked")
  private static void layOutRows(JList<?> listed) {
    var list = (JList<Object>) listed;
    var renderer = list.getCellRenderer();
    list.setCellRenderer((in, value, index, selected, focused) -> {
      var row = renderer.getListCellRendererComponent(in, value, index, selected, focused);
      // Asking the list for the cell's bounds would come back here while it measures.
      if (row instanceof Container parts) {
        parts.setSize(in.getWidth(), parts.getPreferredSize().height);
        Screenshots.layOut(parts);
      }
      return row;
    });
  }

  private static void solveAndAccept(HostWindow window) throws Exception {
    window.press("solve-stale");
    UrbanInfrastructureHostTest.startPreview(window);
    window.await(() -> window.reason("proposal.accept") == null, "the review");
    window.run("proposal.accept");
    window.await(
        () ->
            all(window.view, JLabel.class, label -> "Solve accepted.".equals(label.getText()))
                    .size()
                > 0,
        "the accepted solves");
  }

  private static void awaitReview(HostWindow window, int elements) throws Exception {
    var heading = "Solves of " + elements + " elements";
    window.await(
        () -> !all(window.view, JLabel.class, f -> heading.equals(f.getText())).isEmpty(),
        "the review");
  }

  private static List<String> reviewed(HostWindow window) throws Exception {
    return edt(() ->
        all(window.view, JLabel.class, label -> label.getText().matches("\\d+\\. \\w+")).stream()
            .map(JLabel::getText)
            .toList());
  }

  private static void awaitMarker(HostWindow window, String start) throws Exception {
    window.await(
        () ->
            DrawnViews.markers(window.view.view3dPane()).stream()
                .anyMatch(marker -> marker.label().startsWith(start)),
        "a " + start + " in the profile");
  }

  private static void mode(HostWindow window, ViewMode mode) throws Exception {
    onEdt(() -> window.view.view3dPane().setMode(mode));
    DrawnSite.layOut(window);
  }

  private static void look(HostWindow window, CameraPlace place) throws Exception {
    mode(window, ViewMode.SCENE);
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

  private static void shoot(HostWindow window, String subject, Theme theme) throws Exception {
    edt(() -> Screenshots.workspace(window));
    Thread.sleep(DRAWING_MILLIS);
    Screenshots.write(edt(() -> Screenshots.workspace(window)), subject, theme);
  }
}
