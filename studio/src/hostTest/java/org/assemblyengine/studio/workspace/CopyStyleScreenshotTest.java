package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.CopyStyleSteps.BENTS;
import static org.assemblyengine.studio.workspace.CopyStyleSteps.MODDED;
import static org.assemblyengine.studio.workspace.CopyStyleSteps.named;
import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Container;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import org.assemblyengine.studio.theme.StudioTheme;
import org.assemblyengine.studio.theme.Theme;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/// Paints what Copy style shows: the question for the name and a refused name, the review, the
/// proposed kit with its preview, the offer to a selected bridge and a stop. The pictures are for a
/// person to open.
@Timeout(420)
class CopyStyleScreenshotTest {
  /// Long enough for the 3D views to have drawn a frame after a paint asked for it.
  private static final int DRAWING_MILLIS = 3000;

  @TempDir Path temporary;

  @ParameterizedTest
  @EnumSource(Theme.class)
  void paintsTheQuestionTheReviewTheKitAndTheOffer(Theme theme) throws Exception {
    var prepared = CopyStyleSteps.withArch(temporary, 5);
    try (var window = HostWindow.open(temporary, theme, prepared)) {
      DrawnSite.select(window, "arch");
      var question = CopyStyleSteps.ask(window);
      write(question, "copy-style-name", theme);
      // The bridge was never solved, so the box is drawn unless its builder chooses otherwise.
      CopyStyleSteps.press(window, question, "Around the selection");
      write(question, "copy-style-name-unsolved", theme);
      onEdt(() -> {
        var field = CopyStyleSteps.nameField(question);
        field.setText("arch");
        field.postActionEvent();
      });
      write(question, "copy-style-name-refused", theme);
      onEdt(() -> {
        var field = CopyStyleSteps.nameField(question);
        field.setText("style_1");
        field.postActionEvent();
      });

      CopyStyleSteps.press(window, question, "Draw a box");
      CopyStyleSteps.press(window, question, "Copy style");
      CopyStyleSteps.draw(window, BENTS);
      window.await(() -> window.reason("proposal.accept") == null, "the review");
      Screenshots.write(drawn(window), "copy-style-review", theme);
      onEdt(() -> notes(window).doClick(0));
      Screenshots.write(drawn(window), "copy-style-review-notes", theme);
      onEdt(() -> notes(window).doClick(0));
      CopyStyleSteps.openKit(window);
      Screenshots.write(drawn(window), "copy-style-kit", theme);

      onEdt(window.dialogs::clear);
      window.run("proposal.accept");
      window.await(() -> !window.dialogs.isEmpty(), "the offer");
      write(edt(() -> window.dialogs.getLast()), "copy-style-offer", theme);
    }
  }

  @ParameterizedTest
  @EnumSource(Theme.class)
  void paintsTheOfferToABridgeThatFitsAndTheAnswerOnceTheKitIsGone(Theme theme) throws Exception {
    var prepared = CopyStyleSteps.withArch(temporary, 9);
    try (var window = HostWindow.open(temporary, theme, prepared)) {
      DrawnSite.select(window, "arch");
      var offer = CopyStyleSteps.copyToTheOffer(window);
      write(offer, "copy-style-offer-fits", theme);

      // As an undone accept leaves the assembly.
      Files.delete(window.assembly.resolve("data/kits/style_1.aekit"));
      onEdt(window.dialogs::clear);
      CopyStyleSteps.press(window, offer, "Review change");
      window.await(() -> !window.dialogs.isEmpty(), "the answer");
      var answer = edt(() -> window.dialogs.getLast());
      var words = edt(() -> CopyStyleSteps.text(answer));
      assertTrue(words.contains("The assembly no longer has the kit file"), words);
      write(answer, "copy-style-offer-gone", theme);
    }
  }

  @ParameterizedTest
  @EnumSource(Theme.class)
  void paintsAStop(Theme theme) throws Exception {
    try (var window = HostWindow.openBeside(temporary, theme, "modded")) {
      var question = CopyStyleSteps.ask(window);
      CopyStyleSteps.press(window, question, "Copy style");
      CopyStyleSteps.draw(window, MODDED);
      window.await(() -> named(window.view, "stopShow") != null, "the link to the stop");
      onEdt(() -> ((AbstractButton) named(window.view, "stopShow")).doClick(0));
      window.await(
          () -> window.view.view3dPane().surveyStopForTest() != null, "the outline of the stop");
      Screenshots.write(drawn(window), "copy-style-stop", theme);
      onEdt(() -> ((AbstractButton) named(window.view, "extensionSolveNoticeDetails")).doClick(0));
      Screenshots.write(drawn(window), "copy-style-stop-details", theme);
    }
  }

  /// The control that unfolds the survey's notes in the review. On the event thread.
  private static AbstractButton notes(HostWindow window) {
    return HostWindow.all(
            window.view, AbstractButton.class, shown -> "Details".equals(shown.getText()))
        .getFirst();
  }

  /// The window once its 3D views have had time to draw.
  private static BufferedImage drawn(HostWindow window) throws Exception {
    edt(() -> Screenshots.workspace(window));
    Thread.sleep(DRAWING_MILLIS);
    return edt(() -> Screenshots.workspace(window));
  }

  /// A dialog by itself, which no window holds here.
  private static void write(JComponent dialog, String subject, Theme theme) throws Exception {
    Screenshots.write(edt(() -> alone(dialog)), subject, theme);
  }

  private static BufferedImage alone(JComponent dialog) {
    // Nothing here validates what a refusal added, so the sizes it cached are dropped first.
    invalidate(dialog);
    var size = dialog.getPreferredSize();
    dialog.setSize(size);
    for (int pass = 0; pass < 2; pass++) {
      invalidate(dialog);
      layOut(dialog);
    }
    var image = new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB);
    var graphics = image.createGraphics();
    try {
      graphics.setColor(StudioTheme.color("surface-raised"));
      graphics.fillRect(0, 0, size.width, size.height);
      dialog.paint(graphics);
    } finally {
      graphics.dispose();
    }
    return image;
  }

  private static void invalidate(Container container) {
    for (var child : container.getComponents()) {
      if (child instanceof Container nested) invalidate(nested);
    }
    container.invalidate();
  }

  private static void layOut(Container container) {
    container.doLayout();
    for (var child : container.getComponents()) {
      if (child instanceof Container nested) layOut(nested);
    }
  }
}
