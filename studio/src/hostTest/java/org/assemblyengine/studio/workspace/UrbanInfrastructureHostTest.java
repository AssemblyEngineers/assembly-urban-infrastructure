package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.action;
import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JPanel;
import org.assemblyengine.studio.extensions.ExtensionSession.LoadedModule;
import org.assemblyengine.studio.ui.Buttons;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/// The built component jar in Studio's workspace, beside the Earthworks it requires.
///
/// The Bridge, Wall, Tunnel and Fixtures tools take a path or a picked element, so these need a
/// Studio that finishes a tool by its pick, without a drawing.
@Timeout(240)
class UrbanInfrastructureHostTest {
  /// The module's items in toolbar order, each with what the palette calls it.
  private static final List<Item> ITEMS =
      List.of(
          new Item("bridge", "Bridge"),
          new Item("wall", "Wall"),
          new Item("tunnel", "Tunnel"),
          new Item("conduit", "Conduit"),
          new Item("fixtures", "Fixtures"),
          new Item("lock", "Lock"),
          new Item("culvert", "Culvert"),
          new Item("weir", "Weir"),
          new Item("new-kit", "Kit"),
          new Item("copy-style", "Copy style"),
          new Item("new-section", "Section"),
          new Item("solve", "Solve"),
          new Item("solve-stale", "Solve stale"),
          new Item("see-into", "See into tunnel"));

  private record Item(String id, String title) {}

  private static final String PATH_1 = "path = [[2, -46, 25], [29, -46, 25]]";
  private static final String PATH_2 = "path = [[2, -46, 27], [29, -46, 27]]";

  /// The cells of stations 1 and 26 of the site's road, as the tools write an end.
  private static final String AT_1 = "from_at = [3, -46, 16]";

  private static final String AT_26 = "to_at = [28, -46, 16]";

  /// The cells of stations 5 and 20.
  private static final String AT_5 = "from_at = [7, -46, 16]";

  private static final String AT_20 = "to_at = [22, -46, 16]";

  private static final String PICK_FIRST =
      "An end of this stretch is a position, which the tool takes from the road's line. Pick the"
          + " road first.";

  /// Why the bridge tool refuses a road, in the words it gives Studio.
  private static final String OWN_LINE_REFUSED =
      "A bridge with a path, width, section or radius of its own cannot carry a road.";

  private static final String EMPTY_PICK_REFUSED =
      "The tool cannot take away what this bridge carries. Pick another road to replace it.";

  /// What Studio says when the authoring tool refuses a range and gives no words.
  private static final String RANGE_REFUSED =
      "The range didn’t change. Check both endpoints and preview again.";

  /// Why Studio does not finish a new bridge with neither.
  private static final String NEITHER = "Place at least 2 points or pick an element first.";

  /// The two ways a builder reaches an item.
  private interface Way {
    void start(HostWindow window, String id, String title) throws Exception;
  }

  private static final Way TOOLBAR = (window, id, title) -> window.press(id);
  private static final Way PALETTE = (window, id, title) -> window.choose(title, action(id));

  @TempDir Path temporary;

  @Test
  void loadsTheModuleFromTheComponentJarBesideEarthworks() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      var modules = edt(() -> window.view.extensionSession().loadedModules());
      var lock = Files.readString(window.root.resolve("world.lock"));

      assertEquals(
          List.of("earthworks", "urban_infrastructure"),
          modules.stream().map(LoadedModule::name).toList());
      assertEquals(List.of("earthworks", "urban_infrastructure"), window.asked);
      assertTrue(lock.contains(modules.getLast().fingerprint()), modules.toString());
      onEdt(() -> {
        var groups = window.view.workspaceToolbar().extensionGroups();
        assertEquals(
            List.of("Earthworks", "Urban Infrastructure"),
            groups.stream().map(group -> group.title()).toList());
        assertEquals(
            ITEMS.stream().map(item -> action(item.id())).toList(),
            groups.getLast().commands().stream().map(command -> command.id()).toList());
        for (var item : ITEMS) {
          assertTrue(window.button(item.id()) != null, item.id() + " has no button");
          assertTrue(window.view.siteActions().has(action(item.id())), item.id());
        }
      });
    }
  }

  @Test
  void placesABridgeByItsPathFromTheToolbar() throws Exception {
    placeByPath(TOOLBAR);
  }

  @Test
  void placesABridgeByItsPathFromThePaletteAndTheKeyboard() throws Exception {
    placeByPath(PALETTE);
  }

  private void placeByPath(Way way) throws Exception {
    try (var window = HostWindow.open(temporary)) {
      way.start(window, "bridge", "Bridge");
      opened(window);
      draw(window, 25);
      window.run("tools.commit");

      window.awaitDesign("post.ae", "bridge bridge_1 {", PATH_1, "width = 5");
      assertFalse(edt(() -> window.design("post.ae")).contains("carries"));
    }
  }

  @Test
  void placesABridgeOnAPickedRoadFromTheToolbar() throws Exception {
    placeOnRoad(TOOLBAR);
  }

  @Test
  void placesABridgeOnAPickedRoadFromThePaletteAndTheKeyboard() throws Exception {
    placeOnRoad(PALETTE);
  }

  private void placeOnRoad(Way way) throws Exception {
    try (var window = HostWindow.open(temporary)) {
      way.start(window, "bridge", "Bridge");
      opened(window);
      pickRoad(window);
      window.run("tools.commit");

      window.awaitDesign("post.ae", "bridge bridge_1 {", "carries = road");
      var written = edt(() -> window.design("post.ae"));
      assertFalse(
          written.contains("path") || written.contains("from =") || written.contains("width = 5"),
          written);
    }
  }

  @Test
  void solvesABridgeOnAStretchOfARoadThroughThePreviewAndTheReview() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      TOOLBAR.start(window, "bridge", "Bridge");
      opened(window);
      pickRoad(window);
      window.typeRange("1", "26");
      window.run("tools.commit");
      window.awaitDesign("post.ae", "bridge bridge_1 {", "carries = road", AT_1, AT_26);

      solveAndAccept(window, "bridge_1");
    }
  }

  @Test
  void keepsASavedStretchInPositionsAndTakesItFromThePickedRoad() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      TOOLBAR.start(window, "bridge", "Bridge");
      opened(window);
      pickRoad(window);
      window.typeRange("1", "26");
      window.run("tools.commit");
      window.awaitDesign("post.ae", "bridge bridge_1 {", "carries = road", AT_1, AT_26);
      var placed = edt(() -> window.design("post.ae"));

      reopen(window, "bridge_1", "bridge");
      window.typeRange("5", "20");
      window.await(() -> window.said(PICK_FIRST), "the stations refused");
      window.run("tools.commit");
      window.awaitDesign("post.ae", placed);

      reopen(window, "bridge_1", "bridge");
      pickRoad(window);
      window.typeRange("5", "20");
      window.run("tools.commit");
      window.awaitDesign("post.ae", AT_5, AT_20);
      var moved = edt(() -> window.design("post.ae"));
      assertFalse(moved.contains("from =") || moved.contains("to ="), moved);
    }
  }

  @Test
  void solvesABridgeOnItsOwnPathThroughThePreviewAndTheReview() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      TOOLBAR.start(window, "bridge", "Bridge");
      opened(window);
      draw(window, 25);
      window.run("tools.commit");
      window.awaitDesign("post.ae", "bridge bridge_1 {", PATH_1);

      solveAndAccept(window, "bridge_1");
    }
  }

  /// The path runs along the terrace west of the gorge, where the ground is level.
  @Test
  void solvesAWallDrawnOnItsOwnPathThroughThePreviewAndTheReview() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      TOOLBAR.start(window, "wall", "Wall");
      opened(window);
      window.typePoint("4, -46, 23");
      window.typePoint("4, -46, 30");
      window.run("tools.commit");
      window.awaitDesign("post.ae", "wall wall_1 {", "path = [[4, -46, 23], [4, -46, 30]]");
      var written = edt(() -> window.design("post.ae"));
      assertFalse(written.contains("type =") || written.contains("top"), written);

      solveAndAccept(window, "wall_1");
    }
  }

  @Test
  void placesFixturesByAPathFromThePaletteAndTheKeyboard() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      PALETTE.start(window, "fixtures", "Fixtures");
      opened(window);
      draw(window, 25);
      window.run("tools.commit");

      window.awaitDesign("post.ae", "fixtures fixtures_1 {", PATH_1, "part = lamp_single");
      var written = edt(() -> window.design("post.ae"));
      assertFalse(written.contains("carries") || written.contains("offset"), written);
    }
  }

  @Test
  void placesFixturesByAPathFromTheToolbar() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      TOOLBAR.start(window, "fixtures", "Fixtures");
      opened(window);
      draw(window, 25);
      window.run("tools.commit");

      window.awaitDesign("post.ae", "fixtures fixtures_1 {", PATH_1, "part = lamp_single");
    }
  }

  @Test
  void keepsSavedFixturesBesideTheirPickedRoad() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      TOOLBAR.start(window, "fixtures", "Fixtures");
      opened(window);
      pick(window, "road", "road");
      window.run("tools.commit");
      window.awaitDesign(
          "post.ae",
          "carries = road",
          "side = both",
          "offset = 5",
          "every = 8",
          "part = lamp_single",
          "faces = road");
      var placed = edt(() -> window.design("post.ae"));
      assertFalse(placed.contains("path") || placed.contains("slot"), placed);

      reopen(window, "fixtures_1", "fixtures");
      window.run("tools.commit");
      window.awaitDesign("post.ae", placed);

      reopen(window, "fixtures_1", "fixtures");
      draw(window, 27);
      finishInVain(window);
      window.run("tools.cancel");
      window.await(() -> window.view.toolsForTest().session().tool() == null, "the tool gone");
      assertEquals(placed, edt(() -> window.design("post.ae")));
    }
  }

  @Test
  void solvesLampsOnAPickedBridgeThroughThePreviewAndTheReview() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      TOOLBAR.start(window, "bridge", "Bridge");
      opened(window);
      draw(window, 25);
      window.run("tools.commit");
      window.awaitDesign("post.ae", "bridge bridge_1 {", PATH_1);
      solveAndAccept(window, "bridge_1");

      TOOLBAR.start(window, "fixtures", "Fixtures");
      opened(window);
      pick(window, "structure", "bridge_1");
      window.run("tools.commit");
      window.awaitDesign(
          "post.ae",
          "fixtures fixtures_1 {",
          "carries = bridge_1",
          "slot = parapet",
          "every = 8",
          "part = lamp_single",
          "faces = road");

      solveAndAccept(window, "fixtures_1");
    }
  }

  /// No station from 5 to 20 is a multiple of the spacing that a road gives by default, so this
  /// solves by the spacing that the tool writes.
  @Test
  void solvesLampsOnAShortStretchOfAPickedRoad() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      TOOLBAR.start(window, "fixtures", "Fixtures");
      opened(window);
      pick(window, "road", "road");
      window.typeRange("5", "20");
      window.run("tools.commit");
      window.awaitDesign("post.ae", "carries = road", AT_5, AT_20, "every = 8");

      solveAndAccept(window, "fixtures_1");
    }
  }

  /// Solves the selected element, by way of a preview that is cancelled first.
  private static void solveAndAccept(HostWindow window, String element) throws Exception {
    var solved = window.assembly.resolve("data/solved/" + element + ".solved");
    PALETTE.start(window, "solve", "Solve");
    cancel(window, startOfPreview(window));
    TOOLBAR.start(window, "solve", "Solve");
    startOfPreview(window);
    assertFalse(Files.exists(solved));
    startPreview(window);
    window.run("proposal.accept");

    window.await(() -> Files.exists(solved), "the accepted solution");
    window.await(() -> window.reason(action("solve")) == null, "Solve to be offered again");
    // Until the editor has read what the accept wrote, Studio starts no tool and says nothing.
    window.await(() -> !window.view.editorPanel().isBusy(), "the editor");
  }

  /// The path is the floor of the tunnel, deep enough under the high terrace for the ground that
  /// its type asks over the lining. Its far end comes out in the wall of the gorge.
  @Test
  void solvesATunnelOnADrawnPathThroughThePreviewAndTheReview() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      TOOLBAR.start(window, "tunnel", "Tunnel");
      opened(window);
      window.typePoint("31, -58, 25");
      window.typePoint("21, -58, 25");
      window.run("tools.commit");
      window.awaitDesign(
          "post.ae",
          "tunnel tunnel_1 {",
          "path = [[31, -58, 25], [21, -58, 25]]",
          "clear_width = 5");

      solveAndAccept(window, "tunnel_1");
    }
  }

  @Test
  void savesNothingForABridgeWithNeitherAPathNorARoad() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      TOOLBAR.start(window, "bridge", "Bridge");
      opened(window);
      window.await(() -> NEITHER.equals(window.reason("tools.commit")), "Finish refused");
      pressFinish(window);

      pickRoad(window);
      window.await(() -> window.reason("tools.commit") == null, "Finish offered");
      clearPick(window);
      window.await(() -> NEITHER.equals(window.reason("tools.commit")), "Finish refused again");
      pressFinish(window);

      assertTrue(edt(() -> window.view.toolsForTest().session().tool() != null));
      var design = edt(() -> window.design("post.ae"));
      assertTrue(design.contains("fixture_post") && !design.contains("bridge"), design);
    }
  }

  @Test
  void takesAPathOrARoadAndNotBoth() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      TOOLBAR.start(window, "bridge", "Bridge");
      opened(window);

      // A started drawing: Studio takes no pick over it.
      window.typePoint("2, -46, 25");
      window.await(
          () -> "Finish this drawing first.".equals(window.reason("tools.pick")),
          "the pick refused");
      window.run("tools.draw-remove");

      // A road and then a path: nothing is saved. The road's line has Studio ask for stations, and
      // it takes no point until it has them.
      pickRoad(window);
      window.await(
          () -> "Finish choosing the stations first.".equals(window.reason("tools.draw")),
          "the stations asked for");
      window.typeRange("1", "26");
      draw(window, 25);
      finishInVain(window);
      assertFalse(edt(() -> window.design("post.ae")).contains("bridge"));

      window.run("tools.draw-remove");
      window.run("tools.draw-remove");
      window.run("tools.commit");
      window.awaitDesign("post.ae", "bridge bridge_1 {", "carries = road", AT_1, AT_26);
      assertFalse(edt(() -> window.design("post.ae")).contains("path"));
    }
  }

  @Test
  void keepsASavedBridgeOnItsOwnPath() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      TOOLBAR.start(window, "bridge", "Bridge");
      opened(window);
      draw(window, 25);
      window.run("tools.commit");
      window.awaitDesign("post.ae", "bridge bridge_1 {", PATH_1);
      var placed = edt(() -> window.design("post.ae"));

      reopen(window, "bridge_1", "bridge");
      window.run("tools.commit");
      window.awaitDesign("post.ae", placed);

      reopen(window, "bridge_1", "bridge");
      pickRoad(window);
      window.await(() -> window.said(OWN_LINE_REFUSED), "the road refused");
      window.run("tools.cancel");
      window.typeRange("1", "26");
      window.await(() -> window.said(RANGE_REFUSED), "the stations refused");
      window.run("tools.commit");
      window.awaitDesign("post.ae", placed);

      reopen(window, "bridge_1", "bridge");
      draw(window, 27);
      window.run("tools.commit");
      window.awaitDesign("post.ae", "bridge bridge_1 {", PATH_2);
      assertFalse(edt(() -> window.design("post.ae")).contains("bridge_2"));
    }
  }

  @Test
  void keepsASavedBridgeOnItsRoad() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      TOOLBAR.start(window, "bridge", "Bridge");
      opened(window);
      pickRoad(window);
      window.run("tools.commit");
      window.awaitDesign("post.ae", "bridge bridge_1 {", "carries = road");
      var placed = edt(() -> window.design("post.ae"));

      reopen(window, "bridge_1", "bridge");
      window.run("tools.commit");
      window.awaitDesign("post.ae", placed);

      // An untouched selection, previewed: refused, so the bridge stays as it was opened.
      reopen(window, "bridge_1", "bridge");
      window.run("tools.pick");
      window.run("tools.pick");
      window.await(() -> window.said(EMPTY_PICK_REFUSED), "the empty pick refused");
      window.run("tools.cancel");
      window.run("tools.commit");
      window.awaitDesign("post.ae", placed);

      reopen(window, "bridge_1", "bridge");
      window.typeRange("1", "26");
      window.run("tools.commit");
      window.awaitDesign("post.ae", "carries = road", "from = 1", "to = 26");
      var stationed = edt(() -> window.design("post.ae"));

      reopen(window, "bridge_1", "bridge");
      draw(window, 27);
      finishInVain(window);
      window.run("tools.cancel");
      window.await(() -> window.view.toolsForTest().session().tool() == null, "the tool gone");
      assertEquals(stationed, edt(() -> window.design("post.ae")));
    }
  }

  private static void opened(HostWindow window) throws Exception {
    window.await(() -> window.view.toolsForTest().session().tool() != null, "the drawing tool");
  }

  /// Starts the tool of the saved element `element`, which opens it.
  private static void reopen(HostWindow window, String element, String id) throws Exception {
    window.await(() -> window.view.toolsForTest().session().tool() == null, "the tool closed");
    onEdt(() -> window.view.selectElementForTest(window.element(element)));
    window.press(id);
    opened(window);
  }

  private static void draw(HostWindow window, int z) throws Exception {
    window.typePoint("2, -46, " + z);
    window.typePoint("29, -46, " + z);
  }

  private static void pickRoad(HostWindow window) throws Exception {
    window.run("tools.pick");
    onEdt(() -> window.view.selectElementForTest(window.element("road")));
    window.run("tools.pick-selected");
    window.run("tools.pick");
  }

  /// Picks one element with the pick `pick` of a tool that has two, which Studio's list of picks
  /// selects.
  private static void pick(HostWindow window, String pick, String element) throws Exception {
    window.run("tools.pick");
    onEdt(() -> {
      HostWindow.all(
              window.view,
              JComboBox.class,
              box -> "Element selection".equals(box.getAccessibleContext().getAccessibleName()))
          .getFirst()
          .setSelectedItem(pick);
      window.view.selectElementForTest(window.element(element));
    });
    window.run("tools.pick-selected");
    window.run("tools.pick");
  }

  /// Takes the picked road out of the pick's list.
  private static void clearPick(HostWindow window) throws Exception {
    window.run("tools.pick");
    onEdt(() ->
        HostWindow.all(window.view, JList.class, list -> list.getModel().getSize() == 1)
            .getFirst()
            .setSelectedIndex(0));
    window.run("tools.pick-remove");
    window.run("tools.pick");
  }

  /// Presses Finish on a drawing that must not be saved, and waits until the drawing stands again.
  /// Whether Studio holds it back or the tool refuses it, and in what words, is not checked.
  private static void finishInVain(HostWindow window) throws Exception {
    pressFinish(window);
    window.await(() -> !window.view.toolsForTest().session().busy(), "the drawing again");
    assertTrue(edt(() -> window.view.toolsForTest().session().tool() != null));
  }

  /// Presses the drawing prompt's Finish button, whether or not Studio would take it.
  private static void pressFinish(HostWindow window) throws Exception {
    window.await(() -> finishButton(window).isPresent(), "a Finish button");
    onEdt(() -> finishButton(window).orElseThrow().doClick());
  }

  private static Optional<AbstractButton> finishButton(HostWindow window) {
    return HostWindow.all(
            window.view, AbstractButton.class, button -> "drawingFinish".equals(button.getName()))
        .stream()
        .findFirst();
  }

  /// Two bridges, one that names a kit of the site and one on the default kit, which is in the
  /// component's locked library.
  private static final String BRIDGES =
      """
      bridge site_kit {
        path = [[2, -46, 25], [29, -46, 25]]
        width = 5
        kit = "kits/road.aekit"
      }

      bridge library_kit {
        path = [[2, -46, 27], [29, -46, 27]]
        width = 5
      }
      """;

  @Test
  void opensAndExtendsTheKitOfTheSelectedBridge() throws Exception {
    Files.writeString(HostWindow.prepare(temporary).resolve("kit_bridges.ae"), BRIDGES);
    try (var window = HostWindow.open(temporary)) {
      onEdt(() -> window.view.selectElementForTest(window.element("site_kit")));
      window.press("new-kit");
      window.await(() -> window.shows("Space paints"), "the site kit");
      assertEquals(List.of(), window.dialogs);
      window.press("new-section");
      window.await(() -> window.dialogs.size() == 1, "the new section dialog");
      window.dismiss();

      onEdt(() -> window.view.selectElementForTest(window.element("library_kit")));
      var locked =
          "This kit is in the locked library urban_infrastructure, so Studio opens it read-only.";
      window.await(() -> locked.equals(window.reason(action("new-section"))), "Section held back");
      window.choose("Kit", action("new-kit"));
      window.await(() -> window.shows(locked), "the library kit, read-only");
      assertEquals(1, window.dialogs.size());
    }
  }

  @Test
  void startsStudiosNewKitAndNewSection() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      assertEquals("Open a kit first.", edt(() -> window.reason(action("new-section"))));
      window.press("new-kit");
      window.await(() -> window.dialogs.size() == 1, "the new kit dialog");
      window.dismiss();
      window.choose("Kit", action("new-kit"));
      window.await(() -> window.dialogs.size() == 2, "the dialog from the palette");
      window.dismiss();

      onEdt(() -> window.view.kitPanes().openKit(window.inWorld("data/kits/road.aekit"), true));
      window.await(() -> window.shows("Space paints"), "the kit's sections");
      window.press("new-section");
      window.await(() -> window.dialogs.size() == 3, "the new section dialog");
      window.dismiss();
      window.choose("Section", action("new-section"));
      window.await(() -> window.dialogs.size() == 4, "the dialog from the palette");
    }
  }

  @Test
  void showsWhatEachSolveWillRunBeforeItRuns() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      for (var way : List.of(TOOLBAR, PALETTE)) {
        way.start(window, "solve-stale", "Solve stale");
        cancel(window, startOfPreview(window));
      }
      try (var files = Files.walk(window.assembly.resolve("data"))) {
        assertEquals(List.of(), files.filter(file -> file.toString().endsWith(".solved")).toList());
      }
    }
  }

  /// Cancels the waiting preview that `start` belongs to, so that nothing runs.
  private static void cancel(HostWindow window, AbstractButton start) throws Exception {
    onEdt(() -> {
      var cancel =
          HostWindow.all(
                  start.getParent(),
                  AbstractButton.class,
                  button -> "Cancel".equals(button.getText()))
              .getFirst();
      cancel.doClick();
    });
    window.await(
        () -> !start.isShowing() && window.view.unavailableReason("tools.scratch") == null,
        "the preview gone");
  }

  static AbstractButton startOfPreview(HostWindow window) throws Exception {
    window.await(() -> !previewButtons(window).toList().isEmpty(), "the solve preview");
    return edt(() -> previewButtons(window).findFirst().orElseThrow());
  }

  /// Starts what the preview shows. If the design was checked again since the preview opened,
  /// Studio answers the first press by showing what changed, so this presses until the preview is
  /// gone, as a builder would.
  static void startPreview(HostWindow window) throws Exception {
    startOfPreview(window);
    window.await(
        () -> {
          previewButtons(window).findFirst().ifPresent(AbstractButton::doClick);
          return previewCards(window).isEmpty();
        },
        "a started solve");
  }

  /// The button of the waiting preview card that starts what it shows.
  private static Stream<AbstractButton> previewButtons(HostWindow window) {
    return previewCards(window).stream()
        .flatMap(card ->
            HostWindow.all(
                card,
                AbstractButton.class,
                button -> "Solve".equals(button.getText()) && !Buttons.isBlocked(button))
                .stream());
  }

  private static List<JPanel> previewCards(HostWindow window) {
    return HostWindow.all(window.view, JPanel.class, panel -> isPreviewCard(panel));
  }

  private static boolean isPreviewCard(JPanel panel) {
    return panel.getClass().getSimpleName().equals("SolvePreviewCard");
  }
}
