package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.all;
import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.BorderLayout;
import java.awt.Container;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTabbedPane;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicSliderUI;
import org.assemblyengine.studio.actions.MenuBars;
import org.assemblyengine.studio.actions.PaletteChoice;
import org.assemblyengine.studio.schematic.SchematicView;
import org.assemblyengine.studio.theme.StudioTheme;
import org.assemblyengine.studio.ui.Buttons;
import org.assemblyengine.studio.ui.kit.ReferenceList;
import org.assemblyengine.studio.workspace.inspector.ElementInspector;
import org.assemblyengine.studio.workspace.plan.PlanCapture;
import org.assemblyengine.studio.workspace.plan.PlanForm;

/// A window worked with the pointer alone: tool buttons, clicks on blocks in the Top view, rows of
/// the Site tree and the buttons of the prompt under the view.
final class MouseSite {
  private final HostWindow window;
  final Pointer pointer;

  MouseSite(HostWindow window) {
    this.window = window;
    pointer = new Pointer(window.view);
  }

  /// The button that runs the command of this id, once it can be pressed.
  AbstractButton command(String actionId) throws Exception {
    return button("a button for " + actionId, runs(actionId));
  }

  private static Predicate<AbstractButton> runs(String actionId) {
    return found -> actionId.equals(found.getClientProperty("studio.actionId"));
  }

  /// The button that says these words, once it can be pressed.
  AbstractButton labeled(String words) throws Exception {
    return button("the button " + words, found -> words.equals(found.getText()));
  }

  /// The button of this component name, once it can be pressed.
  AbstractButton named(String name) throws Exception {
    return button("the button " + name, found -> name.equals(found.getName()));
  }

  private AbstractButton button(String what, Predicate<AbstractButton> wanted) throws Exception {
    var ready = ready(wanted);
    var found = new ArrayList<AbstractButton>();
    // Taken in the turn that sees it, since Studio puts its toolbars together anew between turns.
    window.await(() -> found.addAll(buttons(ready)), what);
    return found.getFirst();
  }

  private static Predicate<AbstractButton> ready(Predicate<AbstractButton> wanted) {
    return found -> wanted.test(found) && Buttons.acts(found) && found.getWidth() > 0;
  }

  private List<AbstractButton> buttons(Predicate<AbstractButton> wanted) {
    Screenshots.layOut(window.view);
    return all(window.view, AbstractButton.class, wanted);
  }

  /// Clicks the close mark on a design file's tab. The mark is painted, so the click goes to the
  /// strip that carries it, over the pixel of the mark.
  void closeTab(String file) throws Exception {
    var name = "Close " + file;
    Predicate<JComponent> marked =
        found ->
            "closeDesignFile".equals(found.getName())
                && name.equals(found.getAccessibleContext().getAccessibleName());
    var mark =
        edt(() -> {
          Screenshots.layOut(window.view);
          return all(window.view, JComponent.class, marked).getFirst();
        });
    var tabs = edt(() -> SwingUtilities.getAncestorOfClass(JTabbedPane.class, mark));
    var at =
        edt(() ->
            SwingUtilities.convertPoint(mark, mark.getWidth() / 2, mark.getHeight() / 2, tabs));
    pointer.click(tabs, at.x, at.y);
    window.await(() -> all(window.view, JComponent.class, marked).isEmpty(), name + " to close");
  }

  /// Presses a tool of this module in the view's toolbar.
  void tool(String id) throws Exception {
    opening(HostWindow.action(id));
  }

  /// Presses a tool's button, of any module, and waits until the tool takes a click.
  void opening(String actionId) throws Exception {
    offered(actionId);
    awaitTool(actionId);
  }

  /// Chooses a tool that has no toolbar button in the command palette, and waits until it takes a
  /// click.
  void paletteTool(String actionId) throws Exception {
    choose(actionId);
    awaitTool(actionId);
  }

  private void awaitTool(String actionId) throws Exception {
    window.await(
        () -> {
          var session = window.view.toolsForTest().session();
          return session.tool() != null && !session.busy() && !window.view.editorPanel().isBusy();
        },
        actionId + " to take a click");
  }

  /// Presses the button that a module puts in a toolbar or a header, once it is offered. As in
  /// [HostWindow#press], the check and the click are one turn of the event thread.
  void offered(String actionId) throws Exception {
    var name = "extension-action-" + actionId;
    Predicate<AbstractButton> named = found -> name.equals(found.getName());
    button("the button of " + actionId, named);
    window.await(() -> clickOffered(actionId, ready(named)), actionId + " to be offered");
  }

  private boolean clickOffered(String actionId, Predicate<AbstractButton> wanted) {
    var found = buttons(wanted);
    if (found.isEmpty() || window.reason(actionId) != null) return false;
    pointer.clickInThisTurn(found.getFirst());
    return true;
  }

  /// Presses Solve on the preview until the preview is gone. A design that was checked again since
  /// the preview opened answers the first press by showing what changed.
  void startPreview() throws Exception {
    window.await(() -> !solveButtons().isEmpty(), "a solve preview");
    for (int press = 0; press < 10; press++) {
      var found = edt(this::solveButtons);
      if (found.isEmpty()) return;
      pointer.click(found.getFirst());
      window.await(
          () -> previewCards().isEmpty() || !solveButtons().isEmpty(), "the preview to answer");
    }
    throw new AssertionError("The preview does not start its solve");
  }

  private List<AbstractButton> solveButtons() {
    Screenshots.layOut(window.view);
    return previewCards().stream()
        .flatMap(card ->
            all(
                card,
                AbstractButton.class,
                found -> "Solve".equals(found.getText()) && !Buttons.isBlocked(found))
                .stream())
        .toList();
  }

  private List<JPanel> previewCards() {
    return all(
        window.view,
        JPanel.class,
        panel -> panel.getClass().getSimpleName().equals("SolvePreviewCard"));
  }

  /// Presses the button that runs the command of this id, in the turn that finds it ready.
  void press(String actionId) throws Exception {
    var ready = ready(runs(actionId));
    window.await(
        () -> {
          var found = buttons(ready);
          if (found.isEmpty()) return false;
          pointer.clickInThisTurn(found.getFirst());
          return true;
        },
        "a button for " + actionId);
  }

  /// Presses a button that was looked up.
  void press(AbstractButton button) throws Exception {
    // A button far down the Inspector has to be scrolled to first.
    reveal(button);
    pointer.click(button);
  }

  SchematicView top() throws Exception {
    return edt(() -> all(window.view, SchematicView.class, view -> true)).getFirst();
  }

  /// Clicks the block where the Top view draws it.
  void block(long x, long y, long z) throws Exception {
    var top = top();
    var at =
        edt(() -> {
          Screenshots.layOut(window.view);
          return top.placementPixel(x, y, z);
        });
    pointer.click(top, (int) at[0], (int) at[1]);
  }

  /// Waits until the prompt under the view has a label that says these words.
  void awaitPrompt(String words) throws Exception {
    window.await(
        () ->
            !all(window.view, JLabel.class, f -> words.equals(f.getText()) && f.isVisible())
                .isEmpty(),
        "the prompt to say " + words);
  }

  /// Selects a design file's row, which opens it for the next tool to write into, and waits until
  /// the editor has read it. Studio 0.6.0 drops a tool that is pressed before then.
  void write(String file) throws Exception {
    select(file, file);
    var editor = window.view.editorPanel();
    window.await(
        () ->
            !editor.isBusy()
                && window.inWorld(file).equals(editor.currentFile())
                && editor.currentText() != null,
        file + " to be open");
  }

  /// Selects an element's row in the Site tree, opening its design file's row first.
  void select(String file, String element) throws Exception {
    var tree = edt(() -> all(window.view, JTree.class, found -> found.getWidth() > 0)).getFirst();
    window.await(() -> row(tree, file) >= 0, "the Site row of " + file);
    // A file's row has its own name, and an element's row has its name in the world.
    var name = element.equals(file) ? file : window.element(element);
    // The row of a new element can come late, and the arrow of an open file would close it.
    if (edt(() -> row(tree, name) < 0 && !tree.isExpanded(row(tree, file)))) {
      var bounds = edt(() -> tree.getRowBounds(row(tree, file)));
      pointer.click(tree, bounds.x - 8, bounds.y + bounds.height / 2);
    }
    window.await(() -> row(tree, name) >= 0, "the Site row of " + name);
    pointer.select(tree, edt(() -> row(tree, name)));
  }

  private static int row(JTree tree, String words) {
    for (int row = 0; row < tree.getRowCount(); row++) {
      if (words.equals(tree.getPathForRow(row).getLastPathComponent().toString())) return row;
    }
    return -1;
  }

  /// Chooses an action that has no button or menu of its own: the command palette lists it. The
  /// list is scrolled with the wheel and clicked. The palette itself opens in a dialog, which a
  /// test without a screen cannot make, so it is taken as built rather than opened.
  private void choose(String actionId) throws Exception {
    window.await(() -> window.reason(actionId) == null, actionId + " to be offered");
    var listed = edt(() -> PaletteChoice.listed(window.view, actionId));
    var holder =
        edt(() -> {
          var panel = new JPanel(new BorderLayout());
          panel.add(listed.palette());
          panel.setSize(panel.getPreferredSize());
          Screenshots.layOut(panel);
          return panel;
        });
    var list = listed.list();
    var scroll =
        edt(() -> (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, list));
    var inside = new Pointer(holder);
    for (int turn = 0; turn < 1_000; turn++) {
      Rectangle row = edt(() -> list.getCellBounds(listed.row(), listed.row()));
      Rectangle seen = edt(list::getVisibleRect);
      if (seen.contains(row)) {
        inside.release(list, row.x + 20, row.y + row.height / 2);
        return;
      }
      inside.wheel(scroll, 10, 10, row.y > seen.y ? 1 : -1);
      onEdt(() -> Screenshots.layOut(holder));
    }
    throw new AssertionError("The wheel does not bring the palette to " + actionId);
  }

  /// Chooses a command in the menu bar. A menu opens in a popup, which a test without a screen
  /// cannot show, so it is taken as built and its item clicked.
  void menu(String actionId) throws Exception {
    var popup =
        edt(() -> {
          var bar = MenuBars.build(window.view);
          for (int index = 0; index < bar.getMenuCount(); index++) {
            var menu = bar.getMenu(index).getPopupMenu();
            if (item(menu, actionId) != null) {
              menu.setSize(menu.getPreferredSize());
              Screenshots.layOut(menu);
              return menu;
            }
          }
          throw new AssertionError("No menu has " + actionId);
        });
    window.await(() -> window.reason(actionId) == null, actionId + " to be offered");
    new Pointer(popup).click(edt(() -> item(popup, actionId)));
  }

  /// A closed popup is not visible, so its items are read from it rather than searched for.
  private static AbstractButton item(Container menu, String actionId) {
    for (var child : menu.getComponents()) {
      if (child instanceof AbstractButton found
          && actionId.equals(found.getClientProperty("studio.actionId"))) return found;
    }
    return null;
  }

  /// Adds an optional setting of the selected element in the Inspector: the link, then its row in
  /// the list that the link opens.
  void addSetting(String member) throws Exception {
    press(labeled("Add setting"));
    window.await(() -> !lists().isEmpty(), "the list of settings");
    var list = edt(() -> lists().getFirst());
    var cell =
        edt(() -> {
          var model = list.getModel();
          for (int i = 0; i < model.getSize(); i++) {
            var row = model.getElementAt(i);
            var name = row.getClass().getMethod("name");
            name.setAccessible(true);
            if (member.equals(name.invoke(row))) {
              list.ensureIndexIsVisible(i);
              return list.getCellBounds(i, i);
            }
          }
          throw new AssertionError("No setting " + member);
        });
    pointer.release(list, cell.x + 20, cell.y + cell.height / 2);
  }

  /// Adds an element to a setting of the Inspector from the list that "Add element" opens. The
  /// popup cannot open in a window that is not shown, so the test has the control build it and
  /// clicks its row. "Pick from view" cannot name a water body, which has no cells of its own.
  void addElement(String member, String element) throws Exception {
    Predicate<ReferenceList> named = found -> ("field-" + member).equals(found.getName());
    window.await(
        () -> {
          Screenshots.layOut(window.view);
          return !all(window.view, ReferenceList.class, named).isEmpty();
        },
        "the setting " + member);
    var popup =
        edt(() -> {
          var create = ReferenceList.class.getDeclaredMethod("createSearchPopup");
          create.setAccessible(true);
          var built =
              (JPopupMenu) create.invoke(all(window.view, ReferenceList.class, named).getFirst());
          built.setSize(built.getPreferredSize());
          Screenshots.layOut(built);
          return built;
        });
    // A closed popup is not visible, so the search starts at its content.
    var choices = edt(() -> all(popup.getComponent(0), JList.class, found -> true).getFirst());
    var cell =
        edt(() -> {
          var model = choices.getModel();
          for (int i = 0; i < model.getSize(); i++) {
            var row = (ReferenceList.Reference) model.getElementAt(i);
            if (window.element(element).equals(row.name())) {
              // The press would select the row, and a list throws on a press without a screen.
              choices.setSelectedIndex(i);
              choices.ensureIndexIsVisible(i);
              return choices.getCellBounds(i, i);
            }
          }
          var offered = new ArrayList<String>();
          for (int i = 0; i < model.getSize(); i++) {
            offered.add(((ReferenceList.Reference) model.getElementAt(i)).name());
          }
          throw new AssertionError(
              "The list of " + member + " does not offer " + element + ": " + offered);
        });
    new Pointer(popup).release(choices, cell.x + 20, cell.y + cell.height / 2);
  }

  /// Drags the Top view's layer slider, which sets the level of what the next click places.
  void layer(int y) throws Exception {
    var slider =
        edt(
                () -> {
                  Screenshots.layOut(window.view);
                  return all(
                      window.view,
                      JSlider.class,
                      found -> "previewCutSlider".equals(found.getName()));
                })
            .getFirst();
    int[] ends =
        edt(() -> {
          var ui = (BasicSliderUI) slider.getUI();
          return IntStream.of(slider.getValue(), y)
              .map(value ->
                  (int)
                      IntStream.range(0, slider.getWidth())
                          .filter(x -> ui.valueForXPosition(x) == value)
                          .average()
                          .orElseThrow())
              .toArray();
        });
    pointer.drag(slider, ends[0], edt(() -> slider.getHeight() / 2), ends[1]);
    assertEquals(y, edt(slider::getValue), "the layer");
  }

  /// Drags the label of a number setting to the right, which raises its value by one for each step
  /// of the drag.
  void scrub(String label, int steps) throws Exception {
    Predicate<JLabel> wanted = found -> label.equals(found.getText()) && found.getWidth() > 0;
    window.await(
        () -> {
          Screenshots.layOut(window.view);
          return !all(window.view, JLabel.class, wanted).isEmpty();
        },
        "the label " + label);
    var handle = edt(() -> all(window.view, JLabel.class, wanted).getFirst());
    reveal(handle);
    int end = edt(() -> 1 + steps * StudioTheme.px("scrub-step"));
    pointer.drag(handle, 1, edt(() -> handle.getHeight() / 2), end);
  }

  /// Scrolls the Inspector until a component of it can be reached.
  private void reveal(JComponent component) throws Exception {
    onEdt(() -> {
      Screenshots.layOut(window.view);
      component.scrollRectToVisible(new Rectangle(component.getSize()));
    });
  }

  /// Waits until the Inspector has read the design again after it added a setting. A choice pressed
  /// before then is refused with "Type wasn’t updated because the design changed", and stays
  /// highlighted although the design keeps the old value. That is a fault of Studio (ASS-326), and
  /// this wait goes when it does. Nothing that the window offers says when that reading has ended,
  /// so this asks the Inspector itself.
  void awaitReread() throws Exception {
    window.await(this::inspectorIsCurrent, "the Inspector to read the design again");
  }

  private boolean inspectorIsCurrent() {
    try {
      var inspector =
          all(window.view, ElementInspector.class, found -> found.getWidth() > 0).getFirst();
      var publication = call(field(inspector, "formState"), "publication");
      return publication != null
          && (boolean) call(inspector, "editable", call(publication, "source"))
          && !(boolean) call(field(inspector, "lsp"), "checkingDesign");
    } catch (ReflectiveOperationException failure) {
      throw new AssertionError(failure);
    }
  }

  private static Object field(Object owner, String name) throws ReflectiveOperationException {
    var field = owner.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.get(owner);
  }

  /// Calls the method of this name that takes as many arguments, however it is declared.
  private static Object call(Object owner, String name, Object... arguments)
      throws ReflectiveOperationException {
    for (var method : owner.getClass().getDeclaredMethods()) {
      if (method.getName().equals(name) && method.getParameterCount() == arguments.length) {
        method.setAccessible(true);
        return method.invoke(owner, arguments);
      }
    }
    throw new NoSuchMethodException(owner.getClass() + "." + name);
  }

  private List<JList<?>> lists() {
    Screenshots.layOut(window.view);
    return all(window.view, JList.class, list -> list.getWidth() > 0).stream()
        .<JList<?>>map(list -> list)
        .toList();
  }

  /// Presses Create plan in the window and then in its form, which a test without a screen takes as
  /// built rather than as a dialog. Returns once the saved plan is shown.
  void createPlan() throws Exception {
    var form = edt(this::planForm);
    onEdt(() -> {
      window.dialogs.clear();
      PlanCapture.present(form, window.world, window.dialogs::add);
    });
    press("plan.again");
    window.await(() -> !window.dialogs.isEmpty(), "the Create plan form");
    var panel = edt(() -> window.dialogs.getLast());
    Predicate<AbstractButton> create =
        found -> "Create plan".equals(found.getText()) && found.isEnabled();
    window.await(
        () -> {
          panel.setSize(panel.getPreferredSize());
          Screenshots.layOut(panel);
          return !all(panel, AbstractButton.class, create).isEmpty();
        },
        "the form to be ready");
    new Pointer(panel).click(edt(() -> all(panel, AbstractButton.class, create).getFirst()));
    window.await(
        () ->
            !all(
                    window.view,
                    JLabel.class,
                    label -> label.getText() != null && label.getText().startsWith("Plan p-"))
                .isEmpty(),
        "the saved plan");
  }

  /// Only the window holds its forms, so the plan form is read out of it.
  private PlanForm planForm() throws ReflectiveOperationException {
    var field = WorkspaceView.class.getDeclaredField("forms");
    field.setAccessible(true);
    var forms = field.get(window.view);
    var plan = forms.getClass().getDeclaredMethod("plan");
    plan.setAccessible(true);
    return (PlanForm) plan.invoke(forms);
  }

  /// Picks one element for the open tool from the Site tree.
  void pick(String file, String element) throws Exception {
    choose("tools.pick");
    select(file, element);
    window.await(
        () -> window.reason("tools.pick-selected") == null, element + " to be taken by the pick");
    press("tools.pick-selected");
    window.await(() -> picked(element), element + " in the list of picked elements");
    press(labeled("Preview selection"));
  }

  private boolean picked(String element) {
    return !all(
            window.view,
            JList.class,
            list -> {
              var model = list.getModel();
              for (int i = 0; i < model.getSize(); i++) {
                if (window.element(element).equals(model.getElementAt(i))) return true;
              }
              return false;
            })
        .isEmpty();
  }
}
