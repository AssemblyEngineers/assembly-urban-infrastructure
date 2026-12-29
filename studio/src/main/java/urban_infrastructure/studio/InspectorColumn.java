package urban_infrastructure.studio;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Insets;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultCaret;
import javax.swing.text.View;
import org.assemblyengine.studio.api.Tokens;
import org.jspecify.annotations.Nullable;

/// Lines of wrapped text in the Inspector, each with at most one control at its end. It measures
/// them at the width it will have, since Studio asks how tall a section is before it lays it out.
@SuppressWarnings("serial")
final class InspectorColumn extends JPanel {
  private final Tokens tokens;

  InspectorColumn(Tokens tokens) {
    super(null);
    this.tokens = tokens;
    setOpaque(false);
    setAlignmentX(Component.LEFT_ALIGNMENT);
  }

  /// Adds a line of text.
  ///
  /// @param color the name of the text's color token
  void line(String sentence, String color) {
    add(new Row(prose(sentence, color), null));
  }

  /// Adds a line of text with a button or a list at its end.
  void line(String sentence, String color, JComponent control) {
    add(new Row(prose(sentence, color), control));
  }

  /// Adds a button on a line of its own.
  void line(JButton button) {
    add(new Row(null, button));
  }

  /// A button of text's height that reads as a link.
  JButton link(String title, String name, Runnable run) {
    var button = button(title, name, run);
    button.putClientProperty("JButton.buttonType", "borderless");
    button.setBorderPainted(false);
    button.setContentAreaFilled(false);
    button.setForeground(tokens.color("accent-text"));
    return button;
  }

  /// A button of the Inspector's compact height.
  ///
  /// @param name what a screen reader calls it, which says more than its title
  JButton button(String title, String name, Runnable run) {
    var button = new JButton(title);
    int padding = tokens.size("space-6");
    button.setMargin(new Insets(0, padding, 0, padding));
    button.putClientProperty("JComponent.minimumHeight", tokens.size("control-height-compact"));
    button.putClientProperty("JComponent.minimumWidth", 0);
    button.setFont(tokens.type("ui-body"));
    button.getAccessibleContext().setAccessibleName(name);
    button.addActionListener(_ -> run.run());
    return button;
  }

  /// An empty list of the Inspector's compact height, to choose one of.
  ///
  /// @param name what a screen reader calls it
  <T> JComboBox<T> list(String name) {
    var list = new JComboBox<T>();
    list.putClientProperty("JComponent.minimumHeight", tokens.size("control-height-compact"));
    list.putClientProperty("JComponent.minimumWidth", 0);
    list.setFont(tokens.type("ui-body"));
    list.getAccessibleContext().setAccessibleName(name);
    return list;
  }

  private JTextArea prose(String sentence, String color) {
    var text = new JTextArea();
    // A new sentence is not to scroll the Inspector to itself.
    ((DefaultCaret) text.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
    text.setText(sentence);
    text.setEditable(false);
    text.setFocusable(false);
    text.setOpaque(false);
    text.setMargin(new Insets(0, 0, 0, 0));
    text.setLineWrap(true);
    text.setWrapStyleWord(true);
    text.setFont(tokens.type("ui-body"));
    text.setForeground(tokens.color(color));
    text.getAccessibleContext().setAccessibleName(sentence);
    return text;
  }

  /// A text and the control at its end.
  private final class Row extends JPanel {
    private final @Nullable JTextArea text;
    private final @Nullable JComponent control;

    Row(@Nullable JTextArea text, @Nullable JComponent control) {
      super(null);
      this.text = text;
      this.control = control;
      setOpaque(false);
      if (text != null) add(text);
      if (control != null) add(control);
    }

    private int textWidth(int width) {
      if (control == null) return width;
      return Math.max(1, width - control.getPreferredSize().width - tokens.size("space-4"));
    }

    int heightAt(int width) {
      int height = control == null ? 0 : control.getPreferredSize().height;
      return text == null ? height : Math.max(height, textHeight(text, textWidth(width)));
    }

    @Override
    public void doLayout() {
      if (text != null) text.setBounds(0, 0, textWidth(getWidth()), getHeight());
      if (control != null) {
        var size = control.getPreferredSize();
        int x = text == null ? 0 : getWidth() - size.width;
        control.setBounds(x, 0, size.width, size.height);
      }
    }
  }

  /// Swing's wrapped text needs its width before it says how tall it is.
  private static int textHeight(JTextArea text, int width) {
    var insets = text.getInsets();
    var view = text.getUI().getRootView(text);
    view.setSize(Math.max(1, width - insets.left - insets.right), Float.MAX_VALUE);
    return (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS)) + insets.top + insets.bottom;
  }

  @Override
  public Dimension getPreferredSize() {
    int width = availableWidth();
    return new Dimension(width, heightAt(width));
  }

  @Override
  public Dimension getMinimumSize() {
    return new Dimension(0, heightAt(availableWidth()));
  }

  /// The width of the Inspector's scrolling view, which is right also while it is resized, or else
  /// the width it last had.
  private int availableWidth() {
    var viewport = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
    if (viewport != null && viewport.getWidth() > 0) {
      int width = viewport.getWidth();
      for (Container parent = getParent(); parent != viewport; parent = parent.getParent()) {
        var insets = parent.getInsets();
        width -= insets.left + insets.right;
      }
      return Math.max(1, width);
    }
    return getWidth() > 0 ? getWidth() : tokens.size("dock-navigation-min-width");
  }

  private int heightAt(int width) {
    int height = 0;
    for (var child : getComponents()) {
      if (height > 0) height += tokens.size("space-4");
      height += ((Row) child).heightAt(width);
    }
    return height;
  }

  @Override
  public void doLayout() {
    int width = getWidth();
    int y = 0;
    for (var child : getComponents()) {
      int height = ((Row) child).heightAt(width);
      child.setBounds(0, y, width, height);
      y += height + tokens.size("space-4");
    }
  }
}
