package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.all;
import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Container;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JSplitPane;
import org.assemblyengine.studio.api.ProfileSource;
import org.assemblyengine.studio.api.Viewport;
import org.assemblyengine.studio.api.Workspace.CameraPlace;
import org.assemblyengine.studio.api.Workspace.Point;
import org.assemblyengine.studio.lsp.LanguageServer;
import org.assemblyengine.studio.theme.Theme;
import org.assemblyengine.studio.view3d.DrawnViews;
import org.assemblyengine.studio.view3d.TileStreamer;
import org.assemblyengine.studio.view3d.View3dPane;
import org.assemblyengine.studio.view3d.ViewMode;
import org.assemblyengine.studio.workspace.preview.PreviewData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/// Paints the five screens of the design on whole terrains with their blocks drawn, untextured,
/// since textures need Minecraft's assets: a bridge and its profile, the types of a bridge over
/// wide water, the kit editor, a tunnel through its hill, and a wall along a cut that Solve stale
/// solves again before the earthwork. The pictures are for a person to open.
@Timeout(400)
class FiveScreensScreenshotTest {
  /// How long a picture waits for what it is of.
  private static final long SHOWN_WITHIN = TimeUnit.SECONDS.toNanos(90);

  /// How long one wait for the renderer lasts before the whole of what a picture needs is read
  /// again.
  private static final long REST_MILLIS = 5_000;

  private static final CameraPlace VALLEY =
      new CameraPlace(new Point(60, 36, 84), new Point(90, -2, 30));
  private static final CameraPlace RIDGE =
      new CameraPlace(new Point(96, 34, 80), new Point(150, 0, 30));
  private static final CameraPlace CUT =
      new CameraPlace(new Point(24, 34, 66), new Point(52, 6, 26));
  // Far enough that the earthwork's area leaves a corner of the view for the key.
  private static final CameraPlace EARTHWORK =
      new CameraPlace(new Point(-6, 64, 110), new Point(52, 6, 26));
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

  /// The road below stands where a pier is wanted, so that the Inspector has a support that moved.
  private static final String CROSSING =
      """
      road lane {
        line = [[87, -8, 10], [87, -8, 54]]
        width = 5
        kit = "kits/road.aekit"
      }

      bridge crossing {
        carries = street
        from_at = [73, 4, 32]
        to_at = [102, 4, 32]
        type = std_piers
        crosses = [lane]
      }
      """;

  /// What the Inspector says of the pier that the road below has moved.
  private static final String MOVED =
      "The support wanted at station 59 stands at station 62: a road is in the way";

  private static final String FACES = "urban_infrastructure/faces";

  private static final String STALE = "Last solve, before your changes";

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

  /// Screen 1.
  @Test
  void paintsTheProfileOfABridgeWithASupportThatARoadMoved() throws Exception {
    try (var window = opened(Theme.LIGHT, "city")) {
      // The road stops at the far side of the valley. Nothing here takes it through the ridge.
      var road = window.assembly.resolve("road.ae");
      var crossing = window.assembly.resolve("crossing.ae");
      window.changeOutside(
          () -> {
            Files.writeString(road, Files.readString(road).replace("[200, 4, 32]", "[102, 4, 32]"));
            Files.writeString(crossing, CROSSING);
          },
          road,
          crossing);
      solveAndAccept(window);
      DrawnSite.select(window, "crossing");
      window.run("view.inspector");
      look(window, VALLEY);
      shoot(
          window,
          "screen-1-bridge",
          Theme.LIGHT,
          () ->
              tells(window, MOVED)
                  && keyed(window, "urban_infrastructure/supports", "Support", "Moved support"));
      assertKeyDrawn(window);
      window.run("view.profile-panel");
      DrawnSite.layOut(window);
      shoot(
          window,
          "screen-1-profile",
          Theme.LIGHT,
          () ->
              tells(window, MOVED)
                  && lines(window).containsAll(List.of("Deck", "Ground"))
                  && marks(window, "support:")
                      .equals(List.of("Support 53", "Moved 62", "Support 66")));
    }
  }

  /// Screen 4.
  @Test
  void paintsATunnelThroughItsHill() throws Exception {
    try (var window = opened(Theme.LIGHT, "built")) {
      solveAndAccept(window);
      mode(window, ViewMode.SCENE);
      DrawnSite.select(window, "passage");
      window.press("see-into");
      mode(window, ViewMode.PROFILE);
      var cover = List.of("Lining", "Floor", "Cover", "Least cover");
      shoot(
          window,
          "screen-4-profile",
          Theme.LIGHT,
          () ->
              lines(window).containsAll(cover)
                  && marks(window, "portal:").equals(List.of("Portal 92", "Portal 156"))
                  && marks(window, "rib:").size() == 11);
      look(window, RIDGE);
      shoot(
          window,
          "screen-4-tunnel",
          Theme.LIGHT,
          () ->
              window.view.view3dPane().isSeeThrough()
                  && window.shows("in front of main.passage partly transparent")
                  && keyed(window, "urban_infrastructure/openings", "Earthwork opening")
                  && keyed(window, "urban_infrastructure/cover", "Cover")
                  // The bore, the ribs and the lamps are among the cells that are seen through to.
                  // Untextured, the picture does not tell their blocks apart.
                  && blocks(window, window.element("passage"))
                      .containsAll(
                          List.of(
                              "minecraft:air",
                              "minecraft:polished_andesite",
                              "minecraft:glowstone")));
      assertKeyDrawn(window);
    }
  }

  /// Screen 2.
  @Test
  void paintsTheTypesOfABridgeOverWideWater() throws Exception {
    try (var window = opened(Theme.LIGHT, "strait")) {
      var bay = window.assembly.resolve("bay.ae");
      window.changeOutside(() -> Files.writeString(bay, BAY), bay);
      // Selecting opens the design file, and Accept waits for open design files to close.
      solveAndAccept(window);
      DrawnSite.select(window, "bay");
      window.run("view.inspector");
      var types = InspectorSections.types(window);
      look(window, STRAIT);
      var drawn =
          Stream.of("std_piers", "std_beam", "std_arch", "std_truss", "std_suspension")
              .map(window::element)
              .toList();
      shoot(
          window,
          "screen-2-bridge-types",
          Theme.LIGHT,
          () ->
              types.choices().stream()
                          .filter(choice -> drawn.contains(choice.name()))
                          .filter(choice -> choice.picture().isPresent())
                          .count()
                      == drawn.size()
                  && keyed(window, "urban_infrastructure/supports", "Support"));
      assertKeyDrawn(window);
    }
  }

  /// Screen 3.
  @Test
  void paintsTheEditorOfAKit() throws Exception {
    try (var window = opened(Theme.LIGHT, "city")) {
      var own = window.assembly.resolve("data/kits/own.aekit");
      try (var files = Files.walk(window.root.resolve(".ae-world/libraries"))) {
        var shipped = files.filter(file -> file.endsWith("data/kits/plain_stone.aekit"));
        Files.copy(shipped.findFirst().orElseThrow(), own);
      }
      onEdt(() -> window.view.kitPanes().openKit(window.inWorld("data/kits/own.aekit"), true));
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
      shoot(
          window,
          "screen-3-kit",
          Theme.LIGHT,
          () -> previewSettled(window) && kitSection(window).contains("bore"));
    }
  }

  /// The section that the kit editor shows, or nothing when none is chosen.
  private static String kitSection(HostWindow window) {
    var sections =
        all(window.view, JList.class, list -> "kitSections".equals(list.getName())).getFirst();
    return String.valueOf(sections.getSelectedValue());
  }

  /// Screen 5, in every theme since no other case paints it.
  @ParameterizedTest
  @EnumSource(Theme.class)
  void paintsAWallThatHoldsBackACutAndSolvesItBeforeTheEarthwork(Theme theme) throws Exception {
    try (var window = opened(theme, "city")) {
      // The road stops short of the valley. Nothing here carries it over, and the pictures would
      // show that as errors.
      var road = window.assembly.resolve("road.ae");
      var design = window.assembly.resolve("cut.ae");
      window.changeOutside(
          () -> {
            Files.writeString(road, Files.readString(road).replace("[200, 4, 32]", "[72, 4, 32]"));
            Files.writeString(design, CUT_AND_WALL);
          },
          road,
          design);
      solveAndAccept(window);
      DrawnSite.select(window, "cut_face");
      look(window, CUT);
      shoot(
          window,
          "screen-5-wall",
          theme,
          () -> keyed(window, FACES, "Earthwork face") && !STALE.equals(caption(window, FACES)));
      assertKeyDrawn(window);

      // A longer wall. A higher one would leave the earthwork's pad no ground it can fit.
      Files.writeString(design, Files.readString(design).replace("[64, 14, 26]", "[68, 14, 26]"));
      window.run("view.inspector");
      InspectorSections.await(window, InspectorSections.FACTS, "Needs solving.");
      look(window, CUT);
      shoot(
          window,
          "screen-5-wall-changed",
          theme,
          () ->
              tells(window, "Needs solving.")
                  && keyed(window, FACES, "Earthwork face")
                  && STALE.equals(caption(window, FACES)));
      assertKeyDrawn(window);
      DrawnSite.select(window, "grade");
      look(window, EARTHWORK);
      shoot(
          window,
          "screen-5-earthwork",
          theme,
          () ->
              keyed(window, "earthworks/work-limit")
                  && keyed(window, "earthworks/cut-fill", "Cut", "Fill"));
      assertKeyDrawn(window);

      window.press("solve-stale");
      var start = UrbanInfrastructureHostTest.startOfPreview(window);
      // The card stands before the engine has named what it will solve.
      window.await(() -> !named(start).isEmpty(), "the elements of the preview");
      assertEquals(List.of("main.cut_face", "main.grade"), edt(() -> named(start)));
      // The earthwork is stale because the wall it is fitted to changed.
      Callable<Boolean> waits =
          () ->
              !all(
                      card(start),
                      JLabel.class,
                      label -> "Waiting for another solve".equals(label.getText()))
                  .isEmpty();
      shoot(window, "screen-5-solve-stale", theme, waits);
      UrbanInfrastructureHostTest.startPreview(window);
      awaitReview(window, 2);
      assertEquals(List.of("1. main.cut_face", "2. main.grade"), reviewed(window));
      shoot(
          window,
          "screen-5-solved-in-order",
          theme,
          () -> keyed(window, "earthworks/cut-fill", "Cut", "Fill"));
      assertKeyDrawn(window);
    }
  }

  /// The card of the preview that `start` begins.
  private static Container card(AbstractButton start) {
    var card = start.getParent();
    while (!card.getClass().getSimpleName().equals("SolvePreviewCard")) card = card.getParent();
    return card;
  }

  /// The elements the preview that `start` begins names, from the top.
  private static List<String> named(AbstractButton start) {
    return all(card(start), JComponent.class, line -> "solvePreviewElement".equals(line.getName()))
        .stream()
        .map(line -> line.getAccessibleContext().getAccessibleName())
        .filter(name -> name.matches("main\\.(cut_face|grade)"))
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
    // A selection takes the element's bounds as they are when it is made, so it waits for the
    // check of what was accepted.
    window.await(() -> !PreviewData.updating(server(window)), "the check of the accepted solves");
  }

  private static void awaitReview(HostWindow window, int elements) throws Exception {
    var heading = "Solves of " + elements + " elements";
    window.await(
        () -> !all(window.view, JLabel.class, f -> heading.equals(f.getText())).isEmpty(),
        "the review");
  }

  private static List<String> reviewed(HostWindow window) throws Exception {
    return edt(() ->
        all(window.view, JLabel.class, label -> label.getText().matches("\\d+\\. [\\w.]+")).stream()
            .map(JLabel::getText)
            .toList());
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

  /// Writes the workspace once it shows what the picture is of. The preview asks for what it lacks
  /// as it paints, so a picture whose painting led to another frame is taken again.
  private static void shoot(HostWindow window, String subject, Theme theme, Callable<Boolean> there)
      throws Exception {
    var pane = window.view.view3dPane();
    Callable<Boolean> ready = () -> settled(window) && there.call();
    long until = System.nanoTime() + SHOWN_WITHIN;
    edt(() -> Screenshots.workspace(window));
    while (true) {
      window.await(ready, "what " + subject + " is of");
      DrawnViews.awaitRest(pane, REST_MILLIS);
      // The event thread puts a delivered frame on screen before it answers.
      long drawn = edt(() -> DrawnViews.framesDrawn(pane));
      var picture = edt(() -> Screenshots.workspace(window));
      DrawnViews.awaitRest(pane, REST_MILLIS);
      if (edt(
          () ->
              DrawnViews.awaitRest(pane, 0)
                  && DrawnViews.framesDrawn(pane) == drawn
                  && ready.call())) {
        Screenshots.write(picture, subject, theme);
        return;
      }
      if (System.nanoTime() > until) {
        throw new AssertionError("The preview did not come to rest for " + subject);
      }
    }
  }

  /// Whether the Inspector has a sentence that starts with these words. On the event thread, as are
  /// the other things a picture is of.
  private static boolean tells(HostWindow window, String start) {
    return InspectorSections.read(window, InspectorSections.FACTS).stream()
        .anyMatch(line -> line.startsWith(start));
  }

  /// A layer's entries are data until the view finds room to draw its key.
  private static void assertKeyDrawn(HostWindow window) throws Exception {
    assertTrue(
        edt(() -> DrawnViews.keyDrawn(window.view.view3dPane())), "the key is in the picture");
  }

  /// Whether the preview draws a layer and keys it with these entries.
  private static boolean keyed(HostWindow window, String layer, String... entries)
      throws ReflectiveOperationException {
    var overlay = DrawnViews.layer(window.view.view3dPane(), layer);
    return overlay != null
        && !overlay.primitives().isEmpty()
        && overlay.legend().stream()
            .map(Viewport.LegendEntry::label)
            .toList()
            .containsAll(List.of(entries));
  }

  private static String caption(HostWindow window, String layer)
      throws ReflectiveOperationException {
    return DrawnViews.layer(window.view.view3dPane(), layer).caption();
  }

  private static List<String> lines(HostWindow window) {
    return DrawnViews.lines(window.view.view3dPane());
  }

  /// The labels of the profile's markers of one kind, along the profile.
  private static List<String> marks(HostWindow window, String kind) {
    return DrawnViews.markers(window.view.view3dPane()).stream()
        .filter(marker -> marker.id().startsWith(kind))
        .map(ProfileSource.Marker::label)
        .toList();
  }

  /// The blocks of the cells that are an element's own, none until Studio has read them.
  private static List<String> blocks(HostWindow window, String element)
      throws ReflectiveOperationException {
    return server(window).elementCells(element).stream()
        .flatMap(cells -> cells.runs().stream())
        .filter(run -> run.takenBy() == null)
        .map(LanguageServer.Run::block)
        .distinct()
        .toList();
  }

  /// Whether Studio has nothing left to check, load or move before the preview shows the present
  /// design. On the event thread.
  private static boolean settled(HostWindow window) throws ReflectiveOperationException {
    var scene = field(window.view, "localScene");
    var active = field(scene, "active");
    return !PreviewData.updating(server(window))
        && !(boolean) field(scene, "drivePending")
        && active != null
        && ((TileStreamer) field(active, "streamer")).idle()
        && DrawnViews.current(window.view.view3dPane());
  }

  private static LanguageServer server(HostWindow window) throws ReflectiveOperationException {
    return (LanguageServer) field(window.view, "lsp");
  }

  private static Object field(Object owner, String name) throws ReflectiveOperationException {
    Field field = owner.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.get(owner);
  }
}
