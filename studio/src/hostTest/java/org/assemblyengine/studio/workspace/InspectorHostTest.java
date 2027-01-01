package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.DrawnSite.BRIDGE_LAYERS;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;
import static org.assemblyengine.studio.workspace.InspectorSections.FACTS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import javax.swing.AbstractButton;
import org.assemblyengine.studio.ui.kit.PicturePicker;
import org.assemblyengine.studio.view3d.DrawnViews;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/// The module's Inspector sections in Studio itself, over files that the Engine solved.
@Timeout(240)
class InspectorHostTest {
  private static final String UP_TO_DATE = "Solved, and up to date.";
  private static final String KIT_CHANGED = "Needs solving. The kit changed since the last solve.";
  private static final String SOMETHING = "Needs solving. Something it was solved from changed";

  @TempDir Path temporary;

  /// The one kit of the fixture site's lock that has a bridge's roles.
  private static byte[] shippedKit(HostWindow window) throws Exception {
    try (var files = Files.walk(window.root.resolve(".ae-world/libraries"))) {
      return Files.readAllBytes(
          files
              .filter(file -> file.endsWith("data/kits/plain_stone.aekit"))
              .findFirst()
              .orElseThrow());
    }
  }

  /// Solves the selected structure and confirms the command that Studio shows.
  private static void solve(HostWindow window) throws Exception {
    window.press("solve");
    UrbanInfrastructureHostTest.startPreview(window);
  }

  @Test
  void showsWhatMovedAndLooksThereWhenAsked() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      DrawnSite.solve(window);
      DrawnSite.select(window, "arch");
      DrawnSite.awaitLayers(window, BRIDGE_LAYERS);
      InspectorSections.await(window, FACTS, "Supports at stations");

      assertEquals(
          List.of(
              UP_TO_DATE,
              "The support wanted at station 13 stands at station 11: a road is in the way, with"
                  + " the clear height over it.",
              "[Show]",
              "The support wanted at station 20 is left out: a keep box is in the way.",
              "[Show]",
              "Supports at stations 7 and 11.",
              "Sections in its kit: deck_5, deck_7, deck_9, wall_face, bore, culvert,"
                  + " conduit, lock and weir."),
          InspectorSections.shown(window, FACTS));

      InspectorSections.press(window, FACTS, "Show: The support wanted at station 20");

      window.await(
          () -> DrawnViews.selectedAt(window.view.view3dPane()).equals(OptionalDouble.of(20.5)),
          "station 20 in the profile");
    }
  }

  @Test
  void saysThatTheKitChangedOnlyWhenItDid() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      DrawnSite.solve(window);
      DrawnSite.select(window, "arch");
      InspectorSections.await(window, FACTS, UP_TO_DATE);

      var settings = window.assembly.resolve("settings.ae");
      String written = Files.readString(settings);

      // Another clear height leaves the library's kit, whose digest the solved file has, as it was.
      Files.writeString(
          window.assembly.resolve("settings.ae"),
          "settings urban_infrastructure {\n  clear_over_road = 10\n}\n");
      InspectorSections.await(window, FACTS, SOMETHING);

      Files.writeString(settings, written);
      InspectorSections.await(window, FACTS, UP_TO_DATE);

      // A copy of the shipped kit, byte for byte, is the same input to the solve.
      var own = window.assembly.resolve("data/kits/own.aekit");
      Files.createDirectories(own.getParent());
      Files.write(own, shippedKit(window));
      var design = window.assembly.resolve("crossing.ae");
      Files.writeString(
          design,
          Files.readString(design)
              .replace("  span = 7\n", "  span = 7\n  kit = \"kits/own.aekit\"\n"));
      Files.writeString(own, "# A darker stone.\n", StandardOpenOption.APPEND);

      InspectorSections.await(window, FACTS, KIT_CHANGED);
      assertEquals(List.of(KIT_CHANGED, "[Solve]"), InspectorSections.state(window));
    }
  }

  @Test
  void marksABridgeAsNeedingASolveWhenAnotherTypeIsPicked() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      DrawnSite.solve(window);
      DrawnSite.select(window, "ford");
      InspectorSections.await(window, FACTS, UP_TO_DATE);
      // The window is too narrow for the Inspector to stand open beside the views.
      window.run("view.inspector");
      window.await(
          () -> {
            var picker = tiles(window);
            return picker != null
                && picker.choices().stream()
                    .anyMatch(choice ->
                        choice.name().equals(window.element("std_piers"))
                            && choice.picture().isPresent());
          },
          "a tile with the picture of std_piers");
      PicturePicker picker = InspectorSections.types(window);

      onEdt(() -> {
        var names = picker.choices().stream().map(PicturePicker.Choice::name).toList();
        var buttons = HostWindow.all((Container) picker, AbstractButton.class, _ -> true);
        buttons.get(names.indexOf(window.element("std_piers"))).doClick(0);
      });

      InspectorSections.await(window, FACTS, "Needs solving.");
      assertEquals("[Solve]", InspectorSections.state(window).getLast());
      // Studio writes the pick into the design.
      window.await(
          () ->
              Files.readString(window.assembly.resolve("crossing.ae")).contains("type = std_piers"),
          "the picked type in the design");
    }
  }

  private static PicturePicker tiles(HostWindow window) {
    try {
      var found = window.view.getClass().getDeclaredField("inspector");
      found.setAccessible(true);
      var pickers =
          HostWindow.all((Container) found.get(window.view), PicturePicker.class, _ -> true);
      return pickers.isEmpty() ? null : pickers.getFirst();
    } catch (ReflectiveOperationException failed) {
      throw new AssertionError(failed);
    }
  }

  @Test
  void saysWhichPlacesOfFixturesTakeNoPart() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      DrawnSite.solve(
          window,
          Map.of(
              "lamps.ae",
              """
              fixtures posts {
                carries = lane
                part = lamp_single
                side = right
                offset = 3
                every = 4
                keep = [{ box = { min = [8, -64, 7] max = [24, -40, 13] } }]
              }
              """));
      DrawnSite.select(window, "posts");
      InspectorSections.await(window, FACTS, UP_TO_DATE);
      // Until the solved file is read, the section says "Carries lane." without the stations.
      InspectorSections.await(window, FACTS, "Carries lane from station");

      var shown = InspectorSections.shown(window, FACTS);
      assertTrue(shown.stream().anyMatch(line -> line.contains("keep box")), shown.toString());
      assertTrue(shown.stream().anyMatch(line -> line.endsWith("a part.")), shown.toString());
    }
  }

  @Test
  void leavesAStopOfItsSolveToStudioWhichShowsItWithItsBox() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      DrawnSite.solve(window);
      // No bridge of this height leaves the lane so much room.
      Files.writeString(
          window.assembly.resolve("settings.ae"),
          "settings urban_infrastructure {\n  clear_over_road = 10\n}\n");
      DrawnSite.select(window, "arch");
      InspectorSections.await(window, FACTS, SOMETHING);
      window.run("view.inspector");

      solve(window);

      window.await(() -> window.shows("which needs 10"), "why the solve stopped");
      window.await(
          () ->
              !HostWindow.all(
                      window.view,
                      AbstractButton.class,
                      button -> "Show in view".equals(button.getText()))
                  .isEmpty(),
          "the link to the stop's box");
    }
  }
}
