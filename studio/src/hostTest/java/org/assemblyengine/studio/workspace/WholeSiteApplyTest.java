package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.all;
import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Rectangle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.text.JTextComponent;
import org.assemblyengine.studio.cli.MutationReview;
import org.assemblyengine.studio.theme.Theme;
import org.assemblyengine.studio.ui.Buttons;
import org.assemblyengine.studio.workspace.plan.CommandTargetCapture;
import org.assemblyengine.studio.workspace.plan.FormSlots;
import org.assemblyengine.studio.workspace.plan.ReviewCapture;
import org.assemblyengine.studio.workspace.plan.WorldChangeReview;
import org.assemblyengine.studio.workspace.worldchange.MutationPanel;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/// The whole site from Studio into a world and out of it again, with the pointer alone: dry run,
/// Apply, History and Roll back against the gate's sandbox. `tests/gate.py studio` starts the
/// server, prepares the ground and compares the world from outside. The two take turns through
/// empty files in the sandbox's folder.
@Tag("sandbox")
@EnabledIfSystemProperty(
    named = "urban_infrastructure.sandbox",
    matches = ".+",
    disabledReason = "It needs the gate's sandbox: python3 -E -B tests/gate.py studio")
class WholeSiteApplyTest {
  private static final Duration SERVER_WAIT = Duration.ofMinutes(5);

  @Test
  void theWholeSiteIsAppliedAndRolledBackByMouse() throws Exception {
    var sandbox = Path.of(System.getProperty("urban_infrastructure.sandbox"));
    try (var window = HostWindow.open(sandbox, Theme.LIGHT, sandbox.resolve("ground"))) {
      var mouse = new MouseSite(window);
      WholeSiteByMouseTest.buildAndPlan(window, mouse);
      takeReviews(window);

      apply(window, mouse);

      // The harness reads the world while the plan stands in it, and then hands it back.
      Files.createFile(sandbox.resolve("applied"));
      await(
          () -> Files.exists(sandbox.resolve("captured")), () -> "no capture of the applied site");

      rollBack(window, mouse, "Applied to gate");
      history(window, "Rolled back on gate", "Applied to gate, then rolled back");

      // The records and the ownership of the first round are there now, and the plan still holds.
      mouse.press(mouse.named("planHistoryBack"));
      mouse.press(mouse.labeled("Show current plan"));
      apply(window, mouse);
      rollBack(
          window,
          mouse,
          "Applied to gate",
          "Rolled back on gate",
          "Applied to gate, then rolled back");
      history(
          window,
          "Rolled back on gate",
          "Applied to gate, then rolled back",
          "Rolled back on gate",
          "Applied to gate, then rolled back");
      Files.createFile(sandbox.resolve("rolled-back"));
    }
  }

  private static void apply(HostWindow window, MouseSite mouse) throws Exception {
    var apply = opened(window, mouse.command("server.apply"), mouse);
    press(apply, "mutationDryRun");
    awaitSays(apply, "mutationDryResult", "Dry run passed.");
    press(apply, "mutationSubmit");
    awaitSays(
        apply,
        "mutationSummary",
        "The world was read again after the command and the applied change matches it.");
  }

  /// Rolls back the newest applied change of a history that holds these, and shows it again.
  private static void rollBack(HostWindow window, MouseSite mouse, String... applied)
      throws Exception {
    mouse.menu("plan.show-history");
    mouse.pointer.choose(history(window, applied), 0);
    var rollback = opened(window, mouse.named("receiptRollback"), mouse);
    press(rollback, "mutationSubmit");
    awaitSays(
        rollback,
        "mutationSummary",
        "The world was read again after the rollback and the compared positions match their"
            + " original block states.");
    mouse.menu("plan.show-history");
  }

  /// Takes each review of a world change as built, the way the Create plan form is taken: Studio
  /// reads its target and saved files as ever, and only the dialog around it is left out.
  private static void takeReviews(HostWindow window) throws Exception {
    var forms = field(window.view, "forms");
    var slots = (FormSlots) component(forms, "slots");
    var review = (WorldChangeReview) component(forms, "review");
    var targets = (CommandTargetCapture) field(component(forms, "worldChanges"), "targets");
    onEdt(() ->
        window.view.configureMutationReview((site, preferences, runs, mode, id) -> {
          var form = WorldChangeReview.form(mode);
          ReviewCapture.request(
              slots,
              form,
              targets.target(form, id),
              selection -> {
                var panel =
                    new MutationPanel(
                        site, runs, mode, window.view.engines(), MutationReview::capture);
                review.panelForTest(panel);
                panel.openSelection(selection);
                window.dialogs.add(panel);
              });
          return () -> {};
        }));
  }

  /// Presses a button of the window that opens a review, and gives the review.
  private static JComponent opened(HostWindow window, AbstractButton button, MouseSite mouse)
      throws Exception {
    onEdt(window.dialogs::clear);
    mouse.press(button);
    window.await(() -> !window.dialogs.isEmpty(), "a review");
    return edt(() -> window.dialogs.getLast());
  }

  /// Presses a button of a review, once it can be pressed.
  private static void press(JComponent review, String name) throws Exception {
    await(
        () -> {
          layOut(review);
          return !all(
                  review,
                  AbstractButton.class,
                  found -> name.equals(found.getName()) && Buttons.acts(found))
              .isEmpty();
        },
        () -> "no button " + name + " to press: " + said(review));
    var button =
        edt(() ->
            all(review, AbstractButton.class, found -> name.equals(found.getName())).getFirst());
    onEdt(() -> button.scrollRectToVisible(new Rectangle(button.getSize())));
    new Pointer(review).click(button);
  }

  /// Waits until the paragraph of a review that has this name says these words.
  private static void awaitSays(JComponent review, String name, String words) throws Exception {
    await(
        () ->
            !all(
                    review,
                    JTextComponent.class,
                    found -> name.equals(found.getName()) && found.getText().contains(words))
                .isEmpty(),
        () -> name + " does not say \"" + words + "\": " + said(review));
  }

  /// What a review's paragraphs say, for a failure to show what stood there.
  private static List<String> said(JComponent review) {
    return all(review, JTextComponent.class, shown -> !shown.getText().isEmpty()).stream()
        .map(JTextComponent::getText)
        .toList();
  }

  private static void layOut(JComponent review) {
    review.setSize(review.getPreferredSize());
    Screenshots.layOut(review);
  }

  /// Waits, longer than a window needs, for what takes the server.
  private static void await(Callable<Boolean> reached, Callable<String> otherwise)
      throws Exception {
    long until = System.nanoTime() + SERVER_WAIT.toNanos();
    while (!edt(reached)) {
      if (System.nanoTime() > until) throw new AssertionError(edt(otherwise));
      Thread.sleep(100);
    }
  }

  /// The list of applied changes, once its rows say these things, newest first.
  private static JList<?> history(HostWindow window, String... rows) throws Exception {
    Callable<List<JList<?>>> lists =
        () -> {
          Screenshots.layOut(window.view);
          return all(
                  window.view,
                  JList.class,
                  found -> "appliedChanges".equals(found.getName()) && found.getWidth() > 0)
              .stream()
              .<JList<?>>map(list -> list)
              .toList();
        };
    window.await(
        () ->
            !lists.call().isEmpty() && lists.call().getFirst().getModel().getSize() == rows.length,
        rows.length + " applied changes");
    var list = edt(() -> lists.call().getFirst());
    var shown =
        edt(() -> {
          var said = new String[list.getModel().getSize()];
          for (int row = 0; row < said.length; row++)
            said[row] = (String) component(list.getModel().getElementAt(row), "what");
          return List.of(said);
        });
    assertEquals(List.of(rows), shown, "History");
    return list;
  }

  private static Object field(Object owner, String name) throws ReflectiveOperationException {
    var field = owner.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.get(owner);
  }

  /// A component of a record that only Studio's own package can name.
  private static Object component(Object record, String name) throws ReflectiveOperationException {
    var accessor = record.getClass().getDeclaredMethod(name);
    accessor.setAccessible(true);
    return accessor.invoke(record);
  }
}
