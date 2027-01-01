package org.assemblyengine.studio.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import org.assemblyengine.studio.actions.PaletteChoice;
import org.assemblyengine.studio.artifacts.WorldInspection;
import org.assemblyengine.studio.extensions.ModuleContext;
import org.assemblyengine.studio.settings.StudioPreferences;
import org.assemblyengine.studio.shell.WorldOpening;
import org.assemblyengine.studio.theme.StudioTheme;
import org.assemblyengine.studio.theme.Theme;
import org.assemblyengine.studio.ui.DialogScaffold;
import org.assemblyengine.studio.workspace.drawing.DialogCapture;
import org.assemblyengine.studio.workspace.site.WorkspaceEngine;

/// Studio's workspace on a copy of a fixture world, without a window. Every method may be called
/// off the event thread.
final class HostWindow implements AutoCloseable {
  static final String COMPONENT = "urban_infrastructure";

  /// The world's folder, which holds the lock and, in `.ae-world`, what Studio and the Engine keep.
  final Path root;

  /// The folder of the world's one assembly, which holds the design files and their data.
  final Path assembly;

  final WorkspaceView view;

  /// The world as the Engine described it when Studio opened it.
  final WorldInspection.World world;

  /// The modules Studio asked about, which are the ones it found in the installed jars.
  final List<String> asked = new ArrayList<>();

  /// The dialogs Studio would have shown, the latest last.
  final List<JComponent> dialogs = new ArrayList<>();

  private HostWindow(Path root, StudioPreferences preferences, Theme theme, WorkspaceEngine engine)
      throws Exception {
    this.root = root;
    var model = WorldOpening.WORLDS.read(root, preferences);
    this.world = model.world().orElseThrow();
    this.assembly = root.resolve(world.assembly().name());
    preferences.setSiteTrust(model.root(), true);
    var prompts =
        new WorkspacePrompts(
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            (title, dialog) -> dialogs.add(dialog),
            null,
            null,
            (name, fingerprint) -> asked.add(name),
            dialogs::add);
    view =
        edt(() -> {
          StudioTheme.install(theme);
          var built =
              WorkspaceView.of(model)
                  .changeTheme(changed -> {})
                  .preferences(preferences)
                  .onQuit(() -> {})
                  .prompts(prompts)
                  .engine(engine)
                  .build();
          built.setSize(1600, 1000);
          DialogCapture.present(built.toolsForTest(), dialogs::add);
          return built;
        });
  }

  static HostWindow open(Path temporary) throws Exception {
    return open(temporary, Theme.DARK);
  }

  /// Opens the window and waits for both modules and the first check of the design.
  static HostWindow open(Path temporary, Theme theme) throws Exception {
    return open(temporary, theme, usual());
  }

  /// Opens a window on a copy of one of the worlds beside the usual one, which `studioHostSite`
  /// writes for Copy style to survey.
  static HostWindow openBeside(Path temporary, Theme theme, String name) throws Exception {
    return open(temporary, theme, beside(name));
  }

  /// The world beside the usual one that has this name.
  static Path beside(String name) {
    var usual = usual();
    return usual.resolveSibling(usual.getFileName() + "-" + name);
  }

  private static Path usual() {
    return Path.of(System.getProperty("urban_infrastructure.site"));
  }

  /// The folder of the one assembly of the world at `root`.
  static Path assemblyFolder(Path root) throws IOException {
    try (var folders = Files.list(root)) {
      return folders
          .filter(folder -> Files.exists(folder.resolve("assembly.ae")))
          .findFirst()
          .orElseThrow();
    }
  }

  /// The assembly's folder of the copy that `open(temporary)` is about to make, for a test that
  /// puts files there first.
  static Path prepare(Path temporary) throws IOException {
    var name = assemblyFolder(usual()).getFileName();
    return Files.createDirectories(temporary.resolve("site").resolve(name));
  }

  /// Opens the window on a copy of the world at `source`.
  static HostWindow open(Path temporary, Theme theme, Path source) throws Exception {
    return open(temporary, theme, source, "bridge");
  }

  /// Opens the window on a copy of the world at `source` and waits until this action of the module
  /// can be chosen. A world with no design file has nothing to draw into.
  static HostWindow open(Path temporary, Theme theme, Path source, String ready) throws Exception {
    var root = temporary.resolve("site");
    copy(source, root);
    convert(root);
    var preferences =
        new StudioPreferences(temporary.resolve("state").resolve("preferences.properties"));
    preferences.setEnginePath(Path.of(System.getProperty("urban_infrastructure.ae")));
    var window = new HostWindow(root, preferences, theme, null);
    window.awaitModules();
    window.await(
        () -> window.button(ready) != null && window.reason(action(ready)) == null,
        "the action " + ready);
    return window;
  }

  /// Opens a window without an Engine on a world that a test has prepared, with its `state` folder
  /// beside it, and waits for both modules.
  static HostWindow openWithoutEngine(Path root, StudioPreferences preferences) throws Exception {
    var window = new HostWindow(root, preferences, Theme.DARK, WorkspaceEngine.none());
    window.awaitModules();
    return window;
  }

  /// Turns a copied site into a world with the one assembly `main`, as a user does before Studio
  /// opens it. The worlds of `studioHostSite` are left as they are; the fixture and the gate's
  /// ground are still sites.
  static void convert(Path site) throws Exception {
    if (Files.exists(site.resolve("world.ae"))) return;
    var preview = ae(site, "world", "convert", "--assembly", "main", "--preview");
    var confirm = Pattern.compile("--confirm (sha256:[0-9a-f]{64})").matcher(preview);
    assertTrue(confirm.find(), preview);
    ae(site, "world", "convert", "--assembly", "main", "--confirm", confirm.group(1));
  }

  /// Runs the pinned `ae` in `directory` and gives what it printed.
  static String ae(Path directory, String... arguments) throws Exception {
    var command = new ArrayList<String>();
    command.add(System.getProperty("urban_infrastructure.ae"));
    command.addAll(List.of(arguments));
    var process =
        new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true).start();
    var output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertEquals(0, process.waitFor(), () -> command + "\n" + output);
    return output;
  }

  private void awaitModules() throws Exception {
    view.extensionSession().ready().get(60, TimeUnit.SECONDS);
    await(() -> view.extensionSession().loadedModules().size() == 2, "both modules");
  }

  static void copy(Path source, Path destination) throws IOException {
    try (var files = Files.walk(source)) {
      for (var file : files.toList()) {
        var target = destination.resolve(source.relativize(file).toString());
        if (Files.isDirectory(file)) Files.createDirectories(target);
        else Files.copy(file, target);
      }
    }
  }

  /// The name Studio gives an element of the world's assembly.
  String element(String name) {
    return name == null ? null : world.assembly().name() + "." + name;
  }

  /// A file of the assembly as Studio's editor and kit panes name it, from the world's folder.
  Path inWorld(String file) {
    return Path.of(world.assembly().name(), file);
  }

  static String action(String id) {
    return ModuleContext.actionId(COMPONENT, id);
  }

  static <T> T edt(Callable<T> call) throws Exception {
    var task = new FutureTask<>(call);
    SwingUtilities.invokeAndWait(task);
    return task.get();
  }

  static void onEdt(Runnable work) throws InterruptedException, InvocationTargetException {
    SwingUtilities.invokeAndWait(work);
  }

  /// A change to files of the world, made from outside Studio.
  @FunctionalInterface
  interface Change {
    void make() throws Exception;
  }

  /// Makes the change and returns once Studio's watch has named every one of the files. The watch
  /// hears of a write a second or two later, and Studio drops a solve that is running then.
  void changeOutside(Change change, Path... files) throws Exception {
    Set<Path> unheard = ConcurrentHashMap.newKeySet();
    unheard.addAll(List.of(files));
    onEdt(() ->
        view.onSiteFilesForTest(paths -> {
          // No list means that the watch cannot say which files changed.
          if (paths == null) unheard.clear();
          else paths.forEach(unheard::remove);
        }));
    change.make();
    await(unheard::isEmpty, "word from the watch of " + List.of(files));
  }

  /// Waits until `reached` holds on the event thread.
  void await(Callable<Boolean> reached, String expected) throws Exception {
    long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
    while (!edt(reached)) {
      if (System.nanoTime() > until) throw new AssertionError("No " + expected + ": " + describe());
      Thread.sleep(50);
    }
  }

  private String describe() throws Exception {
    return edt(() -> {
      var session = view.toolsForTest().session();
      return "tool "
          + (session.tool() == null ? null : session.tool().name())
          + ", "
          + session.message()
          + ", "
          + session.notice()
          + ", visible text "
          + texts();
    });
  }

  /// The text of the view's buttons and fields, for a failure to say what stood there.
  private List<String> texts() {
    var texts = new ArrayList<String>();
    for (var button : all(view, AbstractButton.class, shown -> true))
      if (button.getText() != null && !button.getText().isEmpty()) texts.add(button.getText());
    return texts;
  }

  static <T extends Component> List<T> all(Component root, Class<T> type, Predicate<T> wanted) {
    var found = new ArrayList<T>();
    collect(root, type, wanted, found);
    return found;
  }

  private static <T extends Component> void collect(
      Component component, Class<T> type, Predicate<T> wanted, List<T> found) {
    if (!component.isVisible()) return;
    if (type.isInstance(component) && wanted.test(type.cast(component)))
      found.add(type.cast(component));
    if (component instanceof Container container)
      for (var child : container.getComponents()) collect(child, type, wanted, found);
  }

  /// The module's toolbar button, or null. On the event thread.
  AbstractButton button(String id) {
    var name = "extension-action-" + action(id);
    var found = all(view, AbstractButton.class, shown -> name.equals(shown.getName()));
    return found.isEmpty() ? null : found.getFirst();
  }

  String reason(String actionId) {
    return view.unavailableReason(actionId);
  }

  /// Presses the module's button on the toolbar, once Studio would run it. The check and the click
  /// are one turn of the event thread, and the button is not held down for a while as it usually
  /// is: a design check that starts in between makes Studio refuse the click, and nothing opens.
  void press(String id) throws Exception {
    try {
      await(() -> clickOffered(id), "an offered " + id + " button");
    } catch (AssertionError failure) {
      throw new AssertionError(edt(() -> reason(action(id))) + " " + failure.getMessage(), failure);
    }
  }

  /// Waits until the pressed tool has started. Studio offers Retry for a tool that a design check
  /// overtook, and this presses it as a person would.
  void awaitTool() throws Exception {
    await(
        () -> {
          if (view.toolsForTest().session().tool() != null) return true;
          if (reason("tools.retry-drawing") == null) view.run("tools.retry-drawing");
          return false;
        },
        "the drawing tool");
  }

  private boolean clickOffered(String id) {
    var button = button(id);
    if (button == null || reason(action(id)) != null) return false;
    button.doClick(0);
    return true;
  }

  /// Chooses an action of Studio or of the module from the command palette.
  void choose(String words, String actionId) throws Exception {
    await(() -> reason(actionId) == null, actionId + " to be available");
    onEdt(() -> PaletteChoice.choose(view, words, actionId));
  }

  /// Runs one of Studio's commands, as its button or shortcut does.
  void run(String actionId) throws Exception {
    try {
      await(() -> reason(actionId) == null, actionId + " to be available");
    } catch (AssertionError failure) {
      throw new AssertionError(edt(() -> reason(actionId)) + " " + failure.getMessage(), failure);
    }
    onEdt(() -> view.run(actionId));
  }

  /// Types one point into the coordinate field and presses Enter.
  void typePoint(String coordinates) throws Exception {
    run("tools.draw");
    onEdt(() -> {
      var field =
          all(
                  view.view3dPane(),
                  JTextField.class,
                  shown -> shown.getClass().getName().endsWith("ToolDrawingEditor"))
              .getFirst();
      field.setText(coordinates);
      field.postActionEvent();
    });
  }

  /// Types both ends of the range into Studio's range dialog and presses Enter.
  void typeRange(String from, String to) throws Exception {
    onEdt(dialogs::clear);
    run("tools.range");
    await(() -> !dialogs.isEmpty(), "the range dialog");
    onEdt(() -> {
      field(dialogs.getLast(), "Range start").setText(from);
      var end = field(dialogs.getLast(), "Range end");
      end.setText(to);
      end.postActionEvent();
      ((DialogScaffold) dialogs.getLast()).dismiss();
    });
  }

  private static JTextField field(JComponent dialog, String name) {
    return all(
            dialog,
            JTextField.class,
            shown -> name.equals(shown.getAccessibleContext().getAccessibleName()))
        .getFirst();
  }

  /// Takes the latest captured dialog down, as closing its window would.
  void dismiss() throws Exception {
    onEdt(() -> ((DialogScaffold) dialogs.getLast()).dismiss());
  }

  /// Whether some text in the window holds these words. On the event thread.
  boolean shows(String words) {
    return !all(view, JTextComponent.class, shown -> shown.getText().contains(words)).isEmpty();
  }

  /// Whether the drawing tools last said this. On the event thread.
  boolean said(String words) {
    return words.equals(view.toolsForTest().session().message());
  }

  /// The design text as Studio holds it, saved or not.
  String design(String file) {
    return view.editorPanel().openDesignText(inWorld(file)).orElse("");
  }

  /// Waits for the drawing to end and its block to be in `file`.
  void awaitDesign(String file, String... lines) throws Exception {
    await(
        () ->
            view.toolsForTest().session().tool() == null
                && List.of(lines).stream().allMatch(design(file)::contains),
        "a finished drawing with " + List.of(lines) + " in " + file);
    assertNull(edt(() -> view.toolsForTest().session().tool()));
  }

  /// Waits for a second without a write under `folder`, since Studio goes on saving its checkpoints
  /// after the window is gone and the temporary folder could not be deleted under it.
  private static void awaitQuiet(Path folder) throws InterruptedException {
    long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    var last = written(folder);
    while (System.nanoTime() < until) {
      Thread.sleep(1000);
      var now = written(folder);
      if (now.equals(last)) return;
      last = now;
    }
  }

  /// The files under `folder` with the time each was last written.
  private static Map<Path, Long> written(Path folder) {
    var written = new HashMap<Path, Long>();
    var found = folder.toFile().listFiles();
    if (found == null) return written;
    for (var file : found) {
      written.put(file.toPath(), file.lastModified());
      if (file.isDirectory()) written.putAll(written(file.toPath()));
    }
    return written;
  }

  @Override
  public void close() {
    try {
      onEdt(view::dispose);
      awaitQuiet(root.resolveSibling("state"));
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new AssertionError("Interrupted while closing the window", interrupted);
    } catch (InvocationTargetException failed) {
      throw new AssertionError("The window did not close", failed.getCause());
    }
  }
}
