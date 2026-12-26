package urban_infrastructure.studio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.studio.api.Contributions;
import org.assemblyengine.studio.api.ProposedEdits;
import org.assemblyengine.studio.api.Registration;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.Workspace;

/// Offers an accepted style to the bridge that was selected when it was copied, as a change that
/// the builder reviews. Nothing else is offered anything, and nothing is changed unasked. Used on
/// the event thread.
final class StyleOffer implements Registration {
  private static final String BRIDGE = "bridge";

  private final StudioContext context;
  private Registration read = () -> {};
  private Registration question = () -> {};

  StyleOffer(StudioContext context) {
    this.context = context;
  }

  /// A bridge in the design, with the file it is in.
  private record Bridge(String name, String file) {}

  /// Asks whether to use a style on the one bridge among these elements, if it is still there.
  void offer(String style, List<Workspace.Element> selected) {
    read.close();
    var files = context.siteFiles();
    read =
        context
            .background()
            .submit(
                () -> {
                  var bridges = new ArrayList<Bridge>();
                  for (var element : selected) {
                    var file = element.file();
                    if (file.isPresent()
                        && SelectedStructure.find(
                                    files.readDesignText(file.get()), element.id(), Set.of(BRIDGE))
                                .structure()
                            != null) {
                      bridges.add(new Bridge(element.id(), file.get()));
                    }
                  }
                  return bridges;
                },
                bridges -> {
                  if (bridges.size() == 1) ask(style, bridges.getFirst());
                },
                _ -> {});
  }

  private void ask(String style, Bridge bridge) {
    var content = new InspectorColumn(context.tokens());
    content.line(
        "Sets type = "
            + style
            + " and kit = \""
            + kit(style)
            + "\" on "
            + bridge.name()
            + ". You review the change before it is kept.",
        "text-primary");
    question =
        context.ask(
            new Contributions.Question(
                "Use " + style + " on " + bridge.name() + "?",
                content,
                "Review change",
                Optional::empty,
                () -> review(style, bridge)));
  }

  /// Proposes the change to the bridge's block as its file has it now.
  private void review(String style, Bridge bridge) {
    read.close();
    var files = context.siteFiles();
    read =
        context
            .background()
            .submit(
                () -> {
                  String text = files.readDesignText(bridge.file());
                  return use(text, bridge.name(), style)
                      .map(next -> new ProposedEdits.Replace(bridge.file(), text, next));
                },
                change ->
                    change.ifPresent(replace ->
                        context
                            .proposedEdits()
                            .review(
                                new ProposedEdits.Proposal(
                                    "Use " + style + " on " + bridge.name(), List.of(replace)))),
                _ -> {});
  }

  private static String kit(String style) {
    return "kits/" + style + ".aekit";
  }

  /// The design text with the bridge's block naming the style's type and kit: what it named is
  /// replaced, and what it left out is added at the end of the block. Empty when the text has no
  /// such block that closes.
  static Optional<String> use(String text, String bridge, String style) {
    var tokens = SelectedStructure.tokens(text);
    int open = block(tokens, bridge);
    if (open < 0) return Optional.empty();
    var missing = new LinkedHashMap<String, String>();
    missing.put("type", style);
    missing.put("kit", "\"" + kit(style) + "\"");
    var replaced = new ArrayList<Map.Entry<SelectedStructure.Token, String>>();
    int depth = 1;
    for (int i = open + 1; i < tokens.size(); i++) {
      String token = tokens.get(i).text();
      depth += SelectedStructure.nesting(token);
      if (depth == 0) {
        var next = new StringBuilder(add(text, tokens.get(i).start(), missing));
        // From the end, so that each place still holds.
        for (int at = replaced.size() - 1; at >= 0; at--) {
          var was = replaced.get(at).getKey();
          next.replace(was.start(), was.end(), replaced.get(at).getValue());
        }
        return Optional.of(next.toString());
      }
      if (depth == 1
          && missing.containsKey(token)
          && i + 2 < tokens.size()
          && tokens.get(i + 1).text().equals("=")) {
        replaced.add(Map.entry(tokens.get(i + 2), missing.remove(token)));
      }
    }
    return Optional.empty();
  }

  /// The index of the brace that opens the bridge's block, or -1.
  private static int block(List<SelectedStructure.Token> tokens, String bridge) {
    int depth = 0;
    for (int i = 0; i + 2 < tokens.size(); i++) {
      if (depth == 0
          && tokens.get(i).text().equals(BRIDGE)
          && tokens.get(i + 1).text().equals(bridge)
          && tokens.get(i + 2).text().equals("{")) {
        return i + 2;
      }
      depth += SelectedStructure.nesting(tokens.get(i).text());
    }
    return -1;
  }

  /// Adds members before the closing brace at `close`: a line for each where the brace has its own
  /// line, and otherwise on the line of the brace.
  private static String add(String text, int close, Map<String, String> members) {
    if (members.isEmpty()) return text;
    int start = text.lastIndexOf('\n', close) + 1;
    String indent = text.substring(start, close);
    var added = new StringBuilder();
    if (indent.isBlank()) {
      members.forEach((member, value) ->
          added
              .append(indent)
              .append("  ")
              .append(member)
              .append(" = ")
              .append(value)
              .append('\n'));
      return text.substring(0, start) + added + text.substring(start);
    }
    members.forEach(
        (member, value) -> added.append(member).append(" = ").append(value).append(' '));
    String gap = Character.isWhitespace(text.charAt(close - 1)) ? "" : " ";
    return text.substring(0, close) + gap + added + text.substring(close);
  }

  @Override
  public void close() {
    read.close();
    question.close();
  }
}
