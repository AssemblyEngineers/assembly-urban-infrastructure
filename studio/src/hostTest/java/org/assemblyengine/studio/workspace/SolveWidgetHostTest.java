package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.action;
import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.awt.Component;
import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextArea;
import javax.swing.text.JTextComponent;
import org.assemblyengine.studio.ui.Buttons;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/// Studio's run widget on each kind of structure of the built module: what it says of the selected
/// one, and the module's solve that it starts.
@Timeout(240)
class SolveWidgetHostTest {
  @TempDir Path temporary;

  /// A structure of a kind, written into the site before it is opened. The wall stands along the
  /// terrace west of the gorge, and the tunnel and the conduit are deep under the high terrace.
  record Structure(String kind, String name, String block) {
    @Override
    public String toString() {
      return kind;
    }
  }

  static final Structure BRIDGE =
      new Structure(
          "bridge",
          "bridge_1",
          """
          bridge bridge_1 {
            path = [[2, -46, 25], [29, -46, 25]]
            width = 5
          }
          """);

  static final Structure WALL =
      new Structure(
          "wall",
          "wall_1",
          """
          wall wall_1 {
            path = [[4, -46, 23], [4, -46, 30]]
          }
          """);

  static final Structure TUNNEL =
      new Structure(
          "tunnel",
          "tunnel_1",
          """
          tunnel tunnel_1 {
            path = [[31, -58, 25], [21, -58, 25]]
            clear_width = 5
          }
          """);

  static final Structure CONDUIT =
      new Structure(
          "conduit",
          "conduit_1",
          """
          conduit conduit_1 {
            path = [[29, -58, 26], [19, -58, 26]]
          }
          """);

  static final Structure FIXTURES =
      new Structure(
          "fixtures",
          "fixtures_1",
          """
          fixtures fixtures_1 {
            path = [[2, -58, 27], [29, -58, 27]]
            every = 8
            part = lamp_single
          }
          """);

  /// A lock dug into the floor of the gorge, where the ground holds both its waters. The two water
  /// bodies come with it, since the site has no water at two levels for it to step between.
  static final Structure LOCK =
      new Structure(
          "lock",
          "lock_1",
          """
          water_body upper_water {
            shape = channel
            width = 3
            points = [[4, 0, 16], [8, 0, 16]]
            level = -58
            depth = 1
          }
          water_body lower_water {
            shape = channel
            width = 3
            points = [[19, 0, 16], [26, 0, 16]]
            level = -59
            depth = 1
          }
          lock lock_1 {
            path = [[9, 0, 16], [18, 0, 16]]
            upper = upper_water
            lower = lower_water
          }
          """);

  /// A culvert on the floor of the gorge, in a channel that the design digs with it.
  static final Structure CULVERT =
      new Structure(
          "culvert",
          "culvert_1",
          """
          water_body stream {
            shape = channel
            width = 3
            points = [[4, 0, 16], [26, 0, 16]]
            level = -58
            depth = 1
          }
          culvert culvert_1 {
            path = [[11, 0, 16], [18, 0, 16]]
            channel = stream
          }
          """);

  /// A weir dug into the floor of the gorge, as the lock is. The two water bodies come with it.
  static final Structure WEIR =
      new Structure(
          "weir",
          "weir_1",
          """
          water_body head_water {
            shape = channel
            width = 3
            points = [[4, 0, 16], [8, 0, 16]]
            level = -58
            depth = 1
          }
          water_body tail_water {
            shape = channel
            width = 3
            points = [[10, 0, 16], [26, 0, 16]]
            level = -59
            depth = 1
          }
          weir weir_1 {
            path = [[9, 0, 16], [15, 0, 16]]
            upper = head_water
            lower = tail_water
          }
          """);

  /// A tunnel that runs above the level ground, where nothing covers it.
  static final Structure BARE_TUNNEL =
      new Structure(
          "tunnel",
          "tunnel_1",
          """
          tunnel tunnel_1 {
            path = [[2, -46, 25], [12, -46, 25]]
            clear_width = 5
          }
          """);

  private static final String STOPPED_AT = "tunnel_1 has 0 blocks of ground over its lining";
  private static final String REMEDY = "Move the line deeper.";

  /// One for each kind that the module draws, which a kind added to the toolbar has to join.
  static Stream<Structure> kinds() {
    return Stream.of(BRIDGE, WALL, TUNNEL, CONDUIT, FIXTURES, LOCK, CULVERT, WEIR);
  }

  @Test
  void hasACaseForEveryKindThatTheModuleDraws() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      var tools =
          edt(() -> {
            var items = window.view.workspaceToolbar().extensionGroups().getLast().commands();
            var ids = items.stream().map(item -> item.id()).toList();
            return ids.subList(0, ids.indexOf(action("new-kit")));
          });

      assertEquals(kinds().map(structure -> action(structure.kind())).toList(), tools);
    }
  }

  @ParameterizedTest
  @MethodSource("kinds")
  void solvesTheSelectedStructureFromTheRunWidget(Structure structure) throws Exception {
    write(temporary, structure);
    try (var window = HostWindow.open(temporary)) {
      var name = structure.name();
      select(window, name);
      awaitOffered(window, name, "Needs solve");

      press(window);
      UrbanInfrastructureHostTest.startOfPreview(window);
      awaitWidget(
          window,
          "Solve " + window.element(name) + ". Solving. Wait for the current solve to finish.");

      accept(window, name);
      awaitOffered(window, name, "Solved");
    }
  }

  @Test
  void needsSolvingAfterAMemberIsEditedAndIsSolvedAgainAfterUndo() throws Exception {
    try (var window = HostWindow.open(temporary)) {
      window.press("bridge");
      draw(window, 25);
      select(window, "bridge_1");
      awaitOffered(window, "bridge_1", "Needs solve");
      press(window);
      accept(window, "bridge_1");
      awaitOffered(window, "bridge_1", "Solved");

      window.press("bridge");
      draw(window, 27);
      select(window, "bridge_1");
      awaitOffered(window, "bridge_1", "Needs solve");

      window.run("edit.undo-workspace-edit");
      window.await(() -> window.design("post.ae").contains(path(25)), "the path as it was");
      awaitOffered(window, "bridge_1", "Solved");
    }
  }

  @Test
  void keepsTheStandingOfASolveWithItsElement() throws Exception {
    write(temporary, BRIDGE, WALL);
    try (var window = HostWindow.open(temporary)) {
      select(window, "bridge_1");
      awaitOffered(window, "bridge_1", "Needs solve");
      press(window);
      UrbanInfrastructureHostTest.startOfPreview(window);

      select(window, "wall_1");
      awaitWidget(window, "Solve main.wall_1. Needs solve. Wait for the current solve to finish.");
      select(window, "bridge_1");
      awaitWidget(window, "Solve main.bridge_1. Solving. Wait for the current solve to finish.");
      select(window, "wall_1");
      accept(window, "bridge_1");

      awaitOffered(window, "wall_1", "Needs solve");
      select(window, "bridge_1");
      awaitOffered(window, "bridge_1", "Solved");
    }
  }

  @Test
  void solvesTheLastStructureAgainWithNothingSelected() throws Exception {
    write(temporary, WALL);
    try (var window = HostWindow.open(temporary)) {
      select(window, "wall_1");
      awaitOffered(window, "wall_1", "Needs solve");
      press(window);
      accept(window, "wall_1");
      awaitOffered(window, "wall_1", "Solved");

      select(window, null);
      awaitWidget(window, "Solve main.wall_1. Selects main.wall_1 and solves it.");
      window.run("solve.last-element");

      UrbanInfrastructureHostTest.startOfPreview(window);
      assertEquals(window.element("wall_1"), edt(() -> window.view.selectedElementForTest()));
      awaitWidget(window, "Solve main.wall_1. Solving. Wait for the current solve to finish.");
    }
  }

  /// The solve is pressed before Studio has read the edited structure again, and fails because the
  /// text changes once more while Studio saves it.
  @Test
  void saysThatASolvePressedRightAfterAnEditFailed() throws Exception {
    write(temporary, BRIDGE);
    try (var window = HostWindow.open(temporary)) {
      onEdt(() -> window.view.editorPanel().open(window.inWorld("widget.ae")));
      window.await(() -> window.design("widget.ae").contains("width = 5"), "the text");
      select(window, "bridge_1");
      awaitOffered(window, "bridge_1", "Needs solve");
      press(window);
      accept(window, "bridge_1");
      awaitOffered(window, "bridge_1", "Solved");

      // One turn, so that the module has not read the edit when the solve starts.
      onEdt(() -> {
        type(window, "width = 5", "width = 7");
        widget(window).doClick();
      });
      UrbanInfrastructureHostTest.startOfPreview(window);
      InspectorSections.await(window, InspectorSections.FACTS, "Needs solving.");
      window.await(
          () -> {
            if (!pressStart(window)) return false;
            type(window, "width = 7", "width = 9");
            return true;
          },
          "a started solve");

      awaitOffered(window, "bridge_1", "Solve failed");
      select(window, null);
      select(window, "bridge_1");
      awaitOffered(window, "bridge_1", "Solve failed");
    }
  }

  /// Replaces words of the open design text, as typing over them does. On the event thread.
  private static void type(HostWindow window, String words, String instead) {
    var area =
        HostWindow.all(
                window.view.editorPanel(),
                JTextComponent.class,
                text -> text.getText().contains(words))
            .getFirst();
    area.setSelectionStart(area.getText().indexOf(words));
    area.setSelectionEnd(area.getSelectionStart() + words.length());
    area.replaceSelection(instead);
  }

  /// Presses the start of the waiting preview while it can be pressed, and says whether the preview
  /// is gone. On the event thread.
  private static boolean pressStart(HostWindow window) {
    previews(window).stream()
        .flatMap(card ->
            HostWindow.all(
                card,
                AbstractButton.class,
                button -> "Solve".equals(button.getText()) && !Buttons.isBlocked(button))
                .stream())
        .findFirst()
        .ifPresent(AbstractButton::doClick);
    return previews(window).isEmpty();
  }

  private static List<JPanel> previews(HostWindow window) {
    return HostWindow.all(
        window.view,
        JPanel.class,
        panel -> panel.getClass().getSimpleName().equals("SolvePreviewCard"));
  }

  /// The widget has the standing and the way to the reason, which is Studio's message of the stop.
  @Test
  void saysThatASolveStoppedAndOpensItsReason() throws Exception {
    write(temporary, BARE_TUNNEL, WALL);
    try (var window = HostWindow.open(temporary)) {
      select(window, "tunnel_1");
      awaitOffered(window, "tunnel_1", "Needs solve");
      press(window);
      UrbanInfrastructureHostTest.startPreview(window);
      awaitOffered(window, "tunnel_1", "Solve stopped");
      select(window, "wall_1");
      awaitOffered(window, "wall_1", "Needs solve");
      select(window, "tunnel_1");
      awaitOffered(window, "tunnel_1", "Solve stopped");
      window.await(() -> window.shows(STOPPED_AT), "the reason of the stop");
      assertFalse(edt(() -> opened(window.view, REMEDY)));

      details(window);

      window.await(() -> opened(window.view, REMEDY), "the reason in the details of the stop");
      assertFalse(Files.exists(window.assembly.resolve("data/solved/tunnel_1.solved")));
    }
  }

  /// Whether the details of one of Studio's messages stand open with these words, wherever the dock
  /// has put the message.
  private static boolean opened(Component root, String words) {
    if (root instanceof JTextArea text
        && "designMessageRaw".equals(text.getName())
        && text.isVisible()
        && text.getText().contains(words)) return true;
    return root instanceof Container container
        && Stream.of(container.getComponents()).anyMatch(child -> opened(child, words));
  }

  /// Writes the structures into the world that the window will be opened on in `temporary`.
  static void write(Path temporary, Structure... structures) throws Exception {
    var design = new StringBuilder();
    for (var structure : structures) design.append(structure.block()).append('\n');
    Files.writeString(HostWindow.prepare(temporary).resolve("widget.ae"), design);
  }

  /// Draws the path of a bridge at this Z with the tool that is starting, and waits until the
  /// drawing is in the design.
  private static void draw(HostWindow window, int z) throws Exception {
    window.await(() -> window.view.toolsForTest().session().tool() != null, "the drawing tool");
    window.typePoint("2, -46, " + z);
    window.typePoint("29, -46, " + z);
    window.run("tools.commit");
    window.awaitDesign("post.ae", path(z));
  }

  private static String path(int z) {
    return "path = [[2, -46, " + z + "], [29, -46, " + z + "]]";
  }

  static void select(HostWindow window, String element) throws Exception {
    onEdt(() -> window.view.selectElementForTest(window.element(element)));
  }

  /// The button of the run widget, or null while the toolbar hides it. On the event thread.
  static AbstractButton widget(HostWindow window) {
    var found =
        HostWindow.all(
            window.view, AbstractButton.class, button -> "workspaceSolve".equals(button.getName()));
    return found.isEmpty() ? null : found.getFirst();
  }

  /// What the run widget is read out as: its command, the standing and any reason it is held back.
  private static String says(HostWindow window) {
    var button = widget(window);
    return button == null ? "" : button.getAccessibleContext().getAccessibleName();
  }

  static void awaitWidget(HostWindow window, String words) throws Exception {
    try {
      window.await(() -> words.equals(says(window)), "the run widget saying " + words);
    } catch (AssertionError failure) {
      throw new AssertionError(edt(() -> says(window)) + " " + failure.getMessage(), failure);
    }
  }

  /// Waits for the run widget to offer the module's own solve of the element with this standing.
  static void awaitOffered(HostWindow window, String element, String standing) throws Exception {
    awaitWidget(window, "Solve " + window.element(element) + ". " + standing);
    window.await(
        () ->
            widget(window).isEnabled()
                && action("solve").equals(widget(window).getClientProperty("studio.actionId")),
        "the module's solve on the run widget");
  }

  static void press(HostWindow window) throws Exception {
    onEdt(() -> widget(window).doClick());
  }

  static void accept(HostWindow window, String element) throws Exception {
    var solved = window.assembly.resolve("data/solved/" + element + ".solved");
    UrbanInfrastructureHostTest.startPreview(window);
    window.run("proposal.accept");
    window.await(() -> Files.exists(solved), "the accepted solution");
    window.await(() -> !window.view.editorPanel().isBusy(), "the editor");
  }

  /// Chooses Details from the run widget's options.
  private static void details(HostWindow window) throws Exception {
    var menus = new ArrayList<JPopupMenu>();
    onEdt(() -> window.view.workspaceToolbar().solvePopupDisplayForTest(menus::add));
    // One turn, since a refresh between two would close the menu.
    onEdt(() -> {
      window.view.run("solve.options");
      var items =
          List.of(menus.getLast().getComponents()).stream()
              .map(AbstractButton.class::cast)
              .toList();
      items.stream()
          .filter(item -> "Details".equals(item.getText()))
          .findFirst()
          .orElseThrow(
              () -> new AssertionError(items.stream().map(AbstractButton::getText).toList()))
          .doClick();
    });
  }
}
