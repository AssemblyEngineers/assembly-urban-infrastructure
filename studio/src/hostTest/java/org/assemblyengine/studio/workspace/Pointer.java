package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;

import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import javax.swing.JList;
import javax.swing.JTree;
import javax.swing.SwingUtilities;

/// The pointer over components that are painted off screen. An event goes to whatever component
/// lies under its pixel, as AWT would choose it, so a button that is covered or scrolled away takes
/// none.
final class Pointer {
  private final Container root;

  Pointer(Container root) {
    this.root = root;
  }

  /// Clicks the middle of a component.
  void click(Component component) throws Exception {
    click(component, edt(() -> component.getWidth() / 2), edt(() -> component.getHeight() / 2));
  }

  /// Clicks the middle of a component within this turn of the event thread, for a check that
  /// nothing may follow before its click. On the event thread.
  void clickInThisTurn(Component component) {
    send(component, component.getWidth() / 2, component.getHeight() / 2, true);
  }

  /// Clicks this pixel of a component, which has to be the one on top there.
  void click(Component component, int x, int y) throws Exception {
    click(component, x, y, true);
  }

  /// Lets the button go over this pixel. A list throws on a press where there is no screen, and one
  /// that chooses on release needs no more.
  void release(Component component, int x, int y) throws Exception {
    click(component, x, y, false);
  }

  private void click(Component component, int x, int y, boolean press) throws Exception {
    onEdt(() -> send(component, x, y, press));
  }

  private void send(Component component, int x, int y, boolean press) {
    Screenshots.layOut(root);
    var at = SwingUtilities.convertPoint(component, x, y, root);
    var target = under(at);
    if (!SwingUtilities.isDescendingFrom(target, component)) {
      throw new AssertionError(
          "The pixel " + at + " has " + target.getClass() + " on it, not " + component);
    }
    var local = SwingUtilities.convertPoint(root, at, target);
    send(target, MouseEvent.MOUSE_ENTERED, local, 0, 0);
    send(target, MouseEvent.MOUSE_MOVED, local, 0, 0);
    if (press) {
      send(target, MouseEvent.MOUSE_PRESSED, local, InputEvent.BUTTON1_DOWN_MASK, 1);
    }
    send(target, MouseEvent.MOUSE_RELEASED, local, 0, 1);
    send(target, MouseEvent.MOUSE_CLICKED, local, 0, 1);
  }

  /// Selects the tree row under the middle of the row's label. A tree throws on a press where there
  /// is no screen, so the row found at that pixel is selected as a press would select it.
  void select(JTree tree, int row) throws Exception {
    onEdt(() -> {
      Screenshots.layOut(root);
      tree.scrollRowToVisible(row);
      var bounds = tree.getRowBounds(row);
      int x = bounds.x + bounds.width / 2;
      int y = bounds.y + bounds.height / 2;
      var at = SwingUtilities.convertPoint(tree, x, y, root);
      if (under(at) != tree) {
        throw new AssertionError("The pixel " + at + " has " + under(at).getClass() + " on it");
      }
      tree.setSelectionRow(tree.getRowForLocation(x, y));
    });
  }

  /// Clicks a list row. A list throws on a press where there is no screen, so the row is selected
  /// as a press would select it and the button is let go over it.
  void choose(JList<?> list, int row) throws Exception {
    var bounds =
        edt(() -> {
          Screenshots.layOut(root);
          list.ensureIndexIsVisible(row);
          list.setSelectedIndex(row);
          return list.getCellBounds(row, row);
        });
    release(list, bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
  }

  /// Presses at one pixel of a component, drags along its row to another and lets go.
  void drag(Component component, int from, int y, int to) throws Exception {
    onEdt(() -> {
      int held = InputEvent.BUTTON1_DOWN_MASK;
      send(component, MouseEvent.MOUSE_PRESSED, new Point(from, y), held, 1);
      send(component, MouseEvent.MOUSE_DRAGGED, new Point(to, y), held, 1);
      send(component, MouseEvent.MOUSE_RELEASED, new Point(to, y), 0, 1);
    });
  }

  /// Turns the wheel by this many notches over a pixel of a component.
  void wheel(Component component, int x, int y, int notches) throws Exception {
    onEdt(() ->
        component.dispatchEvent(
            new MouseWheelEvent(
                component,
                MouseEvent.MOUSE_WHEEL,
                System.currentTimeMillis(),
                0,
                x,
                y,
                0,
                false,
                MouseWheelEvent.WHEEL_UNIT_SCROLL,
                1,
                notches)));
  }

  private Component under(Point at) {
    Component found = SwingUtilities.getDeepestComponentAt(root, at.x, at.y);
    while (found != root
        && found.getMouseListeners().length == 0
        && found.getMouseMotionListeners().length == 0) {
      found = found.getParent();
    }
    return found;
  }

  private static void send(Component target, int kind, Point at, int held, int clicks) {
    int button = clicks == 0 ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1;
    // A window that is not shown has no place on the screen, and a scrub measures its drag there,
    // so the pixel of the component stands for the pixel of the screen.
    target.dispatchEvent(
        new MouseEvent(
            target,
            kind,
            System.currentTimeMillis(),
            held,
            at.x,
            at.y,
            at.x,
            at.y,
            clicks,
            false,
            button));
  }
}
