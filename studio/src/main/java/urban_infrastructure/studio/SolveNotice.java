package urban_infrastructure.studio;

import java.awt.Insets;
import javax.swing.JTextArea;
import javax.swing.text.DefaultCaret;
import org.assemblyengine.studio.api.Contributions;
import org.assemblyengine.studio.api.Registration;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.Tokens;

/// The sentence that says why the selected structure's solve is not drawn, in the Inspector's place
/// for repairs, under the selected element and outside its form. It takes no room there while there
/// is nothing to say, and Studio hides it while it shows a finding of the element there. Used on
/// the event thread.
final class SolveNotice implements Registration {
  private final Tokens tokens;
  private final JTextArea text = new JTextArea();
  private final Registration section;
  private final Registration theme;

  SolveNotice(StudioContext context) {
    tokens = context.tokens();
    text.setName("urban-infrastructure-solve-drawing");
    text.setEditable(false);
    text.setFocusable(false);
    // A new sentence is not to scroll the Inspector to itself.
    ((DefaultCaret) text.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
    text.setOpaque(false);
    text.setMargin(new Insets(0, 0, 0, 0));
    text.setLineWrap(true);
    text.setWrapStyleWord(true);
    text.setVisible(false);
    style();
    theme = tokens.listen(this::style);
    section =
        context.inspector(
            new Contributions.InspectorSection(
                "solve-drawing", "Drawing", () -> text, false, true));
  }

  private void style() {
    text.setFont(tokens.type("ui-small"));
    text.setForeground(tokens.color("warning-text"));
  }

  /// Shows a sentence, or nothing for an empty one.
  void say(String sentence) {
    if (sentence.equals(text.getText())) return;
    text.setText(sentence);
    text.getAccessibleContext().setAccessibleName(sentence);
    text.setVisible(!sentence.isEmpty());
    text.revalidate();
    text.repaint();
  }

  @Override
  public void close() {
    section.close();
    theme.close();
  }
}
