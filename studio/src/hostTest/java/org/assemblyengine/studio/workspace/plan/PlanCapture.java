package org.assemblyengine.studio.workspace.plan;

import java.util.function.Consumer;
import javax.swing.JComponent;

/// Takes the Create plan form, which a run without a display cannot show as a window.
public final class PlanCapture {
  private PlanCapture() {}

  public static void present(PlanForm form, Consumer<JComponent> shown) {
    form.panelForTest(root -> {
      var panel = new PlanGenerationPanel(root, () -> {});
      shown.accept(panel);
      return panel;
    });
  }
}
