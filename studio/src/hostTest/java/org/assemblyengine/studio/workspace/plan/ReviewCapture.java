package org.assemblyengine.studio.workspace.plan;

import java.util.function.Consumer;
import org.assemblyengine.studio.workspace.command.CommandForm;
import org.assemblyengine.studio.workspace.command.CommandTarget;

/// Reads what a review is about as Studio does when it opens one, for a run without a display,
/// which cannot show the dialog that Studio then builds around it.
public final class ReviewCapture {
  private ReviewCapture() {}

  public static void request(
      FormSlots slots,
      CommandForm form,
      CommandTarget target,
      Consumer<CommandForm.Selection> show) {
    slots.request(form, target, show);
  }
}
