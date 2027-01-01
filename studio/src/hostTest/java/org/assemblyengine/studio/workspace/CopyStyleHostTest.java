package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.CopyStyleSteps.MODDED;
import static org.assemblyengine.studio.workspace.CopyStyleSteps.ON_DECK;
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
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.theme.Theme;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/// Copy style in the Studio host, against the real Engine.
@Timeout(420)
class CopyStyleHostTest {
  private static final String KIT = "data/kits/style_1.aekit";
  private static final String UNCHECKED = "until the design is checked";
  private static final String NO_DESIGN_FILE = "Create a design file to draw in.";

  @TempDir Path temporary;

  @Test
  void proposesTheBuiltBentsAndWritesThemOnlyOnceTheyAreAccepted() throws Exception {
    // A world with no design file, as a new one is, takes the type in styles.ae.
    var prepared = temporary.resolve("prepared");
    HostWindow.copy(HostWindow.beside("bents"), prepared);
    Files.delete(HostWindow.assemblyFolder(prepared).resolve("copied.ae"));
    try (var window = HostWindow.open(temporary, Theme.DARK, prepared, "copy-style")) {
      // Until the first check of the design ends, Studio refuses a survey. The Bridge tool then
      // says that there is no file to draw into.
      window.await(
          () -> NO_DESIGN_FILE.equals(window.reason(HostWindow.action("bridge"))), "the check");
      var before = CopyStyleSteps.files(window.root);
      var question = CopyStyleSteps.ask(window);
      assertEquals("style_1", edt(() -> CopyStyleSteps.nameField(question).getText()));

      CopyStyleSteps.press(window, question, "Copy style");
      CopyStyleSteps.draw(window, ON_DECK);
      window.await(() -> window.reason("proposal.accept") == null, "the review");
      CopyStyleSteps.openKit(window);
      var kit = edt(() -> text(window.view));
      assertTrue(
          kit.contains(KIT) && kit.contains("A proposed kit is read-only until you accept it."),
          kit);

      window.run("proposal.reject");
      window.await(() -> !window.view.proposals().isOpen(), "the rejection");
      assertEquals(before, CopyStyleSteps.files(window.root));

      var again = CopyStyleSteps.ask(window);
      CopyStyleSteps.press(window, again, "Copy style");
      CopyStyleSteps.draw(window, ON_DECK);
      window.await(() -> window.reason("proposal.accept") == null, "the second review");
      window.run("proposal.accept");
      window.await(() -> Files.exists(window.assembly.resolve(KIT)), "the kit");
      window.await(
          () -> read(window.assembly.resolve("styles.ae")).contains("bridge_type style_1 {"),
          "the type");

      assertTrue(Files.readString(window.assembly.resolve(KIT)).contains("kit style_1 {"));
      assertNoFindings(window, "style_1");
    }
  }

  @Test
  void stopsOnTheModdedBlockWithItsNameAndShowsWhereItIs() throws Exception {
    try (var window = HostWindow.openBeside(temporary, Theme.DARK, "modded")) {
      var before = CopyStyleSteps.files(window.root);
      var question = CopyStyleSteps.ask(window);

      CopyStyleSteps.press(window, question, "Copy style");
      CopyStyleSteps.draw(window, MODDED);
      window.await(() -> named(window.view, "stopShow") != null, "the link to the stop");
      assertNull(edt(() -> window.view.view3dPane().surveyStopForTest()));
      // The notice names the block itself, with nothing unfolded.
      assertTrue(
          edt(() -> text(window.view))
              .contains("the block fixturemod:lattice_railing at (6, 6, 14)"),
          edt(() -> text(window.view)));

      onEdt(() -> ((AbstractButton) named(window.view, "stopShow")).doClick(0));

      window.await(
          () -> window.view.view3dPane().surveyStopForTest() != null, "the outline of the stop");
      assertEquals(before, CopyStyleSteps.files(window.root));
    }
  }

  @Test
  void offersTheAcceptedStyleToABridgeThatThenSolvesWithIt() throws Exception {
    var prepared = CopyStyleSteps.withArch(temporary, 9);
    try (var window = HostWindow.open(temporary, Theme.DARK, prepared)) {
      // Studio knows where a bridge is once it is solved.
      DrawnSite.select(window, "arch");
      solve(window);
      accept(window);
      coverTheSelection(window);
      // Around the selection needs no drawing: the card came at once, and Cancel there ends it.
      assertNull(edt(() -> window.view.toolsForTest().session().hostDraft()));
      cancel(window);

      var offer = CopyStyleSteps.copyToTheOffer(window);
      var words = edt(() -> text(offer));
      assertTrue(words.contains("type = style_1") && !words.contains("wide"), words);
      assertFalse(
          Files.readString(window.assembly.resolve("copied.ae")).contains("type = style_1"));
      take(window, offer);

      solve(window);
      accept(window);
      assertNoFindings(window, "arch");
    }
  }

  @Test
  void saysInTheOfferThatTheKitDrawsNoDeckForANarrowerBridge() throws Exception {
    var prepared = CopyStyleSteps.withArch(temporary, 5);
    try (var window = HostWindow.open(temporary, Theme.DARK, prepared)) {
      DrawnSite.select(window, "arch");
      // A bridge that was never solved has no place yet, so the box is drawn unless told otherwise.
      var question = CopyStyleSteps.ask(window);
      assertTrue(edt(() -> CopyStyleSteps.button(question, "Draw a box").isSelected()));
      CopyStyleSteps.press(window, question, "Around the selection");
      assertTrue(
          edt(() -> text(question))
              .contains("One box around everything selected. arch has to be solved first."),
          edt(() -> text(question)));

      var offer = CopyStyleSteps.copyToTheOffer(window);
      var words = edt(() -> text(offer));
      assertTrue(
          words.contains(
              "arch is 5 wide, and style_1 draws a deck 9 wide. Set width = 9, or add a section"
                  + " deck_5 to the kit."),
          words);
      take(window, offer);

      solve(window);
      window.await(
          () -> text(window.view).contains("has no section deck_5"), "the stop that was foretold");
    }
  }

  /// Studio writes what a module proposes into the assembly it shows. A converted world's is `main`
  /// and the new world's is `yard`, so a folder taken as given would be noticed in one.
  ///
  /// The bridge and the kit are undone before the solve, because Studio 0.6.0 undoes an accepted
  /// solve and then refuses to undo any accept before it.
  @ParameterizedTest
  @ValueSource(strings = {"main", "yard"})
  void writesIntoTheAssemblyAndUndoTakesItBack(String assembly) throws Exception {
    var prepared = CopyStyleSteps.withArch(temporary, 9);
    if (!assembly.equals("main")) {
      prepared = CopyStyleSteps.inNewWorld(prepared, temporary.resolve("new"), assembly);
    }
    try (var window = HostWindow.open(temporary, Theme.DARK, prepared)) {
      var before = CopyStyleSteps.files(window.root);
      DrawnSite.select(window, "arch");
      take(window, CopyStyleSteps.copyToTheOffer(window));
      // The change to the bridge, then the kit with its type.
      undoChange(window);
      undo(window);
      assertEquals(before, CopyStyleSteps.files(window.root));

      take(window, CopyStyleSteps.copyToTheOffer(window));
      var taken = CopyStyleSteps.files(window.root);
      solve(window);
      accept(window);
      assertNoFindings(window, "arch");
      var after = CopyStyleSteps.files(window.root);
      var written = new TreeSet<>(after.keySet());
      written.removeIf(file -> after.get(file).equals(before.get(file)));
      assertEquals(
          Set.of(
              assembly + "/copied.ae",
              assembly + "/data/kits/style_1.aekit",
              assembly + "/data/solved/arch.formation",
              assembly + "/data/solved/arch.solved",
              assembly + "/data/stores/urban_infrastructure/arch/ground.aeground"),
          written);

      undo(window);
      assertEquals(taken, CopyStyleSteps.files(window.root));
    }
  }

  /// Undoes the accept of the change to the bridge. Studio shows that change for review again, and
  /// undoes no earlier accept until the review is closed.
  private static void undoChange(HostWindow window) throws Exception {
    undo(window);
    window.await(() -> window.view.proposals().isOpen(), "the change back in review");
    window.run("proposal.reject");
    window.await(() -> !window.view.proposals().isOpen(), "the rejection");
  }

  private static void undo(HostWindow window) throws Exception {
    window.await(() -> window.reason("edit.undo-workspace-edit") == null, "an accept to undo");
    var refusal = edt(() -> window.view.undoDesignEdit()).get(60, TimeUnit.SECONDS);
    assertEquals(Optional.empty(), refusal);
    window.await(() -> !window.view.editorPanel().isBusy(), "the editor");
  }

  /// Takes the offer and accepts the change to the bridge.
  private static void take(HostWindow window, JComponent offer) throws Exception {
    CopyStyleSteps.press(window, offer, "Review change");
    accept(window);
    window.await(
        () ->
            read(window.assembly.resolve("copied.ae")).contains("kit = \"kits/style_1.aekit\"")
                && read(window.assembly.resolve("copied.ae")).contains("type = style_1"),
        "the bridge with the style");
  }

  private static void solve(HostWindow window) throws Exception {
    window.await(() -> window.reason(HostWindow.action("solve")) == null, "Solve to be on");
    window.press("solve");
    CopyStyleSteps.start(window);
  }

  private static void accept(HostWindow window) throws Exception {
    window.await(() -> window.reason("proposal.accept") == null, "a proposal to accept");
    window.run("proposal.accept");
    window.await(() -> !window.view.proposals().isOpen(), "the accept");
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
