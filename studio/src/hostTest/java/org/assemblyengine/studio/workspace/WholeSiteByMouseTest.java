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
  /// and the plan have to hold are read from here, so a further structure is one entry.
  private static final List<Placement> PLACEMENTS =
      List.of(
          new Placement("bridge_1", WholeSiteByMouseTest::placeBridge),
          new Placement("tunnel_1", WholeSiteByMouseTest::placeTunnel),
          new Placement("wall_1", drawn("wall", new long[][] {{36, 26}, {64, 26}})),
          // Lamps can pick a bridge only once it is solved, for its slots, and nothing is while the
          // site is placed. They run along a path of their own instead.
          new Placement("fixtures_1", drawn("fixtures", new long[][] {{40, 38}, {60, 38}})),
          new Placement("culvert_1", drawn("culvert", new long[][] {{23, 26}, {23, 38}})),
          new Placement("earthwork_1", WholeSiteByMouseTest::placeEarthwork),
          new Placement("weir_1", WholeSiteByMouseTest::placeWeir));

  private static final List<String> STRUCTURES =
      PLACEMENTS.stream().map(Placement::element).toList();

  /// What the solve reviews: the structures, the road's two elements and the earthwork that digs
  /// the weir's channels.
  private static final List<String> SOLVED =
      Stream.concat(STRUCTURES.stream(), Stream.of("approach", "street", "earthwork_2"))
          .sorted()
          .toList();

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
    gradeArea(window, mouse, "earthwork_1", new long[][] {{186, 36}, {200, 60}});
    mouse.opening("extension.earthworks.action.water");
    mouse.block(189, 4, 40);
    mouse.block(197, 4, 40);
    mouse.block(197, 4, 52);
    mouse.block(189, 4, 52);
    mouse.press("tools.commit");
    window.awaitDesign(DESIGN, "water_body water_1", "fits = [water_1]");
  }

  private static void placeWeir(HostWindow window, MouseSite mouse) throws Exception {
    // The basin lies lower than the ground round it, and a click places at the layer's level.
    mouse.layer(0);
    gradeArea(window, mouse, "earthwork_2", new long[][] {{44, 44}, {68, 52}});
    mouse.layer(1);
    channel(window, mouse, "water_2", 48, 55, "fits = [water_2]");
    // The first channel is selected now, and the tool would redraw it.
    mouse.select(DESIGN, "earthwork_2");
    awaitEarthwork(window);
    mouse.layer(-2);
    // Two blocks short of the first, so the channels share no bank and the earthwork solves
    // without fitting the weir.
    channel(window, mouse, "water_3", 66, 58, "fits = [water_2, water_3]");
    mouse.tool("weir");
    mouse.layer(1);
    mouse.block(56, 1, 48);
    mouse.layer(-2);
    mouse.block(60, -2, 48);
    mouse.press("tools.commit");
    window.awaitDesign(DESIGN, "weir weir_1");
    mouse.write(DESIGN);
    mouse.select(DESIGN, "earthwork_2");
    mouse.press("view.inspector");
    // The banks between the two channels cannot meet at the default slope.
    easeSlope(window, mouse, "cut_slope", "Cut slope");
    easeSlope(window, mouse, "fill_slope", "Fill slope");
    mouse.press("view.site");
    mouse.select(DESIGN, "weir_1");
    mouse.press("view.inspector");
    refer(window, mouse, "upper", "water_2");
    refer(window, mouse, "lower", "water_3");
    mouse.layer(4);
    mouse.press("view.site");
    mouse.write(DESIGN);
  }

  private static void gradeArea(HostWindow window, MouseSite mouse, String name, long[][] corners)
      throws Exception {
    mouse.opening("extension.earthworks.action.grade-area");
    for (var corner : corners) mouse.block(corner[0], 4, corner[1]);
    mouse.press("tools.commit");
    window.awaitDesign(DESIGN, "earthwork " + name);
    awaitEarthwork(window);
  }

  /// A water body joins the fits of the selected earthwork only once Earthworks has read it, and
  /// one drawn before then is left out without a word. Solve is offered from that moment.
  private static void awaitEarthwork(HostWindow window) throws Exception {
    window.await(
        () -> window.reason("extension.earthworks.action.solve") == null,
        "Earthworks to read the selected earthwork");
  }

  /// A channel along the basin, which joins the fits of the selected earthwork.
  private static void channel(
      HostWindow window, MouseSite mouse, String name, long from, long to, String fits)
      throws Exception {
    // The channel tool has no toolbar button.
    mouse.paletteTool("extension.earthworks.action.water-channel");
    mouse.block(from, 4, 48);
    mouse.block(to, 4, 48);
    mouse.press("tools.commit");
    window.awaitDesign(DESIGN, "water_body " + name, fits);
  }

  private static void refer(HostWindow window, MouseSite mouse, String member, String element)
      throws Exception {
    mouse.addSetting(member);
    mouse.addElement(member, element);
    window.awaitDesign(DESIGN, member + " = " + element);
    mouse.awaitReread();
  }

  private static void easeSlope(HostWindow window, MouseSite mouse, String member, String label)
      throws Exception {
    mouse.addSetting(member);
    window.awaitDesign(DESIGN, member + " = ");
    mouse.awaitReread();
    mouse.scrub(label, 5);
    window.awaitDesign(DESIGN, member + " = 2");
    mouse.awaitReread();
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
