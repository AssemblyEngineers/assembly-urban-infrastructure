package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.CopyStyleSteps.BENTS;
import static org.assemblyengine.studio.workspace.CopyStyleSteps.MODDED;
import static org.assemblyengine.studio.workspace.CopyStyleSteps.named;
import static org.assemblyengine.studio.workspace.CopyStyleSteps.text;
import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.swing.AbstractButton;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.theme.Theme;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/// Copy style in the Studio host, against the real Engine.
@Timeout(420)
class CopyStyleHostTest {
  private static final String KIT = "data/kits/style_1.aekit";
  private static final String UNCHECKED = "until the design is checked";

  @TempDir Path temporary;

  @Test
  void proposesTheBuiltBentsAndWritesThemOnlyOnceTheyAreAccepted() throws Exception {
    try (var window = HostWindow.openBeside(temporary, Theme.DARK, "bents")) {
      var before = CopyStyleSteps.files(window.site);
      var question = CopyStyleSteps.ask(window);
      assertEquals("style_1", edt(() -> CopyStyleSteps.nameField(question).getText()));

      CopyStyleSteps.press(window, question, "Copy style");
      CopyStyleSteps.draw(window, BENTS);
      window.await(() -> window.reason("proposal.accept") == null, "the review");
      CopyStyleSteps.openKit(window);
      var kit = edt(() -> text(window.view));
      assertTrue(
          kit.contains(KIT) && kit.contains("A proposed kit is read-only until you accept it."),
          kit);

      window.run("proposal.reject");
      window.await(() -> !window.view.proposals().isOpen(), "the rejection");
      assertEquals(before, CopyStyleSteps.files(window.site));

      var again = CopyStyleSteps.ask(window);
      CopyStyleSteps.press(window, again, "Copy style");
      CopyStyleSteps.draw(window, BENTS);
      window.await(() -> window.reason("proposal.accept") == null, "the second review");
      window.run("proposal.accept");
      window.await(() -> Files.exists(window.site.resolve(KIT)), "the kit");
      window.await(
          () -> read(window.site.resolve("copied.ae")).contains("bridge_type style_1 {"),
          "the type");

      assertTrue(Files.readString(window.site.resolve(KIT)).contains("kit style_1 {"));
      assertNoFindings(window, "style_1");
    }
  }

  @Test
  void stopsOnTheModdedBlockWithItsNameAndShowsWhereItIs() throws Exception {
    try (var window = HostWindow.openBeside(temporary, Theme.DARK, "modded")) {
      var before = CopyStyleSteps.files(window.site);
      var question = CopyStyleSteps.ask(window);

      CopyStyleSteps.press(window, question, "Copy style");
      CopyStyleSteps.draw(window, MODDED);
      window.await(() -> named(window.view, "stopShow") != null, "the link to the stop");
      assertNull(edt(() -> window.view.view3dPane().surveyStopForTest()));

      onEdt(() -> ((AbstractButton) named(window.view, "stopShow")).doClick(0));

      window.await(
          () -> window.view.view3dPane().surveyStopForTest() != null, "the outline of the stop");
      onEdt(() -> ((AbstractButton) named(window.view, "extensionSolveNoticeDetails")).doClick(0));
      window.await(
          () -> text(window.view).contains("the block fixturemod:lattice_railing at (6, 6, 14)"),
          "the block's name and place");
      assertEquals(before, CopyStyleSteps.files(window.site));
    }
  }

  @Test
  void offersTheAcceptedStyleToTheSelectedBridge() throws Exception {
    var prepared = temporary.resolve("prepared");
    HostWindow.copy(HostWindow.beside("bents"), prepared);
    Files.writeString(
        prepared.resolve("copied.ae"),
        "bridge arch {\n  path = [[8, 12, 44], [68, 12, 44]]\n  width = 5\n}\n");
    try (var window = HostWindow.open(temporary, Theme.DARK, prepared)) {
      // Studio knows where a bridge is once it is solved.
      DrawnSite.select(window, "arch");
      window.press("solve");
      CopyStyleSteps.start(window);
      window.await(() -> window.reason("proposal.accept") == null, "the solve's review");
      window.run("proposal.accept");
      window.await(() -> !window.view.proposals().isOpen(), "the solve to be accepted");
      coverTheSelection(window);
      // Around the selection needs no drawing: the card came at once, and Cancel there ends it.
      assertNull(edt(() -> window.view.toolsForTest().session().hostDraft()));
      cancel(window);

      var question = CopyStyleSteps.ask(window);
      CopyStyleSteps.press(window, question, "Draw a box");
      CopyStyleSteps.press(window, question, "Copy style");
      CopyStyleSteps.draw(window, BENTS);
      window.await(() -> window.reason("proposal.accept") == null, "the review");
      onEdt(window.dialogs::clear);
      window.run("proposal.accept");
      window.await(() -> !window.dialogs.isEmpty(), "the offer");
      var offer = edt(() -> window.dialogs.getLast());
      assertTrue(edt(() -> text(offer)).contains("type = style_1"), edt(() -> text(offer)));
      assertFalse(Files.readString(window.site.resolve("copied.ae")).contains("type = style_1"));

      CopyStyleSteps.press(window, offer, "Review change");
      window.await(() -> window.reason("proposal.accept") == null, "the change to review");
      window.run("proposal.accept");

      window.await(
          () ->
              read(window.site.resolve("copied.ae")).contains("kit = \"kits/style_1.aekit\"")
                  && read(window.site.resolve("copied.ae")).contains("type = style_1"),
          "the bridge with the style");
    }
  }

  /// Surveys around the selection, as far as the card. Studio refuses until it has checked the
  /// design that was just accepted, which nothing announces.
  private static void coverTheSelection(HostWindow window) throws Exception {
    long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
    while (true) {
      var question = CopyStyleSteps.ask(window);
      CopyStyleSteps.press(window, question, "Copy style");
      window.await(
          () ->
              named(window.view, "solvePreviewStart") != null
                  || text(window.view).contains(UNCHECKED),
          "the card or a refusal");
      if (edt(() -> named(window.view, "solvePreviewStart") != null)) return;
      if (System.nanoTime() > until) throw new AssertionError("The design stayed unchecked");
      Thread.sleep(1000);
    }
  }

  private static void cancel(HostWindow window) throws Exception {
    window.await(() -> button(window, "Cancel survey") != null, "Cancel survey");
    onEdt(() -> button(window, "Cancel survey").doClick(0));
    window.await(() -> window.reason(HostWindow.action("copy-style")) == null, "the survey's end");
  }

  private static AbstractButton button(HostWindow window, String words) {
    var found =
        HostWindow.all(window.view, AbstractButton.class, shown -> words.equals(shown.getText()));
    return found.isEmpty() ? null : found.getFirst();
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException unread) {
      return "";
    }
  }

  /// Waits for the Engine to have read what was accepted, and then holds it to have no finding.
  private static void assertNoFindings(HostWindow window, String element) throws Exception {
    window.await(() -> !window.view.editorPanel().isBusy(), "the editor");
    // Nothing says when a check that finds nothing has run.
    Thread.sleep(5000);
    var context = context(window);
    assertEquals(List.of(), edt(() -> context.findings().current(element)));
    assertNull(edt(() -> named(window.view, "findingCounts")));
  }

  private static StudioContext context(HostWindow window) throws Exception {
    return edt(() ->
        window.view.extensionSession().loadedModules().stream()
            .filter(module -> module.name().equals(HostWindow.COMPONENT))
            .findFirst()
            .orElseThrow()
            .context());
  }
}
