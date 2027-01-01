package org.assemblyengine.studio.workspace.plan;

import java.util.function.Consumer;
import javax.swing.JComponent;
import org.assemblyengine.studio.artifacts.WorldInspection;
import org.assemblyengine.studio.workspace.site.SiteScope;

/// Takes the Create plan form, which a run without a display cannot show as a window.
public final class PlanCapture {
  private PlanCapture() {}

  public static void present(
      PlanForm form, WorldInspection.World world, Consumer<JComponent> shown) {
    form.panelForTest(root -> {
      var panel = new PlanGenerationPanel(new SiteScope(root, world), () -> {});
      shown.accept(panel);
      return panel;
    });
  }
}
