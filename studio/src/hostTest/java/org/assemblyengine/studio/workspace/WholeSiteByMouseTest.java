package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.all;
import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import javax.swing.JLabel;
import org.assemblyengine.studio.artifacts.PlanCells;
import org.assemblyengine.studio.artifacts.PlanInspection;
import org.assemblyengine.studio.theme.Theme;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// One whole site made with the pointer alone, from ground that has only its kits, a road from the
/// fixtures and an empty design: each structure placed with its tool in the Top view, then solved,
/// reviewed, accepted and planned with the built Engine. Nothing is typed.
class WholeSiteByMouseTest {
  /// The design the tools write into.
  private static final String DESIGN = "copied.ae";

  /// Each structure of the site, placed with its tool in this order. The elements that the review
  /// and the plan have to hold are read from here, so a further structure is one entry. A weir is
  /// left out while the pinned Engine can fail to roll back a large plan over running water.
  private static final List<Placement> PLACEMENTS =
      List.of(
          new Placement("bridge_1", WholeSiteByMouseTest::placeBridge),
          new Placement("tunnel_1", WholeSiteByMouseTest::placeTunnel),
          new Placement("wall_1", drawn("wall", new long[][] {{36, 26}, {64, 26}})),
          // Lamps that pick the bridge name a parapet slot, which a bridge under this road lacks,
          // and the solve stops. They run along a path of their own instead.
          new Placement("fixtures_1", drawn("fixtures", new long[][] {{40, 38}, {60, 38}})),
          new Placement("culvert_1", drawn("culvert", new long[][] {{23, 26}, {23, 38}})),
          new Placement("earthwork_1", WholeSiteByMouseTest::placeEarthwork));

  private static final List<String> STRUCTURES =
      PLACEMENTS.stream().map(Placement::element).toList();

  /// What the solve reviews: the structures and the road's two elements.
  private static final List<String> SOLVED =
      Stream.concat(STRUCTURES.stream(), Stream.of("approach", "street")).sorted().toList();

  private interface Place {
    void in(HostWindow window, MouseSite mouse) throws Exception;
  }

  private record Placement(String element, Place place) {}

  @TempDir Path temporary;

  @Test
  void aSiteOfEveryStructureIsPlacedSolvedReviewedAndPlannedByMouse() throws Exception {
    try (var window = HostWindow.openBeside(temporary, Theme.LIGHT, "city")) {
      buildAndPlan(window, new MouseSite(window));
    }
  }

  /// Places, solves, accepts and plans the whole site in a window opened on its ground.
  static void buildAndPlan(HostWindow window, MouseSite mouse) throws Exception {
    mouse.press(mouse.labeled("Top"));
    mouse.write(DESIGN);
    for (var placement : PLACEMENTS) placement.place().in(window, mouse);
    solveAndAccept(window, mouse);
    mouse.createPlan();
    assertPlan(window.site);
  }

  /// A truss over the valley that carries the street, its type chosen in the Inspector.
  private static void placeBridge(HostWindow window, MouseSite mouse) throws Exception {
    placeCarrier(window, mouse, "bridge", 73, 102);
    mouse.press("view.inspector");
    mouse.addSetting("type");
    window.awaitDesign(DESIGN, "type = ");
    mouse.awaitReread();
    mouse.press(mouse.labeled("std_truss"));
    window.awaitDesign(DESIGN, "type = std_truss");
    mouse.press("view.site");
    mouse.write(DESIGN);
  }

  /// A tunnel through the ridge that carries the street.
  private static void placeTunnel(HostWindow window, MouseSite mouse) throws Exception {
    placeCarrier(window, mouse, "tunnel", 120, 184);
    mouse.write(DESIGN);
  }

  /// A structure that carries the street between two clicks along it.
  private static void placeCarrier(
      HostWindow window, MouseSite mouse, String tool, long from, long to) throws Exception {
    mouse.tool(tool);
    mouse.pick("road.ae", "street");
    mouse.awaitPrompt("Step 2 of 3");
    mouse.block(from, 4, 32);
    mouse.awaitPrompt("Step 3 of 3");
    mouse.block(to, 4, 32);
    window.awaitDesign(DESIGN, tool + " " + tool + "_1");
  }

  /// A structure drawn as a path: a click for each point, then the check mark.
  private static Place drawn(String tool, long[][] points) {
    return (window, mouse) -> {
      mouse.tool(tool);
      for (var point : points) mouse.block(point[0], 4, point[1]);
      mouse.press("tools.commit");
      window.awaitDesign(DESIGN, tool + " " + tool + "_1");
      mouse.write(DESIGN);
    };
  }

  /// A graded area on the flat ground east of the ridge, with a pond in it.
  private static void placeEarthwork(HostWindow window, MouseSite mouse) throws Exception {
    mouse.opening("extension.earthworks.action.grade-area");
    mouse.block(186, 4, 36);
    mouse.block(200, 4, 60);
    mouse.press("tools.commit");
    window.awaitDesign(DESIGN, "earthwork earthwork_1");
    // A water body joins the fits of the selected earthwork only once Earthworks has read it, and
    // one drawn before then is left out without a word. Solve is offered from that moment.
    window.await(
        () -> window.reason("extension.earthworks.action.solve") == null,
        "Earthworks to read the new earthwork");
    mouse.opening("extension.earthworks.action.water");
    mouse.block(189, 4, 40);
    mouse.block(197, 4, 40);
    mouse.block(197, 4, 52);
    mouse.block(189, 4, 52);
    mouse.press("tools.commit");
    window.awaitDesign(DESIGN, "water_body water_1", "fits = [water_1]");
  }

  private static void solveAndAccept(HostWindow window, MouseSite mouse) throws Exception {
    // The stale solve reads saved files, and the drawing tools leave theirs unsaved.
    mouse.menu("file.save-all");
    window.await(() -> !window.view.editorPanel().dirty(), "the design to be saved");
    mouse.offered(HostWindow.action("solve-stale"));
    mouse.startPreview();
    var heading = "Solves of " + SOLVED.size() + " elements";
    window.await(
        () -> !all(window.view, JLabel.class, f -> heading.equals(f.getText())).isEmpty(),
        "the review");
    assertEquals(SOLVED, reviewed(window));
    closeWhatHoldsAccept(window, mouse);
    mouse.press("proposal.accept");
    var solved = window.site.resolve("data/solved");
    window.await(
        () -> SOLVED.stream().allMatch(name -> Files.exists(solved.resolve(name + ".solved"))),
        "the solves of every element");
  }

  /// The elements the review lists, which it numbers in the order it solved them.
  private static List<String> reviewed(HostWindow window) throws Exception {
    return edt(() ->
        all(
                window.view,
                JLabel.class,
                label -> label.getText() != null && label.getText().matches("\\d+\\. \\w+"))
            .stream()
            .map(label -> label.getText().substring(label.getText().indexOf(' ') + 1))
            .sorted()
            .toList());
  }

  /// Studio accepts solves of saved files only once their design files are closed. It names the
  /// next one to close as the reason against Accept.
  private static void closeWhatHoldsAccept(HostWindow window, MouseSite mouse) throws Exception {
    for (int closed = 0; closed < 3; closed++) {
      var reason = edt(() -> window.reason("proposal.accept"));
      if (reason == null || !reason.startsWith("Close ")) return;
      mouse.closeTab(reason.substring("Close ".length(), reason.indexOf(" to accept")));
    }
  }

  private static void assertPlan(Path site) {
    var ids = PlanInspection.discover(site).planIds();
    assertEquals(1, ids.size(), "saved plans");
    var plan = PlanInspection.inspect(site, ids.getFirst());
    assertFalse(plan.manifest().blocking(), "the plan has a blocking finding");
    assertEquals(PlanCells.Status.AVAILABLE, plan.cells().status(), plan.cells().reason());
    var changed =
        plan.cells().tally().elements().stream()
            .filter(element -> element.added() + element.replaced() + element.removed() > 0)
            .map(PlanCells.ElementTally::element)
            .toList();
    for (var structure : STRUCTURES) {
      assertTrue(changed.contains(structure), () -> "no cells of " + structure + " in " + changed);
    }
  }
}
