package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;

import java.awt.Component;
import java.awt.Container;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.assemblyengine.studio.api.Viewport;
import org.assemblyengine.studio.view3d.DrawnViews;

/// The host site with things to draw, solved in Studio. The bridge `arch` crosses a road and a
/// river, with a keep box that leaves one of its supports out and a road that moves another. The
/// earthwork `grade` fits a second bridge, `ford`, on the other side of the site, and keeps a box
/// of ground.
final class DrawnSite {
  static final String UI = "urban_infrastructure/";

  static final List<String> BRIDGE_LAYERS =
      List.of(UI + "clearance", UI + "supports", UI + "faces");

  static final List<String> EARTHWORK_LAYERS =
      List.of("earthworks/work-limit", "earthworks/kept-areas", "earthworks/cut-fill");

  private static final String CROSSING =
      """
      road lane {
        line = [[16, -55, 0], [16, -55, 31]]
        radius = []
        width = 3
        kit = "kits/road.aekit"
      }

      bridge arch {
        path = [[2, -46, 5], [29, -46, 5]]
        width = 5
        crosses = [lane]
        in_water = yes
        span = 7
        keep = [{ box = { min = [20, -60, 3] max = [27, -50, 7] } }]
      }

      bridge ford {
        path = [[5, -44, 26], [26, -44, 26]]
        width = 5
        type = std_bents
      }
      """;

  private static final String GRADE =
      """
      earthwork grade {
        areas = [{ box = { min = [0, -64, 22] max = [9, 8, 30] } }]
        keep = [{ box = { min = [1, -60, 23] max = [3, -44, 25] } }]
        cut_slope = 1
        fill_slope = 1
        replant = none
        fits = [ford]
      }
      """;

  private DrawnSite() {}

  /// Writes the design and solves everything, as a builder does.
  static void solve(HostWindow window) throws Exception {
    solve(window, Map.of());
  }

  /// The same, with more design files of the test beside it.
  static void solve(HostWindow window, Map<String, CharSequence> more) throws Exception {
    // The fixture's post stands where a pier of the arch lands, and its test structures stand on
    // its own road, so this assembly keeps only the kits, the settings and the types.
    var removed =
        Stream.of("post.ae", "road.ae", "structure.ae").map(window.assembly::resolve).toList();
    var designs = new LinkedHashMap<Path, CharSequence>();
    more.forEach((file, design) -> designs.put(window.assembly.resolve(file), design));
    designs.put(window.assembly.resolve("crossing.ae"), CROSSING);
    designs.put(window.assembly.resolve("grade.ae"), GRADE);
    window.changeOutside(
        () -> {
          for (var file : removed) Files.delete(file);
          for (var design : designs.entrySet())
            Files.writeString(design.getKey(), design.getValue());
        },
        Stream.concat(removed.stream(), designs.keySet().stream()).toArray(Path[]::new));

    select(window, "arch");
    window.press("solve-stale");
    UrbanInfrastructureHostTest.startPreview(window);
    window.run("proposal.accept");
    var solved = window.assembly.resolve("data/solved");
    window.await(
        () -> written(solved, "arch.solved") && written(solved, "grade.solved"),
        "the accepted solves");
    // Studio writes the files before it has finished checking them, and takes them back if a file
    // changes meanwhile.
    window.await(() -> !window.view.editorPanel().isBusy(), "the editor");
  }

  /// Gives every part of the window its size, as showing it would.
  static void layOut(HostWindow window) throws Exception {
    onEdt(() -> {
      window.view.setSize(1600, 1000);
      for (int pass = 0; pass < 2; pass++) layOut(window.view);
    });
  }

  private static void layOut(Container container) {
    container.doLayout();
    for (var child : container.getComponents())
      if (child instanceof Container nested) layOut(nested);
  }

  private static boolean written(Path folder, String name) throws IOException {
    return Files.exists(folder.resolve(name)) && Files.size(folder.resolve(name)) > 0;
  }

  static void select(HostWindow window, String element) throws Exception {
    onEdt(() -> window.view.selectElementForTest(window.element(element)));
  }

  /// The layers of both modules that the preview has.
  static List<String> layers(HostWindow window) throws Exception {
    return edt(() -> DrawnViews.layers(window.view.view3dPane()));
  }

  /// Waits for the preview to have exactly these layers.
  static void awaitLayers(HostWindow window, List<String> layers) throws Exception {
    window.await(
        () -> DrawnViews.layers(window.view.view3dPane()).equals(layers), "the layers " + layers);
  }

  static Viewport.Overlay layer(HostWindow window, String id) throws Exception {
    window.await(() -> DrawnViews.layer(window.view.view3dPane(), id) != null, "the layer " + id);
    return edt(() -> DrawnViews.layer(window.view.view3dPane(), id));
  }

  /// Breaks the checksum of an element's solved file, which its envelope ends with.
  static void damage(HostWindow window, String element) throws Exception {
    var file = window.assembly.resolve("data/solved/" + element + ".solved");
    byte[] bytes = Files.readAllBytes(file);
    bytes[bytes.length - 1] ^= 1;
    Files.write(file, bytes);
  }

  /// Waits for the sentence that says why a solve is not drawn to stand in the Inspector.
  static void awaitSentence(HostWindow window) throws Exception {
    window.await(() -> sentence(window.view) != null, "the sentence in the Inspector");
    layOut(window);
  }

  /// Whether the Inspector has the sentence, whether or not the Inspector is open.
  static boolean saysWhy(HostWindow window) throws Exception {
    return edt(() -> sentence(window.view) != null);
  }

  private static Component sentence(Component component) {
    if ("urban-infrastructure-solve-drawing".equals(component.getName()) && component.isVisible())
      return component;
    if (component instanceof Container container) {
      for (var child : container.getComponents()) {
        var found = sentence(child);
        if (found != null) return found;
      }
    }
    return null;
  }

  /// The words of the labels of a layer.
  static List<String> labels(Viewport.Overlay overlay) {
    var labels = new ArrayList<String>();
    for (var primitive : overlay.primitives()) {
      var parts = primitive instanceof Viewport.Pickable item ? item.parts() : List.of(primitive);
      for (var part : parts) {
        if (part instanceof Viewport.Label label) labels.add(label.text());
      }
    }
    return labels;
  }
}
