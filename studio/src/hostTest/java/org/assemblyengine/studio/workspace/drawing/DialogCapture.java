package org.assemblyengine.studio.workspace.drawing;

import java.util.function.Consumer;
import javax.swing.JComponent;

/// Takes the drawing panel's dialogs, which a run without a display cannot show as windows.
public final class DialogCapture {
  private DialogCapture() {}

  public static void present(ToolPanel panel, Consumer<JComponent> shown) {
    panel.presentDialogs((dialog, title, modal) -> shown.accept(dialog));
  }
}
