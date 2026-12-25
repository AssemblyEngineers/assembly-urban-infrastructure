package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;

import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JTextArea;
import org.assemblyengine.studio.ui.kit.PicturePicker;

/// What the module's section of Studio's Inspector shows, whether or not the Inspector is open.
final class InspectorSections {
  static final String FACTS = DrawnSite.UI + "structure-facts";

  private InspectorSections() {}

  /// Studio's Inspector, which the workspace does not give out.
  static JComponent inspector(HostWindow window) throws Exception {
    return edt(() -> (JComponent) field(window.view, "inspector"));
  }

  private static Object field(Object owner, String name) throws ReflectiveOperationException {
    var field = owner.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.get(owner);
  }

  /// On the event thread. The wrapper Studio puts around a section, or null.
  private static JComponent section(HostWindow window, String id) {
    try {
      var sections = field(field(field(window.view, "inspector"), "sections"), "sections");
      return (JComponent) ((Map<?, ?>) sections).get(id);
    } catch (ReflectiveOperationException failed) {
      throw new AssertionError(failed);
    }
  }

  /// The sentences and buttons of a section, in order, or nothing while it is hidden. On the event
  /// thread.
  private static List<String> read(HostWindow window, String id) {
    var found = new ArrayList<String>();
    var section = section(window, id);
    if (section != null && section.isVisible()) collect(section, found);
    return found;
  }

  private static void collect(Component component, List<String> found) {
    if (!component.isVisible()) return;
    if (component instanceof JTextArea text) {
      found.add(text.getText());
    } else if (component instanceof AbstractButton button) {
      found.add("[" + button.getText() + "]");
    } else if (component instanceof Container container) {
      for (var child : container.getComponents()) collect(child, found);
    }
  }

  static List<String> shown(HostWindow window, String id) throws Exception {
    return edt(() -> read(window, id));
  }

  /// The first line of the section, which says whether the structure needs solving, and the button
  /// beside it.
  static List<String> state(HostWindow window) throws Exception {
    var shown = shown(window, FACTS);
    int lines = shown.size() > 1 && shown.get(1).equals("[Solve]") ? 2 : Math.min(1, shown.size());
    return shown.subList(0, lines);
  }

  /// Waits until some sentence of a section starts with these words.
  static void await(HostWindow window, String id, String start) throws Exception {
    try {
      window.await(
          () -> read(window, id).stream().anyMatch(line -> line.startsWith(start)),
          "\"" + start + "\" in " + id);
    } catch (AssertionError missing) {
      throw new AssertionError(shown(window, id) + " " + missing.getMessage(), missing);
    }
  }

  /// Presses the button of a section that a screen reader calls by these words.
  static void press(HostWindow window, String id, String name) throws Exception {
    onEdt(() ->
        HostWindow.all(
                section(window, id),
                AbstractButton.class,
                button -> button.getAccessibleContext().getAccessibleName().startsWith(name))
            .getFirst()
            .doClick(0));
  }

  /// The tiles that Studio's form has for the setting `type`.
  static PicturePicker types(HostWindow window) throws Exception {
    window.await(() -> picker(window) != null, "the tiles of the types");
    return edt(() -> picker(window));
  }

  private static PicturePicker picker(HostWindow window) {
    try {
      var found =
          HostWindow.all(
              (JComponent) field(window.view, "inspector"), PicturePicker.class, _ -> true);
      return found.isEmpty() ? null : found.getFirst();
    } catch (ReflectiveOperationException failed) {
      throw new AssertionError(failed);
    }
  }
}
