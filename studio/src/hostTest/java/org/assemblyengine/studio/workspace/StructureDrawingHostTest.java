package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.DrawnSite.BRIDGE_LAYERS;
import static org.assemblyengine.studio.workspace.DrawnSite.EARTHWORK_LAYERS;
import static org.assemblyengine.studio.workspace.DrawnSite.UI;
import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeMap;
import javax.swing.JComponent;
import org.assemblyengine.studio.api.ProfileSource;
import org.assemblyengine.studio.api.Viewport;
import org.assemblyengine.studio.api.Workspace;
import org.assemblyengine.studio.extensions.ExtensionSession;
import org.assemblyengine.studio.view3d.DrawnViews;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/// The drawing of a solved bridge in Studio itself, on a site that also has an earthwork. Both
/// modules draw what is selected, so their layers are never on screen at once.
@Timeout(240)
class StructureDrawingHostTest {
  private static final String SHOW_LEFT_OUT = "Show: The support wanted at station";

  private static final Set<String> EARTHWORKS_SECTIONS =
      Set.of("earthworks/solve-repair", "earthworks/solve-state");

  /// The sections of Urban Infrastructure, each of which shows only where it has something to say.
  private static final Set<String> URBAN_SECTIONS =
      Set.of("urban_infrastructure/solve-drawing", "urban_infrastructure/structure-facts");

  /// The section with the sentence about a solve that cannot be drawn.
  private static final String SENTENCE = "urban_infrastructure/solve-drawing";

  @TempDir Path temporary;

  private static Workspace.CameraPlace camera(HostWindow window) throws Exception {
    return edt(() ->
        window.view.extensionSession().loadedModules().getLast().context().camera().current());
  }

  private static OptionalDouble selectedAt(HostWindow window) throws Exception {
    return edt(() -> DrawnViews.selectedAt(window.view.view3dPane()));
  }

  private static List<String> markers(HostWindow window) throws Exception {
    return edt(() ->
        DrawnViews.markers(window.view.view3dPane()).stream()
            .map(ProfileSource.Marker::id)
            .toList());
  }

  /// The ids of the inspector sections that the loaded modules have, and of those the ones that
  /// show something.
  private static Map<String, Boolean> sections(HostWindow window) throws Exception {
    return edt(() -> {
      var sections = field(field(field(window.view, "inspector"), "sections"), "sections");
      var shown = new TreeMap<String, Boolean>();
      ((Map<?, ?>) sections)
          .forEach((id, section) -> shown.put((String) id, ((JComponent) section).isVisible()));
      return shown;
    });
  }

  private static Object field(Object owner, String name) throws ReflectiveOperationException {
    var field = owner.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.get(owner);
  }

  private static void pick(HostWindow window, String layer, String description) throws Exception {
    var item =
        DrawnSite.layer(window, layer).primitives().stream()
            .map(Viewport.Pickable.class::cast)
            .filter(found -> found.description().startsWith(description))
            .findFirst()
            .orElseThrow();
    onEdt(item.picked());
  }

  private static void awaitLabel(HostWindow window, String layer, String label) throws Exception {
    window.await(
        () -> {
          var drawn = DrawnViews.layer(window.view.view3dPane(), layer);
          return drawn != null && DrawnSite.labels(drawn).contains(label);
        },
        "the label " + label);
  }

  @Test
  void drawsASolvedBridgeAndItsProfileOnASiteWithAnEarthwork() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      DrawnSite.solve(window);

      DrawnSite.select(window, "arch");
      DrawnSite.awaitLayers(window, BRIDGE_LAYERS);
      assertEquals(
          List.of("lane: 8 clear", "Water: 9 clear"),
          DrawnSite.labels(DrawnSite.layer(window, UI + "clearance")));
      assertEquals(
          List.of("Moved", "Left out"), DrawnSite.labels(DrawnSite.layer(window, UI + "supports")));
      assertEquals(2, DrawnSite.layer(window, UI + "faces").primitives().size());
      window.await(
          () -> DrawnViews.markers(window.view.view3dPane()).size() == 5, "the profile's markers");
      assertEquals(
          List.of(
              "clear:road:lane:13",
              "clear:water::2",
              "support:7:7:0",
              "support:11:13:1",
              "support:20:20:2"),
          markers(window));
      assertEquals(
          List.of("Deck depth", "lane: 8 clear", "Water: 9 clear"),
          edt(() -> DrawnViews.bands(window.view.view3dPane())));

      DrawnSite.select(window, "grade");
      DrawnSite.awaitLayers(window, EARTHWORK_LAYERS);
      assertEquals(List.of(), markers(window).stream().filter(id -> id.startsWith("s")).toList());
      var both = new HashSet<>(EARTHWORKS_SECTIONS);
      both.addAll(URBAN_SECTIONS);
      assertEquals(both, sections(window).keySet());
      assertFalse(DrawnSite.saysWhy(window));

      DrawnSite.select(window, "arch");
      DrawnSite.awaitLayers(window, BRIDGE_LAYERS);
    }
  }

  @Test
  void movesTheCameraAndMarksTheStationBetweenTheViewsAndTheProfile() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      DrawnSite.solve(window);
      DrawnSite.select(window, "arch");
      DrawnSite.awaitLayers(window, BRIDGE_LAYERS);

      // Studio frames a picked marker's cells only once the preview has a size.
      DrawnSite.layOut(window);
      var before = camera(window);
      pick(window, UI + "supports", "Support at station 7");
      window.await(
          () -> DrawnViews.selectedAt(window.view.view3dPane()).equals(OptionalDouble.of(7.5)),
          "station 7 in the profile");
      assertEquals(before, camera(window));

      pick(window, UI + "supports", SHOW_LEFT_OUT);
      window.await(
          () -> DrawnViews.selectedAt(window.view.view3dPane()).equals(OptionalDouble.of(20.5)),
          "station 20 in the profile");
      var looking = camera(window);
      assertEquals(22.5, looking.target().x(), 0.01);
      assertEquals(5.5, looking.target().z(), 0.01);

      onEdt(() -> DrawnViews.pickMarker(window.view.view3dPane(), "support:7:7:0"));
      window.await(
          () -> DrawnViews.selectedAt(window.view.view3dPane()).equals(OptionalDouble.of(7.5)),
          "the picked marker");
      assertNotEquals(looking.target(), camera(window).target());
      // It frames the pier at x 9, far from the one the camera looked at before.
      assertEquals(9.5, camera(window).target().x(), 4.0);
      assertEquals(OptionalDouble.of(7.5), selectedAt(window));
    }
  }

  @Test
  void drawsAShortClearHeightOfAStaleBridgeInTheConflictColor() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      DrawnSite.solve(window);
      DrawnSite.select(window, "arch");
      awaitLabel(window, UI + "clearance", "lane: 8 clear");

      Files.writeString(
          window.assembly.resolve("settings.ae"),
          "settings urban_infrastructure {\n  clear_over_road = 10\n  clear_over_water = 6\n}\n");

      awaitLabel(window, UI + "clearance", "lane: 8 clear, 10 needed");
      window.await(
          () -> {
            var drawn = DrawnViews.layer(window.view.view3dPane(), UI + "clearance");
            return drawn != null && !drawn.caption().isEmpty();
          },
          "the stale caption");
      var clearance = DrawnSite.layer(window, UI + "clearance");
      assertEquals("Last solve, before your changes", clearance.caption());
      assertEquals(
          List.of("Too little clear height", "Clear height"),
          clearance.legend().stream().map(Viewport.LegendEntry::label).toList());
      assertEquals(
          List.of("cad-conflict", "text-muted"),
          clearance.legend().stream().map(Viewport.LegendEntry::colorToken).toList());
    }
  }

  @Test
  void saysInTheInspectorWhyADamagedSolveIsNotDrawn() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      DrawnSite.solve(window);
      DrawnSite.damage(window, "arch");

      DrawnSite.select(window, "arch");

      DrawnSite.awaitSentence(window);
      assertTrue(sections(window).get(SENTENCE));
      assertEquals(List.of(), DrawnSite.layers(window));
      assertEquals(List.of(), markers(window));
      DrawnSite.select(window, "grade");
      DrawnSite.awaitLayers(window, EARTHWORK_LAYERS);
      assertFalse(DrawnSite.saysWhy(window));
    }
  }

  @Test
  void leavesTheLayersOfEarthworksWhenItsOwnModuleIsUnloaded() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      DrawnSite.solve(window);
      DrawnSite.select(window, "arch");
      DrawnSite.awaitLayers(window, BRIDGE_LAYERS);

      onEdt(() -> unload(window.view.extensionSession(), "urban_infrastructure"));

      DrawnSite.awaitLayers(window, List.of());
      assertEquals(List.of(), markers(window));
      DrawnSite.select(window, "grade");
      DrawnSite.awaitLayers(window, EARTHWORK_LAYERS);
      assertEquals(EARTHWORKS_SECTIONS, sections(window).keySet());
      assertEquals(
          List.of("Earthworks"),
          edt(() ->
              window.view.workspaceToolbar().extensionGroups().stream()
                  .map(group -> group.title())
                  .toList()));
      DrawnSite.select(window, "arch");
      DrawnSite.awaitLayers(window, List.of());
    }
  }

  /// Stops one module as Studio stops every module when the site closes. Studio has no command that
  /// unloads one while the site is open, so this calls what it would.
  private static void unload(ExtensionSession session, String name) {
    try {
      var loaded = ExtensionSession.class.getDeclaredField("loaded");
      loaded.setAccessible(true);
      var modules = (List<?>) loaded.get(session);
      var names = session.loadedModules().stream().map(ExtensionSession.LoadedModule::name);
      int at = names.toList().indexOf(name);
      var stop =
          List.of(ExtensionSession.class.getDeclaredMethods()).stream()
              .filter(method -> method.getName().equals("stop"))
              .findFirst()
              .orElseThrow();
      stop.setAccessible(true);
      stop.invoke(session, modules.remove(at));
    } catch (ReflectiveOperationException failed) {
      throw new AssertionError(failed);
    }
  }
}
