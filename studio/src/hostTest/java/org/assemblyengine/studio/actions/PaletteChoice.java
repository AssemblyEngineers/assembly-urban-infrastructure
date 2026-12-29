package org.assemblyengine.studio.actions;

import java.awt.event.ActionEvent;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.KeyStroke;

/// The keyboard's way to an action: words typed into the command palette, then Enter.
public final class PaletteChoice {
  private PaletteChoice() {}

  /// The palette as it opens, with nothing typed, and its list with the row of one action.
  public record Listed(JComponent palette, JList<?> list, int row) {}

  /// The palette for a pointer to choose from. A window test cannot make the dialog it opens in.
  public static Listed listed(ActionContext context, String id) {
    var picker = CommandPalette.createPicker(context);
    var list = picker.results();
    for (int i = 0; i < list.getModel().getSize(); i++) {
      if (list.getModel().getElementAt(i).id().equals(id)) return new Listed(picker, list, i);
    }
    throw new AssertionError("The palette lists no " + id);
  }

  /// Types `words`, selects the entry of `id` among what they match and presses Enter.
  public static void choose(ActionContext context, String words, String id) {
    var picker = CommandPalette.createPicker(context);
    var search = picker.search();
    search.setText(words);
    var list = picker.results();
    for (int i = 0; i < list.getModel().getSize(); i++) {
      if (!list.getModel().getElementAt(i).id().equals(id)) continue;
      list.setSelectedIndex(i);
      Object binding = search.getInputMap().get(KeyStroke.getKeyStroke("ENTER"));
      search
          .getActionMap()
          .get(binding)
          .actionPerformed(new ActionEvent(search, ActionEvent.ACTION_PERFORMED, "ENTER"));
      return;
    }
    throw new AssertionError("The palette has no " + id + " for " + words);
  }
}
