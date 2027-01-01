package org.assemblyengine.studio.workspace;

import static org.assemblyengine.studio.workspace.HostWindow.action;
import static org.assemblyengine.studio.workspace.HostWindow.all;
import static org.assemblyengine.studio.workspace.HostWindow.edt;
import static org.assemblyengine.studio.workspace.HostWindow.onEdt;

import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

/// What a builder does with Copy style in Studio's window: the question, the box, the start and the
/// review.
final class CopyStyleSteps {
  /// The first corner as it is typed, and the box's width, length and height, which give the box
  /// around the bents that are built by hand.
  static final Box BENTS = new Box("4, 2, 12", 69, 9, 16);

  /// The same from two clicks on the deck: a box that ends 4 blocks under it, above the ground.
  static final Box ON_DECK = new Box("4, 12, 12", 69, 9, 6);

  /// The box around the deck with the modded parapet.
  static final Box MODDED = new Box("6, 0, 13", 36, 7, 13);

  record Box(String corner, int width, int length, int height) {}

  private CopyStyleSteps() {}

  /// Chooses Copy style and waits for the module's question.
  static JComponent ask(HostWindow window) throws Exception {
    // A style that was just decided on lets the action go a moment later.
    window.await(() -> window.reason(action("copy-style")) == null, "Copy style to be on");
    onEdt(window.dialogs::clear);
    window.choose("Copy style", action("copy-style"));
    window.await(() -> !window.dialogs.isEmpty(), "the question");
    return edt(() -> window.dialogs.getLast());
  }

  static JTextField nameField(JComponent question) {
    return all(question, JTextField.class, shown -> true).getFirst();
  }

  /// Presses the button of a question with these words.
  static void press(HostWindow window, JComponent question, String words) throws Exception {
    window.await(() -> button(question, words).isEnabled(), words + " to be on");
    onEdt(() -> button(question, words).doClick(0));
  }

  /// Writes the world that Copy style is asked on with a bridge of its own in `copied.ae`, of this
  /// width and not yet solved.
  static Path withArch(Path temporary, int width) throws IOException {
    var prepared = temporary.resolve("prepared");
    HostWindow.copy(HostWindow.beside("bents"), prepared);
    Files.writeString(
        HostWindow.assemblyFolder(prepared).resolve("copied.ae"),
        "bridge arch {\n  path = [[8, 12, 44], [68, 12, 44]]\n  width = " + width + "\n}\n");
    return prepared;
  }

  /// The same ground and designs as a new world, whose one assembly has the name given: made by
  /// `ae`, given the jars and the captures of the world at `from`, and its assembly's files.
  static Path inNewWorld(Path from, Path made, String assembly) throws Exception {
    Files.createDirectories(made);
    // The box of the gorge, which is what the captured ground covers.
    HostWindow.ae(
        made,
        "world",
        "create",
        "gorge",
        "--assembly",
        assembly,
        "--dimension",
        "minecraft:overworld",
        "--min",
        "0,-64,0",
        "--max",
        "79,31,63");
    var add = new ArrayList<>(List.of("component", "add"));
    try (var jars = Files.list(from.resolve(".ae-world/components"))) {
      for (var jar : jars.sorted().toList()) add.addAll(List.of("--file", jar.toString()));
    }
    HostWindow.ae(made, add.toArray(String[]::new));
    // Adding a component installs it. The designs may use it once the header of the world says so.
    var uses =
        Files.readAllLines(from.resolve("world.ae")).stream()
            .filter(line -> line.strip().startsWith("uses "))
            .findFirst()
            .orElseThrow();
    var header = made.resolve("world.ae");
    Files.writeString(
        header,
        Files.readString(header).replace("  language = 1\n", "  language = 1\n" + uses + "\n"));
    for (String kept : List.of(".ae-world/registry", ".ae-world/snapshots")) {
      HostWindow.copy(from.resolve(kept), made.resolve(kept));
    }
    var of = HostWindow.assemblyFolder(from);
    var into = made.resolve(assembly);
    try (var files = Files.walk(of)) {
      for (var file : files.filter(Files::isRegularFile).toList()) {
        var name = of.relativize(file);
        if (name.toString().equals("assembly.ae")) continue;
        Files.createDirectories(into.resolve(name).getParent());
        Files.copy(file, into.resolve(name));
      }
    }
    return made;
  }

  /// Draws the built bents on a box, accepts what the survey proposes and gives the offer that
  /// follows.
  static JComponent copyToTheOffer(HostWindow window) throws Exception {
    var question = ask(window);
    press(window, question, "Draw a box");
    press(window, question, "Copy style");
    draw(window, BENTS);
    window.await(() -> window.reason("proposal.accept") == null, "the review");
    onEdt(window.dialogs::clear);
    window.run("proposal.accept");
    window.await(() -> !window.dialogs.isEmpty(), "the offer");
    return edt(() -> window.dialogs.getLast());
  }

  static AbstractButton button(JComponent question, String words) {
    return all(question, AbstractButton.class, shown -> words.equals(shown.getText())).getFirst();
  }

  /// Types the box that the survey asked to have drawn, and starts the survey from its card.
  static void draw(HostWindow window, Box box) throws Exception {
    window.await(() -> window.view.toolsForTest().session().hostDraft() != null, "the box drawing");
    window.typePoint(box.corner());
    for (int size : new int[] {box.width(), box.length(), box.height()}) measure(window, size);
    start(window);
  }

  /// Starts the survey whose preview card is shown.
  static void start(HostWindow window) throws Exception {
    window.await(() -> named(window.view, "solvePreviewStart") != null, "the start button");
    onEdt(() -> ((AbstractButton) named(window.view, "solvePreviewStart")).doClick(0));
  }

  /// Types one size of the box and presses Enter.
  private static void measure(HostWindow window, int size) throws Exception {
    window.await(() -> measuring(window.view) != null, "the field for a size");
    onEdt(() -> {
      var canvas = measuring(window.view);
      for (char digit : String.valueOf(size).toCharArray()) {
        key(canvas, "measurement.type." + (int) digit);
      }
      key(canvas, "measurement.accept");
    });
  }

  private static void key(JComponent canvas, String key) {
    var bound = canvas.getActionMap().get(key);
    bound.actionPerformed(new ActionEvent(canvas, ActionEvent.ACTION_PERFORMED, key));
  }

  private static JComponent measuring(Component root) {
    if (root instanceof JComponent component
        && component.getActionMap().get("measurement.accept") != null) return component;
    if (root instanceof Container container) {
      for (var child : container.getComponents()) {
        var found = measuring(child);
        if (found != null) return found;
      }
    }
    return null;
  }

  /// The component with this name, or null. On the event thread.
  static Component named(Component root, String name) {
    if (!root.isVisible()) return null;
    if (name.equals(root.getName())) return root;
    if (root instanceof Container container) {
      for (var child : container.getComponents()) {
        var found = named(child, name);
        if (found != null) return found;
      }
    }
    return null;
  }

  /// Every word that stands in a component. On the event thread.
  static String text(Component root) {
    if (!root.isVisible()) return "";
    var said = new StringBuilder();
    if (root instanceof JLabel label && label.getText() != null) {
      said.append(label.getText()).append('\n');
    }
    if (root instanceof AbstractButton button && button.getText() != null) {
      said.append(button.getText()).append('\n');
    }
    if (root instanceof JTextComponent area) said.append(area.getText()).append('\n');
    if (root instanceof Container container) {
      for (var child : container.getComponents()) said.append(text(child));
    }
    return said.toString();
  }

  /// Opens the proposed kit from the review, and paints the window until the preview of one bay has
  /// drawn: its renderer starts at the first paint, and its frame comes later. Returns the window
  /// as last painted.
  static BufferedImage openKit(HostWindow window) throws Exception {
    window.await(() -> named(window.view, "reviewOpenKit") != null, "the link to the kit");
    onEdt(() -> ((AbstractButton) named(window.view, "reviewOpenKit")).doClick(0));
    window.await(() -> named(window.view, "kitPreviewCanvas") != null, "the preview of one bay");
    long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
    while (true) {
      var image = edt(() -> Screenshots.workspace(window));
      int colors = edt(() -> colors(window, image));
      if (colors > 2) return image;
      if (System.nanoTime() > until) throw new AssertionError("The preview stayed blank");
      Thread.sleep(200);
    }
  }

  /// How many colors the preview of one bay has in a picture of the window.
  private static int colors(HostWindow window, BufferedImage image) {
    var canvas = (JComponent) named(window.view, "kitPreviewCanvas");
    Rectangle area =
        SwingUtilities.convertRectangle(canvas, new Rectangle(canvas.getSize()), window.view)
            .intersection(new Rectangle(image.getWidth(), image.getHeight()));
    var seen = new HashSet<Integer>();
    for (int x = area.x; x < area.x + area.width; x++) {
      for (int y = area.y; y < area.y + area.height; y++) seen.add(image.getRGB(x, y));
    }
    return seen.size();
  }

  /// The world's files with their bytes, without what Studio and the Engine keep in `.ae-world`.
  static Map<String, String> files(Path site) throws IOException {
    var held = new TreeMap<String, String>();
    try (var walk = Files.walk(site)) {
      for (var file : walk.toList()) {
        var relative = site.relativize(file).toString();
        if (!Files.isRegularFile(file)
            || relative.startsWith(".ae/")
            || relative.startsWith(".ae-world/")) continue;
        held.put(relative, HexFormat.of().formatHex(Files.readAllBytes(file)));
      }
    }
    return held;
  }
}
