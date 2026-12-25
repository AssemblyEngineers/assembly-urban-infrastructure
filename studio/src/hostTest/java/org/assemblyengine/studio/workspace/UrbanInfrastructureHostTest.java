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
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.JPanel;
import org.assemblyengine.studio.extensions.ExtensionSession.LoadedModule;
import org.assemblyengine.studio.ui.Buttons;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/// The built component jar in Studio's workspace, beside the Earthworks it requires.
@Timeout(240)
class UrbanInfrastructureHostTest {
  /// The module's items in toolbar order, each with what the palette calls it.
  private static final List<Item> ITEMS =
      List.of(
          new Item("bridge", "Bridge"),
          new Item("bridge-on-road", "Bridge on a road"),
          new Item("new-kit", "New kit"),
          new Item("new-section", "New section"),
          new Item("solve", "Solve"),
          new Item("solve-stale", "Solve stale"));

  private record Item(String id, String title) {}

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
      var lock = Files.readString(window.site.resolve("ae.lock"));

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
      window.await(() -> window.view.toolsForTest().session().tool() != null, "the drawing tool");
      window.typePoint("2, -46, 25");
      window.typePoint("29, -46, 25");
      window.run("tools.commit");

      window.awaitDesign(
          "post.ae", "bridge bridge_1 {", "path = [[2, -46, 25], [29, -46, 25]]", "width = 5");
      var refused =
          "bridge_1 has a path of its own. Use Bridge, or clear the selection to start a new"
              + " bridge.";
      window.await(
          () -> refused.equals(window.reason(action("bridge-on-road"))), "the road tool refused");
      // A toolbar button says in its tooltip why it can't run.
      window.await(
          () -> window.button("bridge-on-road").getToolTipText().contains(refused),
          "the button to say why");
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
      way.start(window, "bridge-on-road", "Bridge on a road");
      window.await(() -> window.view.toolsForTest().session().tool() != null, "the drawing tool");
      window.run("tools.pick");
      onEdt(() -> window.view.selectElementForTest("road"));
      window.run("tools.pick-selected");
      window.run("tools.pick");
      window.typeRange("1", "26");
      window.run("tools.commit");

      window.awaitDesign(
          "post.ae", "bridge bridge_1 {", "carries = road", "from = 1", "to = 26", "width = 5");
      onEdt(() -> window.view.selectElementForTest("bridge_1"));
      var refused =
          "bridge_1 carries road. Use Bridge on a road, or clear the selection to start a new"
              + " bridge.";
      window.await(() -> refused.equals(window.reason(action("bridge"))), "the path tool refused");
    }
  }

  @Test
  void startsStudiosNewKitAndNewSection() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      assertEquals("Open a kit first.", edt(() -> window.reason(action("new-section"))));
      window.press("new-kit");
      window.await(() -> window.dialogs.size() == 1, "the new kit dialog");
      window.dismiss();
      window.choose("New kit", action("new-kit"));
      window.await(() -> window.dialogs.size() == 2, "the dialog from the palette");
      window.dismiss();

      onEdt(() -> window.view.kitPanes().openKit(Path.of("data/kits/road.aekit"), true));
      window.await(() -> window.shows("Space paints"), "the kit's sections");
      window.press("new-section");
      window.await(() -> window.dialogs.size() == 3, "the new section dialog");
      window.dismiss();
      window.choose("New section", action("new-section"));
      window.await(() -> window.dialogs.size() == 4, "the dialog from the palette");
    }
  }

  @Test
  void solvesTheSelectedBridgeThroughThePreviewAndTheReview() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      TOOLBAR.start(window, "bridge", "Bridge");
      window.await(() -> window.view.toolsForTest().session().tool() != null, "the drawing tool");
      window.typePoint("2, -46, 25");
      window.typePoint("29, -46, 25");
      window.run("tools.commit");
      window.awaitDesign("post.ae", "bridge bridge_1 {");

      PALETTE.start(window, "solve", "Solve");
      cancel(window, startOfPreview(window));
      TOOLBAR.start(window, "solve", "Solve");
      var start = startOfPreview(window);
      assertFalse(Files.exists(window.site.resolve("data/solved/bridge_1.solved")));
      onEdt(start::doClick);
      window.run("proposal.accept");

      window.await(
          () -> Files.exists(window.site.resolve("data/solved/bridge_1.solved")),
          "the accepted solution");
      window.await(() -> window.reason(action("solve")) == null, "Solve to be offered again");
    }
  }

  @Test
  void showsWhatEachSolveWillRunBeforeItRuns() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      for (var way : List.of(TOOLBAR, PALETTE)) {
        way.start(window, "solve-stale", "Solve stale");
        cancel(window, startOfPreview(window));
      }
      try (var files = Files.walk(window.site.resolve("data"))) {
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

  private static AbstractButton startOfPreview(HostWindow window) throws Exception {
    window.await(() -> !previewButtons(window).toList().isEmpty(), "the solve preview");
    return edt(() -> previewButtons(window).findFirst().orElseThrow());
  }

  /// The button of the waiting preview card that starts what it shows.
  private static Stream<AbstractButton> previewButtons(HostWindow window) {
    return HostWindow.all(window.view, JPanel.class, panel -> isPreviewCard(panel)).stream()
        .flatMap(card ->
            HostWindow.all(
                card,
                AbstractButton.class,
                button -> "Solve".equals(button.getText()) && !Buttons.isBlocked(button))
                .stream());
  }

  private static boolean isPreviewCard(JPanel panel) {
    return panel.getClass().getSimpleName().equals("SolvePreviewCard");
  }
}
